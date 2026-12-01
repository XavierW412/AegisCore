package com.dsh.aegiscore;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public final class SetupRunner {
    static final String QQ = "com.tencent.mobileqq";
    static final String TIM = "com.tencent.tim";

    public interface Callback {
        void done(List<String> list, boolean z);
    }

    private SetupRunner() {
    }

    public static String captureSystemAudio() {
        StringBuilder sb = new StringBuilder(1048576);
        sb.append("==== 系统音频状态 ");
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        sb.append(" ====\nroot=");
        sb.append(hasRoot());
        sb.append('\n');
        appendBlock(sb, "dumpsys audio", "dumpsys audio", 45000);
        appendBlock(sb, "dumpsys media.audio_policy", "dumpsys media.audio_policy", 60000);
        appendBlock(sb, "dumpsys media.audio_flinger", "dumpsys media.audio_flinger", 60000);
        return Sink.write("aegiscore_system.txt", sb.toString());
    }

    private static void appendBlock(StringBuilder sb, String str, String str2, int i) {
        sb.append("\n---- ");
        sb.append(str);
        sb.append(" ----\n");
        String execBounded = execBounded(new String[]{"su", "-c", str2}, i, 400000);
        if (execBounded == null || execBounded.trim().isEmpty()) {
            sb.append("(没拿到输出，可能没有 root 或命令不可用)\n");
        } else {
            sb.append(execBounded);
            sb.append('\n');
        }
    }

    private static long sRootStamp;
    private static boolean sRootOk;

    public static boolean hasRoot() {
        long now = System.currentTimeMillis();
        if (now - sRootStamp < 30000L) {
            return sRootOk;
        }
        sRootStamp = now;
        sRootOk = hasRootRaw();
        return sRootOk;
    }

    private static boolean hasRootRaw() {
        String exec = exec(new String[]{"su", "-c", "id"}, 6000);
        StringBuilder sb = new StringBuilder("hasRoot: su -c id -> ");
        sb.append(exec == null ? "null" : exec.replace('\n', ' '));
        HLog.d(sb.toString());
        return exec != null && exec.contains("uid=0");
    }

    public static String restartFramework() {
        // ★ 只用「杀掉 system_server」这一种做法：zygote 会自动把它拉起来，内核不动，就是软重启。
        // 以前用 setprop ctl.restart zygote / kill -9 zygote，ColorOS 会当成启动失败直接冷重启整机。
        StringBuilder sb = new StringBuilder("system_server 原 pid: ");
        String old2 = systemServerPid();
        sb.append(old2 == null ? "查不到" : old2);
        if (old2 == null) {
            sb.append("\n→ 读不到 pid（root 没授权？），这次不改，请手动重启手机");
            return sb.toString();
        }
        sb.append("\nsu -c kill -9 ");
        sb.append(old2);
        sb.append(": ");
        String r = exec(new String[]{"su", "-c", "kill -9 " + old2}, 6000);
        sb.append(r == null || r.trim().isEmpty() ? "已发出" : r.trim());
        sleepMs(1500L);
        String now = systemServerPid();
        sb.append("\nsystem_server 新 pid: ");
        sb.append(now == null ? "（还没起来，等一下就好）" : now);
        if (now != null && !now.equals(old2)) {
            sb.append("\n→ 系统框架已重启 ✓（手机不会重启，界面闪一下属正常）");
        } else {
            sb.append("\n→ 没换成新 pid，可能已经在重启中；若 10 秒后仍无效，请手动重启手机");
        }
        return sb.toString();
    }

    /** 只读 pid，绝不 fork 一堆东西 */
    private static String systemServerPid() {
        String s = exec(new String[]{"su", "-c", "pidof system_server"}, 5000);
        if (s == null) {
            return null;
        }
        s = s.trim();
        if (s.isEmpty()) {
            return null;
        }
        // pidof 可能返回多个，取第一个数字
        String[] parts = s.split("\\s+");
        for (String p : parts) {
            if (p.matches("\\d+")) {
                return p;
            }
        }
        return null;
    }

    static void sleepMs(long j) {
        try {
            Thread.sleep(j);
        } catch (InterruptedException unused) {
        }
    }

    /**
     * system_server 写不了 /sdcard，系统层日志只在 /data/misc/aegiscore/ 里。
     * 用一次 su 把它跟统计一起拷到手机存储，这样不用导诊断包也能直接看。
     */
    static long sLastPullAt;

    /** 把 system_server 那边写的日志拷到手机存储；20 秒最多一次，别把 su 当轮询用。 */
    static void pullSysLog() {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                return;
            }
            long nowPull = System.currentTimeMillis();
            if (nowPull - sLastPullAt < 20000L) {
                return;
            }
            sLastPullAt = nowPull;
            String str2 = dir;
            exec(new String[]{"su", "-c", "cp /data/misc/aegiscore/aegiscore_sys.log '" + (str2 + "/aegiscore_sys.log") + "' 2>/dev/null; cp /data/misc/aegiscore/aegiscore_stats.txt '" + (str2 + "/aegiscore_stats.txt") + "' 2>/dev/null; chmod 666 '" + (str2 + "/aegiscore_sys.log") + "' 2>/dev/null; chmod 666 '" + (str2 + "/aegiscore_stats.txt") + "' 2>/dev/null; true"}, 8000);
        } catch (Throwable unused) {
        }
    }

    /**
     * 免重启查符号：不装 zygisk 模块、不重启手机，直接用 root 读 system_server 的 maps，
     * 再在被映射的音频 .so 里 grep 符号名。给 native 版选 hook 点用。
     */
    static String probeSymbols() {
        StringBuilder sb = new StringBuilder();
        String maps = exec(new String[]{"su", "-c", "cat /proc/$(pidof system_server)/maps | grep -a audio"}, 8000);
        if (maps == null || maps.trim().isEmpty()) {
            return "读不到 system_server 的音频映射（root 没授权？）";
        }
        java.util.LinkedHashSet<String> libs = new java.util.LinkedHashSet<>();
        for (String line : maps.split("\n")) {
            int i = line.indexOf('/');
            if (i < 0) {
                continue;
            }
            String path = line.substring(i).trim();
            if (path.endsWith(".so")) {
                libs.add(path);
            }
        }
        sb.append("映射到的音频库：").append(libs.size()).append(" 个\n");
        String[] syms = {"getStreamForAttributes", "getOutputForAttr", "setCommunicationRouteForClient"};
        for (String lib : libs) {
            sb.append("—— ").append(lib).append('\n');
            for (String sym : syms) {
                String out = exec(new String[]{"su", "-c", "grep -a -c " + sym + " " + lib}, 5000);
                String hit = out == null ? "?" : out.trim();
                sb.append("   ").append(sym).append(": ").append(hit).append('\n');
            }
        }
        Sink.write("aegiscore_symbols.txt", sb.toString());
        return "已写 " + Sink.dir() + "/aegiscore_symbols.txt\n" + sb;
    }

    static boolean mirrorConf() {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                return false;
            }
            String exec = exec(new String[]{"su", "-c", "mkdir -p /data/misc/aegiscore; chmod 777 /data/misc/aegiscore; cp '" + (dir + "/" + Sink.CONF_NAME) + "' /data/misc/aegiscore/aegiscore.conf; chmod 644 /data/misc/aegiscore/aegiscore.conf && cat /data/misc/aegiscore/aegiscore.conf | wc -c"}, 6000);
            return exec != null && exec.trim().length() > 0;
        } catch (Throwable unused) {
            return false;
        }
    }

    static String exec(String[] strArr, int i) {
        return execBounded(strArr, i, 1048576);
    }

    static String execBounded(String[] strArr, int i, int i2) {
        Process process = null;
        BufferedReader bufferedReader = null;
        StringBuilder sb = new StringBuilder();
        try {
            ProcessBuilder builder = new ProcessBuilder(strArr);
            // 不合并 stderr 的话：命令只往 stderr 写就拿不到东西；
            // 往 stderr 写太多还会把管道撑满，子进程卡住，我们只能等到超时。
            builder.redirectErrorStream(true);
            process = builder.start();
            bufferedReader = new BufferedReader(new InputStreamReader(process.getInputStream()));
        } catch (Throwable unused) {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable unused2) {
                }
            }
            return null;
        }
        long currentTimeMillis = System.currentTimeMillis() + i;
        try {
            while (System.currentTimeMillis() < currentTimeMillis) {
                if (bufferedReader.ready()) {
                    String readLine = bufferedReader.readLine();
                    if (readLine == null) {
                        break;
                    }
                    sb.append(readLine);
                    sb.append('\n');
                    if (sb.length() > i2) {
                        sb.append("...(输出太长，截断)\n");
                        break;
                    }
                } else {
                    if (!process.isAlive()) {
                        break;
                    }
                    Thread.sleep(30L);
                }
            }
            process.waitFor(1L, TimeUnit.SECONDS);
            if (!process.isAlive()) {
                // 主循环靠 ready() 判断，进程咽气那一刻缓冲区里往往还有没读的输出
                // （最关键的最后几行就在这儿），进程确实退出了再读不会阻塞
                try {
                    while (sb.length() <= i2) {
                        String rest = bufferedReader.readLine();
                        if (rest == null) {
                            break;
                        }
                        sb.append(rest);
                        sb.append('\n');
                    }
                } catch (Throwable unusedDrain) {
                }
            }
        } catch (Throwable unused3) {
        } finally {
            if (process != null) {
                try {
                    process.destroy();
                } catch (Throwable unused4) {
                }
            }
            if (bufferedReader != null) {
                try {
                    bufferedReader.close();
                } catch (Throwable unused5) {
                }
            }
        }
        return sb.toString();
    }

    static String labelOf(String str) {
        for (int i = 0; i < Cfg.BUILTIN_APPS.length; i++) {
            if (Cfg.BUILTIN_APPS[i].equals(str)) {
                return Cfg.BUILTIN_NAMES[i];
            }
        }
        // 变体包名（腾讯会议旧包等）用主包的名字
        String canon = Cfg.canonical(str);
        if (canon != null && !canon.equals(str)) {
            return labelOf(canon);
        }
        for (int i2 = 0; i2 < Cfg.EXTRA_APPS.length; i2++) {
            if (Cfg.EXTRA_APPS[i2][0].equals(str)) {
                return Cfg.EXTRA_APPS[i2][1];
            }
        }
        return str;
    }

    static boolean installed(Context context, String str) {
        try {
            return context.getPackageManager().getLaunchIntentForPackage(str) != null;
        } catch (Throwable unused) {
            return false;
        }
    }

    static boolean systemLayerReady() {
        String str = exec(new String[]{"su", "-c", "cat /data/misc/aegiscore/aegiscore_sys.txt"}, 5000);
        if (str == null) {
            str = exec(new String[]{"su", "-c", "cat /sdcard/Download/AegisCore/aegiscore_system_hook.txt"}, 5000);
        }
        return str != null && str.contains("系统钩子");
    }

    static boolean injectedSince(String str, long j) {
        Map<String, String> stateFor = DiagReport.stateFor(str);
        if (stateFor.isEmpty()) {
            return false;
        }
        try {
            if (Long.parseLong(stateFor.get("time")) >= j) {
                return "1".equals(stateFor.get("injected"));
            }
            return false;
        } catch (Throwable unused) {
            return false;
        }
    }

    static List<String> pidsOf(String str) {
        String str2;
        ArrayList arrayList = new ArrayList();
        String[] strArr = {"ps -A -o PID,ARGS", "ps -A -o PID,COMM", "ps -A", "ps -ef"};
        String str3 = null;
        String str4 = null;
        int i = 0;
        while (true) {
            if (i >= 4) {
                break;
            }
            String str5 = strArr[i];
            String exec = exec(new String[]{"su", "-c", str5}, 8000);
            if (exec != null && exec.contains(str)) {
                str4 = str5;
                str3 = exec;
                break;
            }
            if (str3 == null && exec != null && !exec.trim().isEmpty()) {
                str4 = str5;
                str3 = exec;
            }
            i++;
        }
        StringBuilder sb = new StringBuilder("pidsOf(");
        sb.append(str);
        sb.append("): cmd=");
        sb.append(str4);
        sb.append(" out=");
        sb.append(str3 == null ? "null" : str3.split("\n").length + " 行");
        HLog.d(sb.toString());
        if (str3 != null && !str3.isEmpty()) {
            String[] split = str3.split("\n");
            for (String str6 : split) {
                String trim = str6.trim();
                if (trim.contains(str)) {
                    String[] split2 = trim.split("\\s+");
                    int i2 = 1;
                    if (split2.length > 0 && split2[0].matches("[0-9]+")) {
                        str2 = split2[0];
                    } else if (split2.length <= 1 || !split2[1].matches("[0-9]+")) {
                        str2 = null;
                        i2 = 0;
                    } else {
                        str2 = split2[1];
                        i2 = 2;
                    }
                    if (str2 != null && i2 < split2.length) {
                        StringBuilder sb2 = new StringBuilder();
                        for (int i3 = i2; i3 < split2.length; i3++) {
                            if (i3 > i2) {
                                sb2.append(' ');
                            }
                            sb2.append(split2[i3]);
                        }
                        String sb3 = sb2.toString();
                        if (!sb3.equals(str) && !sb3.startsWith(str + ":")) {
                            continue;
                        }
                        if (!arrayList.contains(str2)) {
                            arrayList.add(str2);
                        }
                    }
                }
            }
        }
        return arrayList;
    }

    static boolean killPids(List<String> list) {
        if (list.isEmpty()) {
            return true;
        }
        HLog.d("killPids " + list);
        StringBuilder sb = new StringBuilder("kill -9");
        for (String str : list) {
            sb.append(' ');
            sb.append(str);
        }
        String exec = exec(new String[]{"su", "-c", sb.toString()}, 6000);
        try {
            Thread.sleep(800L);
        } catch (InterruptedException unused) {
        }
        return exec != null;
    }

    public static void prepare(final Context context, final Callback callback) {
        final Handler handler = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                final ArrayList<String> arrayList = new ArrayList<String>();
                final boolean[] okF = {true};
                boolean hasRoot = SetupRunner.hasRoot();
                HLog.d("一键重启: root=" + hasRoot);
                arrayList.add(hasRoot ? "① root：有 ✓" : "① root：没拿到，杀不动任何进程（su 授权给本 App 了吗？）");
                if (!hasRoot) {
                    handler.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            callback.done(arrayList, false);
                        }
                    });
                    return;
                }
                long currentTimeMillis = System.currentTimeMillis();
                boolean sysFirst = SetupRunner.systemLayerReady();
                ArrayList<String> arrayList2 = new ArrayList<String>();
                if (sysFirst) {
                    arrayList.add("② 系统层已接管，不用杀进程、也不用重启微信 ✓");
                    arrayList.add("③ 直接去微信/QQ 打电话即可");
                    arrayList.add("④ 完事 ✓");
                    handler.post(new Runnable() {
                        @Override // java.lang.Runnable
                        public void run() {
                            callback.done(arrayList, true);
                        }
                    });
                    return;
                }
                ArrayList<String> arrayList3 = new ArrayList<String>();
                for (int i0 = 0; i0 < Cfg.BUILTIN_APPS.length; i0++) {
                    arrayList3.add(Cfg.BUILTIN_APPS[i0]);
                }
                for (int i1 = 0; i1 < Cfg.EXTRA_APPS.length; i1++) {
                    arrayList3.add(Cfg.EXTRA_APPS[i1][0]);
                }
                String[] strArr = new String[arrayList3.size()];
                arrayList3.toArray(strArr);
                for (int i = 0; i < strArr.length; i++) {
                    String pkg = strArr[i];
                    if (!Cfg.appEnabled(pkg)) {
                        arrayList.add("② " + SetupRunner.labelOf(pkg) + "：已关掉监听，跳过");
                        continue;
                    }
                    if (!SetupRunner.installed(context, pkg)) {
                        continue;
                    }
                    String label = SetupRunner.labelOf(pkg);
                    List<String> pidsOf = SetupRunner.pidsOf(pkg);
                    HLog.d("一键重启: " + pkg + " pids=" + pidsOf);
                    if (pidsOf.isEmpty()) {
                        String exec = SetupRunner.exec(new String[]{"su", "-c", "am kill " + pkg}, 8000);
                        HLog.d("am kill " + pkg + " -> " + (exec == null ? "null" : exec.trim()));
                        pidsOf = SetupRunner.pidsOf(pkg);
                    }
                    if (pidsOf.isEmpty()) {
                        arrayList.add("② " + label + "：没找到运行中的进程，跳过");
                    } else {
                        boolean killPids = SetupRunner.killPids(pidsOf);
                        arrayList.add("② " + label + "：杀掉 " + pidsOf.size() + " 个后台进程" + (killPids ? " ✓" : " ✗"));
                        if (!killPids) {
                            okF[0] = false;
                        }
                        arrayList2.add(pkg);
                    }
                }
                if (arrayList2.isEmpty()) {
                    arrayList.add("③ 没有需要重启的进程，直接在微信/QQ 里打电话就行");
                } else {
                    arrayList.add("③ 没有打开微信/QQ（按你说的，只在后台），等它们自己起来…");
                }
                boolean sysReady = SetupRunner.systemLayerReady();
                for (String pkg : arrayList2) {
                    String label = SetupRunner.labelOf(pkg);
                    if (sysReady) {
                        arrayList.add("④ " + label + "：系统层已接管，不需要进程注入 ✓");
                        continue;
                    }
                    long deadline = System.currentTimeMillis() + 12000;
                    boolean ok = false;
                    while (System.currentTimeMillis() < deadline) {
                        if (SetupRunner.injectedSince(pkg, currentTimeMillis)) {
                            ok = true;
                            break;
                        }
                        try {
                            Thread.sleep(1000L);
                        } catch (InterruptedException unused) {
                        }
                    }
                    if (ok) {
                        arrayList.add("④ " + label + "：已重新注入 ✓");
                    } else if (SetupRunner.pidsOf(pkg).isEmpty()) {
                        arrayList.add("④ " + label + "：后台没起来，不用管（你打开它时会自己注入）");
                    } else {
                        arrayList.add("④ " + label + "：进程在但没注入——检查 LSPosed 里模块已启用、作用域勾了「系统框架」");
                        okF[0] = false;
                    }
                }
                handler.post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        callback.done(arrayList, okF[0]);
                    }
                });
            }
        }, "aegiscore-setup").start();
    }

}
