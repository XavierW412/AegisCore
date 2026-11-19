package com.dsh.aegiscore;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

/* loaded from: classes.dex */
public final class Cfg {
    static final String ALT_CONF = "/data/misc/aegiscore/aegiscore.conf";
    public static final String CONF_PATH = "/sdcard/Download/AegisCore/aegiscore.conf";
    static final String LEGACY_CONF = "/sdcard/Download/DSH-Go/aegiscore.conf";
    public static final String HEADER = "# AegisCore 配置（改完保存，几秒内自动生效；1=开 0=关）\n";
    private static long sLastLoad;
    private static volatile boolean sSrcAlt;
    static final String[][] KEYS = {new String[]{"game_mode", "1", "游戏开麦模式：下面几项全部打开"}, new String[]{"block_sco", "1", "拦截 App 主动切蓝牙通话(SCO/HFP)"}, new String[]{"block_comm_device", "1", "拦截 setCommunicationDevice(蓝牙耳机)"}, new String[]{"hide_sco_devices", "1", "枚举音频设备时藏掉蓝牙通话设备"}, new String[]{"force_mic", "1", "录音钉到机身麦克风(音源改 MIC)"}, new String[]{"voice_to_media", "1", "播放的通话音轨改成媒体用途(留 A2DP)"}, new String[]{"keep_mode_normal", "1", "连 setMode(IN_COMMUNICATION) 也改掉"}, new String[]{"only_a2dp", "1", "只在连着蓝牙耳机(A2DP)时才动手"}, new String[]{"src_target", "1", "录音音源改成哪个：1=麦克风 6=语音识别 7=语音通信"}, new String[]{"log_file", "1", "日志写 /sdcard/Download/AegisCore/aegiscore.log"}, new String[]{"verbose", "1", "详细日志（每次调用都记）"}, new String[]{"apps_extra", "1,1,1,1", "额外监听：抖音,抖音极速版,快手,快手极速版（1=监听 0=不管）"}, new String[]{"apps_off", "", "不想让模块管的包名，逗号分隔"}};
    public static final String SELF = "com.dsh.aegiscore";
    public static final String[] BUILTIN_APPS = {"com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim"};
    public static final String[][] EXTRA_APPS = {{"com.ss.android.ugc.aweme", "抖音"}, {"com.ss.android.ugc.aweme.lite", "抖音极速版"}, {"com.smile.gifmaker", "快手"}, {"com.kuaishou.nebula", "快手极速版"}};
    public static final String[] BUILTIN_NAMES = {"微信", "QQ", "TIM"};
    public static volatile boolean[] extraOn = {true, true, true, true};
    public static volatile String appsOff = "";
    public static final String DEFAULTS = compose(new HashMap());
    public static volatile boolean blockSco = true;
    public static volatile boolean blockCommDevice = true;
    public static volatile boolean gameMode = true;
    public static volatile boolean hideScoDevices = true;
    public static volatile boolean forceMic = true;
    public static volatile boolean voiceToMedia = true;
    public static volatile boolean keepModeNormal = true;
    public static volatile boolean onlyA2dp = true;
    public static volatile boolean logToFile = true;
    public static volatile boolean verbose = true;
    public static volatile int srcTarget = 1;
    private static long sLastStamp = -1;
    private static String sLastText = "";
    private static volatile String sSrc = "";

    public static String compose(Map<String, String> map) {
        StringBuilder sb = new StringBuilder(HEADER);
        for (String[] strArr : KEYS) {
            String str = map.get(strArr[0]);
            sb.append(strArr[0]);
            sb.append('=');
            if (str == null) {
                str = strArr[1];
            }
            sb.append(str);
            sb.append("  # ");
            sb.append(strArr[2]);
            sb.append('\n');
        }
        return sb.toString();
    }

    public static Map<String, String> current() {
        Map<String, String> hashMap;
        try {
            hashMap = parse(readConfForApp());
        } catch (Throwable unused) {
            hashMap = new HashMap<>();
        }
        return hashMap.isEmpty() ? parse(DEFAULTS) : hashMap;
    }

    private Cfg() {
    }

    public static synchronized void maybeReload() {
        synchronized (Cfg.class) {
            long currentTimeMillis = System.currentTimeMillis();
            if (currentTimeMillis - sLastLoad < 4000) {
                return;
            }
            sLastLoad = currentTimeMillis;
            String readFileText = readFileText();
            String str = sSrcAlt ? "镜像" : "file";
            if (readFileText == null || readFileText.length() == 0) {
                readFileText = readViaProvider();
                str = "provider";
            }
            if (readFileText != null && readFileText.length() != 0) {
                if (!str.equals(sSrc)) {
                    sSrc = str;
                    HLog.d("cfg src=".concat(str));
                }
                if (readFileText.equals(sLastText)) {
                    return;
                }
                sLastText = readFileText;
                apply(readFileText);
                return;
            }
            if (!"default".equals(sSrc)) {
                sSrc = "default";
                HLog.d("cfg src=default（文件读不到，代读也没拿到，沿用默认）");
            }
        }
    }

    private static String readFileText() {
        String readOne = readOne(CONF_PATH);
        if (readOne != null) {
            sSrcAlt = false;
            return readOne;
        }
        String readOneLegacy = readOne(LEGACY_CONF);
        if (readOneLegacy != null) {
            sSrcAlt = false;
            return readOneLegacy;
        }
        String readOne2 = readOne(ALT_CONF);
        if (readOne2 != null) {
            sSrcAlt = true;
            return readOne2;
        }
        sSrcAlt = false;
        return null;
    }

    private static String readOne(String str) {
        try {
            File file = new File(str);
            if (file.exists() && file.canRead()) {
                StringBuilder sb = new StringBuilder(1024);
                BufferedReader bufferedReader = new BufferedReader(new FileReader(file));
                while (true) {
                    try {
                        String readLine = bufferedReader.readLine();
                        if (readLine == null) {
                            break;
                        }
                        sb.append(readLine);
                        sb.append('\n');
                    } catch (Throwable th) {
                        bufferedReader.close();
                        throw th;
                    }
                }
                bufferedReader.close();
                if (sb.length() > 0) {
                    return sb.toString();
                }
                return null;
            }
        } catch (Throwable unused) {
        }
        return null;
    }

    private static String readViaProvider() {
        Bundle call;
        String string;
        try {
            Object contentResolver = contentResolver();
            if ((contentResolver instanceof ContentResolver) && (call = ((ContentResolver) contentResolver).call(HLog.SINK_URI, "conf", (String) null, (Bundle) null)) != null && (string = call.getString("text")) != null) {
                if (string.length() > 0) {
                    return string;
                }
            }
        } catch (Throwable th) {
            HLog.d("读配置失败(代读): " + th);
        }
        return null;
    }

    private static void apply(String str) {
        Map<String, String> parse = parse(str);
        blockSco = flag(parse, "block_sco", blockSco);
        blockCommDevice = flag(parse, "block_comm_device", blockCommDevice);
        hideScoDevices = flag(parse, "hide_sco_devices", hideScoDevices);
        forceMic = flag(parse, "force_mic", forceMic);
        voiceToMedia = flag(parse, "voice_to_media", voiceToMedia);
        keepModeNormal = flag(parse, "keep_mode_normal", keepModeNormal);
        onlyA2dp = flag(parse, "only_a2dp", onlyA2dp);
        logToFile = flag(parse, "log_file", logToFile);
        verbose = flag(parse, "verbose", verbose);
        srcTarget = intVal(parse, "src_target", srcTarget);
        extraOn = parseExtra(parse.get("apps_extra"), extraOn);
        appsOff = parseOff(parse.get("apps_off"));
        gameMode = flag(parse, "game_mode", gameMode);
        HLog.d("cfg reload " + dump());
        if (gameMode) {
            blockSco = true;
            blockCommDevice = true;
            hideScoDevices = true;
            forceMic = true;
            voiceToMedia = true;
            keepModeNormal = true;
            onlyA2dp = true;
        }
    }

    static Object contentResolver() {
        try {
            Object currentApplication = XposedHelpersCompat.currentApplication();
            if (currentApplication instanceof Context) {
                return ((Context) currentApplication).getContentResolver();
            }
        } catch (Throwable unused) {
        }
        try {
            Object invoke = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread", new Class[0]).invoke(null, new Object[0]);
            Object invoke2 = invoke.getClass().getMethod("getSystemContext", new Class[0]).invoke(invoke, new Object[0]);
            Object invoke3 = invoke2.getClass().getMethod("getContentResolver", new Class[0]).invoke(invoke2, new Object[0]);
            if (invoke3 != null) {
                return invoke3;
            }
        } catch (Throwable unused2) {
        }
        try {
            Object callStatic = XposedHelpersCompat.callStatic("android.app.AppGlobals", "getInitialApplication", new Object[0]);
            if (callStatic instanceof Context) {
                return ((Context) callStatic).getContentResolver();
            }
            return null;
        } catch (Throwable unused3) {
            return null;
        }
    }

    public static boolean flagOf(String str, String str2, boolean z) {
        try {
            return flag(parse(str), str2, z);
        } catch (Throwable unused) {
            return z;
        }
    }

    public static boolean readGameMode() {
        try {
            Map<String, String> parse = parse(readConfForApp());
            if (parse.isEmpty()) {
                return gameMode;
            }
            return flag(parse, "game_mode", gameMode);
        } catch (Throwable unused) {
            // 读失败时别谎报「开着」：返回内存里的真实值
            return gameMode;
        }
    }

    public static String readConfForApp() {
        try {
            File file = new File(CONF_PATH);
            return !file.exists() ? "" : Sink.readFile(file);
        } catch (Throwable unused) {
            return "";
        }
    }

    private static Map<String, String> parse(String str) {
        HashMap hashMap = new HashMap();
        if (str != null && !str.isEmpty()) {
            for (String str2 : str.split("\n")) {
                int indexOf = str2.indexOf(35);
                if (indexOf >= 0) {
                    str2 = str2.substring(0, indexOf);
                }
                String trim = str2.trim();
                int indexOf2 = trim.indexOf(61);
                if (indexOf2 > 0) {
                    hashMap.put(trim.substring(0, indexOf2).trim().toLowerCase(), trim.substring(indexOf2 + 1).trim());
                }
            }
        }
        return hashMap;
    }

    private static int intVal(Map<String, String> map, String str, int i) {
        String str2 = map.get(str);
        if (str2 == null) {
            return i;
        }
        try {
            return Integer.parseInt(str2.trim());
        } catch (Throwable unused) {
            return i;
        }
    }

    private static boolean flag(Map<String, String> map, String str, boolean z) {
        String str2 = map.get(str);
        if (str2 == null) {
            return z;
        }
        String trim = str2.trim();
        return "1".equals(trim) || "true".equalsIgnoreCase(trim) || "on".equalsIgnoreCase(trim) || "yes".equalsIgnoreCase(trim);
    }

    public static String dump() {
        StringBuilder sb = new StringBuilder("{game=");
        sb.append(gameMode);
        sb.append(",sco=");
        sb.append(blockSco);
        sb.append(",comm=");
        sb.append(blockCommDevice);
        sb.append(",hideSco=");
        sb.append(hideScoDevices);
        sb.append(",mic=");
        sb.append(forceMic);
        sb.append(",toMedia=");
        sb.append(voiceToMedia);
        sb.append(",modeNormal=");
        sb.append(keepModeNormal);
        sb.append(",onlyA2dp=");
        sb.append(onlyA2dp);
        sb.append(",srcTarget=");
        sb.append(srcTarget);
        sb.append(",verbose=");
        sb.append(verbose);
        sb.append(",conf=");
        sb.append(sLastText != null && sLastText.length() > 0 ? "本App" : "默认");
        sb.append("}");
        return sb.toString();
    }

    static String base(String str) {
        if (str == null) {
            return null;
        }
        int indexOf = str.indexOf(58);
        return indexOf > 0 ? str.substring(0, indexOf) : str;
    }

    public static boolean isOff(String str) {
        String base = base(str);
        if (base == null || appsOff == null || appsOff.isEmpty()) {
            return false;
        }
        for (String str2 : appsOff.split(",")) {
            if (base.equals(str2.trim())) {
                return true;
            }
        }
        return false;
    }

    /** 本进程是否还在「监听的应用」名单里（关掉某个 App 后，它进程里的钩子立刻让位）。 */
    public static boolean enabledHere() {
        String str = HookState.processName;
        if (str == null || str.isEmpty()) {
            return true;
        }
        String base = base(str);
        if (SELF.equals(base)) {
            return true;
        }
        return appEnabled(base);
    }

    public static boolean appEnabled(String str) {
        String base = base(str);
        if (base == null || isOff(base)) {
            return false;
        }
        for (String str2 : BUILTIN_APPS) {
            if (str2.equals(base)) {
                return true;
            }
        }
        boolean[] zArr = extraOn;
        for (int i = 0; i < EXTRA_APPS.length; i++) {
            if (EXTRA_APPS[i][0].equals(base)) {
                return i < zArr.length ? zArr[i] : true;
            }
        }
        return false;
    }

    static boolean[] parseExtra(String str, boolean[] zArr) {
        boolean[] zArr2 = {zArr[0], zArr[1], zArr[2], zArr[3]};
        if (str != null && str.trim().length() > 0) {
            String[] split = str.split(",");
            for (int i = 0; i < zArr2.length && i < split.length; i++) {
                String trim = split[i].trim();
                zArr2[i] = "1".equals(trim) || "true".equalsIgnoreCase(trim) || "on".equalsIgnoreCase(trim) || "yes".equalsIgnoreCase(trim);
            }
        }
        return zArr2;
    }

    static String parseOff(String str) {
        return str == null ? "" : str.replace(" ", "").trim();
    }

    public static String save(Map<String, String> map) {
        Map<String, String> current = current();
        if (map != null) {
            current.putAll(map);
        }
        return Sink.write(Sink.CONF_NAME, compose(current));
    }

    public static synchronized void forceReload() {
        sLastLoad = 0;
        sLastText = "";
        maybeReload();
    }
}
