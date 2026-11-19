package com.dsh.hdaudio;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 诊断报告：出问题的时候主人只管点一下"导出诊断报告"，
 * 生成的文件丢给姐姐就能照着修。
 */
public final class DiagReport {

    public static final String VERSION = "0.3";

    private DiagReport() {
    }

    public static String build(Context ctx) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("==== SoundBarrier 诊断报告 v").append(VERSION).append(" ====\n");
        sb.append("时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append('\n');
        sb.append("机型: ").append(Build.BRAND).append(' ').append(Build.MODEL).append('\n');
        sb.append("系统: Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("指纹: ").append(Build.FINGERPRINT).append('\n');

        sb.append("\n---- App 版本 ----\n");
        sb.append("\u5fae\u4fe1: ").append(appVer(ctx, "com.tencent.mm")).append('\n');
        sb.append("QQ: ").append(appVer(ctx, "com.tencent.mobileqq")).append('\n');
        sb.append("TIM: ").append(appVer(ctx, "com.tencent.tim")).append('\n');
        sb.append("\n---- 进程注入状态 ----\n");
        List<File> files = StateFile.files();
        if (files.isEmpty()) {
            sb.append("(没有任何进程写入状态，说明模块没被注入任何目标进程)\n");
        }
        for (File f : files) {
            Map<String, String> m = StateFile.read(f, null);
            int age = StateFile.ageSeconds(m);
            sb.append("- ").append(m.get("proc"))
                    .append(": ").append(StateFile.alive(m) ? "活着" : "心跳停了")
                    .append("（").append(age).append(" 秒前）")
                    .append(" 钩子=").append(m.get("hooks"))
                    .append(" 拦SCO=").append(m.get("sco"))
                    .append(" 拦通信设备=").append(m.get("comm"))
                    .append(" 麦克风改写=").append(m.get("mic"))
                    .append(" 音轨改写=").append(m.get("track"))
                    .append(" 设备表=").append(m.get("devs"))
                    .append(" 异常=").append(m.get("errs"))
                    .append('\n');
            String rep = m.get("report");
            if (rep != null && !rep.isEmpty()) {
                sb.append("  ").append(rep).append('\n');
            }
        }

        sb.append("\n---- 配置 ----\n").append(Cfg.dump()).append('\n');

        sb.append("\n---- 当前音频设备 ----\n");
        devices(ctx, sb);

        sb.append("\n---- 事件（合并各进程，最后 150 条）----\n");
        List<String> all = new ArrayList<String>();
        for (File f : files) {
            StateFile.read(f, all);
        }
        if (all.isEmpty()) {
            sb.append("(空)\n");
        } else {
            int from = Math.max(0, all.size() - 150);
            for (int i = from; i < all.size(); i++) {
                sb.append(all.get(i)).append('\n');
            }
        }
        sb.append("\n日志文件: ").append(logHint()).append('\n');
        return sb.toString();
    }

    static String appVer(Context ctx, String pkg) {
        try {
            android.content.pm.PackageInfo pi = ctx.getPackageManager().getPackageInfo(pkg, 0);
            return pi.versionName + "(" + pi.versionCode + ") " + new SimpleDateFormat(
                    "yyyy-MM-dd HH:mm", Locale.US).format(new Date(pi.lastUpdateTime));
        } catch (Throwable t) {
            return "未知(" + t.getClass().getSimpleName() + ")";
        }
    }

    public static String export(Context ctx) {
        return Sink.writeReport(build(ctx));
    }

    static String logHint() {
        return Sink.dir() + "/" + Sink.LOG_NAME;
    }

    static void devices(Context ctx, StringBuilder sb) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) {
                sb.append("拿不到 AudioManager\n");
                return;
            }
            sb.append("mode=").append(am.getMode()).append('\n');
            sb.append("蓝牙探测: ").append(BtState.describe()).append('\n');
            AudioDeviceInfo[] in = am.getDevices(AudioManager.GET_DEVICES_INPUTS);
            AudioDeviceInfo[] out = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            sb.append("[输出] ").append(out.length).append(" 个\n");
            for (AudioDeviceInfo d : out) {
                sb.append("  ").append(AudioHooks.dev(d)).append('\n');
            }
            sb.append("[输入] ").append(in.length).append(" 个\n");
            for (AudioDeviceInfo d : in) {
                sb.append("  ").append(AudioHooks.dev(d)).append('\n');
            }
            sb.append("通信设备: ").append(AudioHooks.dev(am.getCommunicationDevice())).append('\n');
            sb.append("SCO 可用: ").append(am.isBluetoothScoAvailableOffCall()).append('\n');
        } catch (Throwable t) {
            sb.append("枚举设备失败: ").append(t).append('\n');
        }
    }

    public static String exportOrExplain(Context ctx) {
        String path = export(ctx);
        if (path == null) {
            return "写不了文件：请在自检界面点「授予文件权限」允许「所有文件访问」，再试一次。";
        }
        File f = new File(path);
        return "已导出：" + path + "\n（" + f.length() + " 字节）把这个文件和 hdaudio.log 一起发给姐姐。";
    }

    public static boolean hasAllFilesAccess(Context ctx) {
        if (Build.VERSION.SDK_INT < 30) {
            return true;
        }
        try {
            return android.os.Environment.isExternalStorageManager();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 某进程（如本 App 自己）的状态 */
    public static Map<String, String> stateFor(String proc) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String want = StateFile.PREFIX + StateFile.safe(proc) + ".txt";
        for (File f : StateFile.files()) {
            if (f.getName().equals(want)) {
                return StateFile.read(f, null);
            }
        }
        return out;
    }
}
