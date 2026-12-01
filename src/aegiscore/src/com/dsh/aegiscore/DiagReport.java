package com.dsh.aegiscore;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Environment;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class DiagReport {
    public static final String VERSION = "7.9.1";

    private DiagReport() {
    }

    public static String build(Context context) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("==== AegisCore 诊断报告 v" + VERSION + " ====\n时间: ");
        sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        sb.append("\n机型: ");
        sb.append(Build.BRAND);
        sb.append(' ');
        sb.append(Build.MODEL);
        sb.append("\n系统: Android ");
        sb.append(Build.VERSION.RELEASE);
        sb.append(" (API ");
        sb.append(Build.VERSION.SDK_INT);
        sb.append(")\n指纹: ");
        sb.append(Build.FINGERPRINT);
        sb.append("\n\n---- App 版本 ----\n微信: ");
        sb.append(appVer(context, "com.tencent.mm"));
        sb.append("\nQQ: ");
        sb.append(appVer(context, "com.tencent.mobileqq"));
        sb.append("\nTIM: ");
        sb.append(appVer(context, "com.tencent.tim"));
        sb.append("\n腾讯会议: ");
        sb.append(appVer(context, "com.tencent.wemeet"));
        sb.append("\n腾讯会议(旧包): ");
        sb.append(appVer(context, "com.tencent.wemeet.meeting"));
        sb.append("\n抖音: ");
        sb.append(appVer(context, "com.ss.android.ugc.aweme"));
        sb.append("\n抖音极速版: ");
        sb.append(appVer(context, "com.ss.android.ugc.aweme.lite"));
        sb.append("\n快手: ");
        sb.append(appVer(context, "com.smile.gifmaker"));
        sb.append("\n快手极速版: ");
        sb.append(appVer(context, "com.kuaishou.nebula"));
        sb.append("\n\n---- 进程注入状态 ----\n");
        List<File> files = StateFile.files();
        if (files.isEmpty()) {
            sb.append("(没有任何进程写入状态，说明模块没被注入任何目标进程)\n");
        }
        Iterator<File> it = files.iterator();
        int stale = 0;
        while (it.hasNext()) {
            Map<String, String> read = StateFile.read(it.next(), null);
            int ageSeconds = StateFile.ageSeconds(read);
            if (ageSeconds > StateFile.STALE_SEC) {
                stale++;
                continue;
            }
            sb.append("- ");
            sb.append(nz(read.get("proc")));
            sb.append(": ");
            sb.append(StateFile.alive(read) ? "活着" : "心跳停了");
            sb.append("（");
            sb.append(ageSeconds);
            sb.append(" 秒前） 钩子=");
            sb.append(nz(read.get("hooks")));
            sb.append(" 拦SCO=");
            sb.append(nz(read.get("sco")));
            sb.append(" 拦通信设备=");
            sb.append(nz(read.get("comm")));
            sb.append(" 麦克风改写=");
            sb.append(nz(read.get("mic")));
            sb.append(" 音轨改写=");
            sb.append(nz(read.get("track")));
            sb.append(" 设备表=");
            sb.append(nz(read.get("devs")));
            sb.append(" 异常=");
            sb.append(nz(read.get("errs")));
            sb.append('\n');
            String str = read.get("report");
            if (str != null && !str.isEmpty()) {
                sb.append("  ");
                sb.append(str);
                sb.append('\n');
            }
        }
        sb.append("\n---- 监听的应用 ----\n");
        for (int i = 0; i < Cfg.BUILTIN_APPS.length; i++) {
            sb.append(Cfg.BUILTIN_NAMES[i]);
            sb.append("（");
            sb.append(Cfg.BUILTIN_APPS[i]);
            sb.append("）: ");
            sb.append(Cfg.appEnabled(Cfg.BUILTIN_APPS[i]) ? "开" : "关");
            sb.append('\n');
        }
        for (int i = 0; i < Cfg.EXTRA_APPS.length; i++) {
            sb.append(Cfg.EXTRA_APPS[i][1]);
            sb.append("（");
            sb.append(Cfg.EXTRA_APPS[i][0]);
            sb.append("）: ");
            sb.append(Cfg.appEnabled(Cfg.EXTRA_APPS[i][0]) ? "开" : "关");
            sb.append('\n');
        }
        sb.append("\n---- 配置 ----\n");
        sb.append(Cfg.dump());
        sb.append("\n\n---- 当前音频设备 ----\n");
        devices(context, sb);
        sb.append("\n---- 事件（合并各进程，最后 150 条）----\n");
        ArrayList arrayList = new ArrayList();
        Iterator<File> it2 = files.iterator();
        while (it2.hasNext()) {
            StateFile.read(it2.next(), arrayList);
        }
        if (arrayList.isEmpty()) {
            sb.append("(空)\n");
        } else {
            for (int max = Math.max(0, arrayList.size() - 150); max < arrayList.size(); max++) {
                sb.append((String) arrayList.get(max));
                sb.append('\n');
            }
        }
        sb.append("\n日志文件: ");
        sb.append(logHint());
        sb.append('\n');
        return sb.toString();
    }

    static String nz(String str) {
        return str == null ? "-" : str;
    }

    static String appVer(Context context, String str) {
        try {
            PackageInfo packageInfo = context.getPackageManager().getPackageInfo(str, 0);
            return packageInfo.versionName + "(" + packageInfo.versionCode + ") " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(packageInfo.lastUpdateTime));
        } catch (Throwable th) {
            return "未知(" + th.getClass().getSimpleName() + ")";
        }
    }

    static String logHint() {
        return Sink.dir() + "/" + Sink.LOG_NAME;
    }

    static void devices(Context context, StringBuilder sb) {
        try {
            AudioManager audioManager = (AudioManager) context.getSystemService("audio");
            if (audioManager == null) {
                sb.append("拿不到 AudioManager\n");
                return;
            }
            sb.append("mode=");
            sb.append(audioManager.getMode());
            sb.append('\n');
            sb.append("蓝牙探测: ");
            sb.append(BtState.describe());
            sb.append('\n');
            AudioDeviceInfo[] devices = audioManager.getDevices(1);
            AudioDeviceInfo[] devices2 = audioManager.getDevices(2);
            sb.append("[输出] ");
            sb.append(devices2.length);
            sb.append(" 个\n");
            for (AudioDeviceInfo audioDeviceInfo : devices2) {
                sb.append("  ");
                sb.append(AudioHooks.dev(audioDeviceInfo));
                sb.append('\n');
            }
            sb.append("[输入] ");
            sb.append(devices.length);
            sb.append(" 个\n");
            for (AudioDeviceInfo audioDeviceInfo2 : devices) {
                sb.append("  ");
                sb.append(AudioHooks.dev(audioDeviceInfo2));
                sb.append('\n');
            }
            sb.append("通信设备: ");
            sb.append(AudioHooks.dev(audioManager.getCommunicationDevice()));
            sb.append('\n');
            sb.append("SCO 可用: ");
            sb.append(audioManager.isBluetoothScoAvailableOffCall());
            sb.append('\n');
        } catch (Throwable th) {
            sb.append("枚举设备失败: ");
            sb.append(th);
            sb.append('\n');
        }
    }

    public static boolean hasAllFilesAccess(Context context) {
        if (Build.VERSION.SDK_INT < 30) {
            return true;
        }
        try {
            return Environment.isExternalStorageManager();
        } catch (Throwable unused) {
            return false;
        }
    }

    public static Map<String, String> stateFor(String str) {
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        String str2 = StateFile.PREFIX + StateFile.safe(str) + ".txt";
        for (File file : StateFile.files()) {
            if (file.getName().equals(str2)) {
                return StateFile.read(file, null);
            }
        }
        return linkedHashMap;
    }
}
