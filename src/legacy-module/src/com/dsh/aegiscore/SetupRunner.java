package com.dsh.aegiscore;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 一键准备：杀微信/QQ → 重新拉起来 → 等几秒看状态文件里它们有没有被注入。
 * 有 root 就自己杀；没 root 就退一步提示主人手动强行停止。
 */
public final class SetupRunner {

    public interface Callback {
        void done(List<String> lines, boolean ok);
    }

    static final String WECHAT = "com.tencent.mm";
    static final String QQ = "com.tencent.mobileqq";
    static final String TIM = "com.tencent.tim";

    private SetupRunner() {
    }

    /** 抓 dumpsys audio / audio_policy / audio_flinger，写到 aegiscore_system.txt */
    public static String captureSystemAudio() {
        StringBuilder sb = new StringBuilder(1 << 20);
        sb.append("==== 系统音频状态 ")
                .append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                        .format(new java.util.Date()))
                .append(" ====\n");
        sb.append("root=").append(hasRoot()).append('\n');
        appendBlock(sb, "dumpsys audio", "dumpsys audio", 45000);
        appendBlock(sb, "dumpsys media.audio_policy", "dumpsys media.audio_policy", 60000);
        appendBlock(sb, "dumpsys media.audio_flinger", "dumpsys media.audio_flinger", 60000);
        return Sink.write("aegiscore_system.txt", sb.toString());
    }

    private static void appendBlock(StringBuilder sb, String title, String cmd, int timeoutMs) {
        sb.append("\n---- ").append(title).append(" ----\n");
        String out = execBounded(new String[]{"su", "-c", cmd}, timeoutMs, 400000);
        if (out == null || out.trim().isEmpty()) {
            sb.append("(没拿到输出，可能没有 root 或命令不可用)\n");
            return;
        }
        sb.append(out).append('\n');
    }

    /** 有没有能用的 su */
    public static boolean hasRoot() {
        String out = exec(new String[]{"su", "-c", "id"}, 4000);
        return out != null && out.contains("uid=0");
    }

    /** 把配置镜像到 /data/misc/aegiscore，system_server 读不了 /sdcard */
    static void mirrorConf() {
        try {
            String src = Sink.dir() + "/" + Sink.CONF_NAME;
            exec(new String[]{"su", "-c",
                    "mkdir -p /data/misc/aegiscore; chmod 777 /data/misc/aegiscore; "
                            + "cp '" + src + "' /data/misc/aegiscore/aegiscore.conf; "
                            + "chmod 644 /data/misc/aegiscore/aegiscore.conf"}, 6000);
        } catch (Throwable ignored) {
        }
    }

    /** 重启系统框架：先走标准做法，不行就直接干掉 zygote（init 会自动把它拉起来） */
    public static String restartFramework() {
        StringBuilder sb = new StringBuilder();
        String before = exec(new String[]{"su", "-c", "pidof zygote64"}, 5000);
        if (before == null || before.trim().isEmpty()) {
            before = exec(new String[]{"su", "-c", "pidof zygote"}, 5000);
        }
        sb.append("zygote 原 pid: ").append(before == null ? "?" : before.trim()).append('\n');

        String out = exec(new String[]{"su", "-c", "setprop ctl.restart zygote"}, 6000);
        sb.append("setprop ctl.restart zygote: ").append(out == null ? "无输出" : out.trim()).append('\n');

        sleepMs(1200);
        String after = exec(new String[]{"su", "-c", "pidof zygote64"}, 5000);
        if (after == null || after.trim().isEmpty()) {
            after = exec(new String[]{"su", "-c", "pidof zygote"}, 5000);
        }
        sb.append("zygote 新 pid: ").append(after == null ? "?" : after.trim()).append('\n');
        boolean changed = before != null && after != null
                && !before.trim().isEmpty() && !after.trim().isEmpty()
                && !before.trim().equals(after.trim());
        if (changed) {
            return sb.append("→ 已重启 ✓").toString();
        }

        // 兜底：直接 kill zygote，init 会重新拉起
        sb.append("setprop 没生效，改用 kill -9 zygote\n");
        String k = exec(new String[]{"su", "-c",
                "kill -9 $(pidof zygote64) $(pidof zygote)"}, 6000);
        sb.append("kill: ").append(k == null ? "无输出" : k.trim()).append('\n');
        sleepMs(1500);
        String after2 = exec(new String[]{"su", "-c", "pidof zygote64"}, 5000);
        if (after2 == null || after2.trim().isEmpty()) {
            after2 = exec(new String[]{"su", "-c", "pidof zygote"}, 5000);
        }
        sb.append("zygote 再查 pid: ").append(after2 == null ? "?" : after2.trim()).append('\n');
        boolean ok = after2 != null && !after2.trim().isEmpty()
                && (before == null || !before.trim().equals(after2.trim()));
        return sb.append(ok ? "→ 已重启 ✓" : "→ 还是没重启，可能要手动重启手机").toString();
    }

    static void sleepMs(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    /** 把配置镜像到 /data/misc/aegiscore，system_server 读不了 /sdcard */
    static void mirrorConf() {
        try {
            String src = Sink.dir() + "/" + Sink.CONF_NAME;
            exec(new String[]{"su", "-c",
                    "mkdir -p /data/misc/aegiscore; chmod 777 /data/misc/aegiscore; "
                            + "cp '" + src + "' /data/misc/aegiscore/aegiscore.conf; "
                            + "chmod 644 /data/misc/aegiscore/aegiscore.conf"}, 6000);
        } catch (Throwable ignored) {
        }
    }

    static String exec(String[] cmd, int timeoutMs) {
        return execBounded(cmd, timeoutMs, 1 << 20);
    }

    static String execBounded(String[] cmd, int timeoutMs, int maxBytes) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(cmd);
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String ln;
            long end = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < end) {
                if (r.ready()) {
                    ln = r.readLine();
                    if (ln == null) {
                        break;
                    }
                    sb.append(ln).append('\n');
                    if (sb.length() > maxBytes) {
                        sb.append("...(输出太长，截断)\n");
                        break;
                    }
                } else if (!p.isAlive()) {
                    break;
                } else {
                    Thread.sleep(30);
                }
            }
            try {
                p.waitFor(1, TimeUnit.SECONDS);
            } catch (Throwable ignored) {
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    static boolean installed(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getLaunchIntentForPackage(pkg) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 杀进程：先 su，失败就用 killBackgroundProcesses 试一下 */
    static boolean killApp(Context ctx, String pkg) {
        String out = exec(new String[]{"su", "-c", "am force-stop " + pkg}, 6000);
        if (out != null && out.trim().isEmpty()) {
            return true;
        }
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                am.killBackgroundProcesses(pkg);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static void launch(Context ctx, String pkg) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 包被打开了没：看状态文件里的 time 是新写的 */
    static boolean injectedSince(String pkg, long sinceMs) {
        java.util.Map<String, String> m = DiagReport.stateFor(pkg);
        if (m.isEmpty()) {
            return false;
        }
        try {
            long t = Long.parseLong(m.get("time"));
            return t >= sinceMs && "1".equals(m.get("injected"));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 找出某个包（含 :xxx 子进程）的所有 pid */
    static java.util.List<String> pidsOf(String pkg) {
        java.util.List<String> out = new ArrayList<String>();
        String[] cmds = {
                "ps -A -o PID,ARGS",
                "ps -A -o PID,COMM",
                "ps -A",
                "ps -ef"
        };
        String ps = null;
        String used = null;
        for (String c : cmds) {
            String r = exec(new String[]{"su", "-c", c}, 8000);
            if (r != null && r.contains(pkg)) {
                ps = r;
                used = c;
                break;
            }
            if (ps == null && r != null && !r.trim().isEmpty()) {
                ps = r;
                used = c;
            }
        }
        HLog.d("pidsOf(" + pkg + "): cmd=" + used + " out=" + (ps == null ? "null"
                : ps.split("\n").length + " 行"));
        if (ps == null || ps.isEmpty()) {
            return out;
        }
        for (String line : ps.split("\n")) {
            String t = line.trim();
            if (!t.contains(pkg)) {
                continue;
            }
            String[] tok = t.split("\\s+");
            String pid = null;
            int nameFrom = 0;
            if (tok.length > 0 && tok[0].matches("[0-9]+")) {
                pid = tok[0];
                nameFrom = 1;
            } else if (tok.length > 1 && tok[1].matches("[0-9]+")) {
                pid = tok[1];
                nameFrom = 2;
            }
            if (pid == null || nameFrom >= tok.length) {
                continue;
            }
            StringBuilder nb = new StringBuilder();
            for (int i = nameFrom; i < tok.length; i++) {
                if (i > nameFrom) {
                    nb.append(' ');
                }
                nb.append(tok[i]);
            }
            String name = nb.toString();
            if (name.equals(pkg) || name.startsWith(pkg + ":")) {
                if (!out.contains(pid)) {
                    out.add(pid);
                }
            }
        }
        return out;
    }

    static boolean killPids(java.util.List<String> pids) {
        if (pids.isEmpty()) {
            return true;
        }
        HLog.d("killPids " + pids);
        StringBuilder sb = new StringBuilder("kill -9");
        for (String p : pids) {
            sb.append(' ').append(p);
        }
        exec(new String[]{"su", "-c", sb.toString()}, 6000);
        try {
            Thread.sleep(800);
        } catch (InterruptedException ignored) {
        }
        return true;
    }

    /**
     * 一键重启：只把微信/QQ 的后台进程杀掉（不 force-stop，不拉起界面），
     * 让系统自己把服务重新拉起来，从而重新走一遍 LSPosed 注入。
     */
    public static void prepare(final Context ctx, final Callback cb) {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<String> lines = new ArrayList<String>();
                boolean okFlag = true;

                boolean root = hasRoot();
                HLog.d("一键重启: root=" + root);
                lines.add(root ? "① root：有 ✓" : "① root：没拿到，杀不动任何进程（su 授权给本 App 了吗？）");
                if (!root) {
                    final boolean okF0 = false;
                    h.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.done(lines, okF0);
                        }
                    });
                    return;
                }

                final long t0 = System.currentTimeMillis();
                List<String> touched = new ArrayList<String>();
                for (String pkg : new String[]{WECHAT, QQ, TIM}) {
                    if (!installed(ctx, pkg)) {
                        continue;
                    }
                    String name = pkg.equals(WECHAT) ? "微信" : pkg.equals(QQ) ? "QQ" : "TIM";
                    List<String> pids = pidsOf(pkg);
                    HLog.d("一键重启: " + pkg + " pids=" + pids);
                    if (pids.isEmpty()) {
                        lines.add("② " + name + "：本来就没在跑，跳过");
                        continue;
                    }
                    boolean killed = killPids(pids);
                    lines.add("② " + name + "：杀掉 " + pids.size() + " 个后台进程"
                            + (killed ? " ✓" : " ✗"));
                    if (!killed) {
                        okFlag = false;
                    }
                    touched.add(pkg);
                }

                if (touched.isEmpty()) {
                    lines.add("③ 没有需要重启的进程，直接在微信/QQ 里打电话就行");
                } else {
                    lines.add("③ 没有打开微信/QQ（按你说的，只在后台），等它们自己起来…");
                }

                long deadline = System.currentTimeMillis() + 25000;
                for (String pkg : touched) {
                    String name = pkg.equals(WECHAT) ? "微信" : pkg.equals(QQ) ? "QQ" : "TIM";
                    boolean ok = false;
                    while (System.currentTimeMillis() < deadline) {
                        if (injectedSince(pkg, t0)) {
                            ok = true;
                            break;
                        }
                        if (!pidsOf(pkg).isEmpty()) {
                            // 进程起来了，给它几秒注入
                            try {
                                Thread.sleep(1500);
                            } catch (InterruptedException ignored) {
                            }
                            if (injectedSince(pkg, t0)) {
                                ok = true;
                                break;
                            }
                        }
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    if (ok) {
                        lines.add("④ " + name + "：已重新注入 ✓");
                    } else {
                        okFlag = false;
                        lines.add("④ " + name + "：还没起来/没注入——等你自己打开它一次就好（作用域要勾上它）");
                    }
                }

                final boolean okF = okFlag;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(lines, okF);
                    }
                });
            }
        }, "aegiscore-setup").start();
    }
}
