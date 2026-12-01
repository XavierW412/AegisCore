package com.dsh.aegiscore;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

public final class Cfg {
    static final String ALT_CONF = "/data/misc/aegiscore/aegiscore.conf";
    public static final String CONF_PATH = "/sdcard/Download/AegisCore/aegiscore.conf";
    static final String LEGACY_CONF = "/sdcard/Download/DSH-Go/aegiscore.conf";
    public static final String HEADER = "# AegisCore 配置（改完保存，几秒内自动生效；1=开 0=关）\n";
    private static long sLastLoad;
    /** 配置每变一次 +1，系统层据此立刻松开/接管，不用等下一次请求。 */
    public static volatile long gen;
    private static volatile boolean sSrcAlt;
    static final String[][] KEYS = {new String[]{"game_mode", "1", "游戏开麦模式：下面几项全部打开"}, new String[]{"block_sco", "1", "拦截 App 主动切蓝牙通话(SCO/HFP)"}, new String[]{"block_comm_device", "1", "拦截 setCommunicationDevice(蓝牙耳机)"}, new String[]{"hide_sco_devices", "1", "枚举音频设备时藏掉蓝牙通话设备"}, new String[]{"force_mic", "1", "录音钉到机身麦克风(音源改 MIC)"}, new String[]{"voice_to_media", "1", "播放的通话音轨改成媒体用途(留 A2DP)"}, new String[]{"keep_mode_normal", "1", "连 setMode(IN_COMMUNICATION) 也改掉"}, new String[]{"only_a2dp", "1", "只在连着蓝牙耳机(A2DP)时才动手"}, new String[]{"sco_all", "1", "连系统内部(uid 1000)发起的 SCO 也拦：对付走 native 的 App"}, new String[]{"src_target", "1", "录音音源改成哪个：1=麦克风 6=语音识别 7=语音通信"}, new String[]{"log_file", "1", "日志写 /sdcard/Download/AegisCore/aegiscore.log"}, new String[]{"verbose", "1", "详细日志（每次调用都记）"}, new String[]{"legacy", "1", "1.1.3 兼容模式（默认开）：只拦 App 自己发起的 SCO，不跟拦系统内部(uid1000)的 SCO、不改流属性；\"拦通信设备\"仍独立生效"}, new String[]{"apps_extra", "1,1,1,1", "额外监听：抖音,抖音极速版,快手,快手极速版（1=监听 0=不管）"}, new String[]{"apps_off", "", "不想让模块管的包名，逗号分隔"}, new String[]{"apps_on", "", "额外想管的包名，逗号分隔（如 com.alibaba.android.rimet,com.ss.android.lark）"}, new String[]{"allow_speaker", "0", "允许通话里手动切外放（0=一直留在耳机；1=放行外放请求）"}, new String[]{"focus_help", "1", "通话时替 App 要一次通话焦点，让游戏/音乐自己压低（1=开）"}, new String[]{"tune_window", "60", "跟随窗口(秒) 20-600：App 请求通话后多久内也拦系统内部 SCO"}, new String[]{"tune_tick_active", "1000", "看门狗周期(毫秒) 500-5000"}, new String[]{"tune_tick_idle", "4000", "空闲周期(毫秒) 2000-15000"}, new String[]{"tune_pull", "3000", "拉回间隔(毫秒) 1000-15000"}, new String[]{"vol_mirror", "1", "通话时音量键细调：按键走媒体流（160 格，声音真会变），通话条不再被模块改写"}, new String[]{"strategy_pin", "1", "策略钉在 A2DP：真电话来了自动解钉"}, new String[]{"clear_stale", "1", "通话开始时清掉上一轮残留的 SCO 请求"}, new String[]{"notes_seen", "0", "更新说明已读版本（点过「不再显示」自动记，别手改）"}, new String[]{"donate_prompt", "", "首个版本的赞赏提示是否已经看过（自动记，别手改）"}, new String[]{"update_url", "http://121.40.161.18:3389/aegiscore/version.json", "检查更新的地址（改这里就能换服务器，留空用内置默认）"}, new String[]{"update_check", "0", "上次检查更新时间戳（自动记，别手改）"}, new String[]{"update_skip", "0", "跳过的新版本号，点过「跳过这版」会记这里"}, new String[]{"cmd", "", "内部用：给系统层发一次性命令（restore=清挂起+停SCO+回普通）"}, new String[]{"focus_gain", "4", "焦点强度：4=让别的 App 压低(duck) 3=让它们直接暂停/静音（有 App 不理 duck 时改成 3）"}};
    public static final String SELF = "com.dsh.aegiscore";
    public static final String[] BUILTIN_APPS = {"com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "com.tencent.wemeet"};
    public static final String[][] EXTRA_APPS = {{"com.ss.android.ugc.aweme", "抖音"}, {"com.ss.android.ugc.aweme.lite", "抖音极速版"}, {"com.smile.gifmaker", "快手"}, {"com.kuaishou.nebula", "快手极速版"}};
    public static final String[] BUILTIN_NAMES = {"微信", "QQ", "TIM", "腾讯会议"};
    /**
     * 同一款 App 的其它包名（国际版 / 历史包名）：{变体包名, 主包名}。
     * 变体跟着主包一起开关：关掉「腾讯会议」，com.tencent.wemeet.meeting 也一起放行。
     */
    public static final String[][] VARIANT_APPS = {{"com.tencent.wemeet.meeting", "com.tencent.wemeet"}};
    /** 用户在配置里手写的额外包名（com.foo,com.bar） */
    public static volatile String[] CUSTOM_APPS = new String[0];
    public static volatile boolean[] extraOn = {true, true, true, true};
    public static volatile String appsOff = "";
    public static final String DEFAULTS = compose(new HashMap());
    public static volatile boolean blockSco = true;
    public static volatile boolean blockCommDevice = true;
    public static volatile boolean gameMode = true;
    public static volatile boolean hideScoDevices = true;
    public static volatile boolean forceMic = true;
    public static volatile boolean voiceToMedia = true;
    /** 1.1.3 兼容模式：只拦 App 自己发起的 SCO，不管系统内部(uid 1000)发起的那些 */
    public static volatile boolean legacy = true;
    public static volatile boolean keepModeNormal = true;
    public static volatile boolean onlyA2dp = true;
    public static volatile boolean scoAll = true;
    /** 允许通话中手动切外放（0=一律留在耳机） */
    public static volatile boolean strategyPin = true;
    public static volatile boolean volMirror = true;
    public static volatile boolean clearStale = true;
    public static volatile boolean allowSpeaker = false;
    /** 通话期间替 App 申请通话焦点：让正在放音乐/游戏的 App 自己 duck 下去 */
    public static volatile boolean focusHelp = true;
    /** 内部命令通道：App 往 conf 写 cmd=restore-<时间戳>，系统层看到变化就执行一次 */
    public static volatile String cmd = "";
    public static volatile int tuneWindow = 60;
    public static volatile int tuneTickActive = 1000;
    public static volatile int tuneTickIdle = 4000;
    public static volatile int tunePull = 3000;
    /** 4=AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK（别的 App 压低） 3=GAIN_TRANSIENT（直接暂停） */
    public static volatile int focusGain = 4;
    public static volatile boolean logToFile = true;
    public static volatile boolean verbose = true;
    public static volatile int srcTarget = 1;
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

    static long sMirrorMtime;
    static long sLastProvider;

    /** 镜像文件的 mtime：只 stat，不起 binder、不叫醒 App 进程 */
    static long mirrorMtime() {
        try {
            java.io.File f = new java.io.File(ALT_CONF);
            return f.exists() ? f.lastModified() : 0L;
        } catch (Throwable unused) {
            return 0L;
        }
    }

    public static synchronized void maybeReload() {
        synchronized (Cfg.class) {
            long currentTimeMillis = System.currentTimeMillis();
            if (currentTimeMillis - sLastLoad < 1500) {
                return;
            }
            sLastLoad = currentTimeMillis;
            String readFileText;
            String str;
            if (isAppProcess() || HookState.attached) {
                // 自己就在 App/被注入进程里：直接读文件
                readFileText = readFileText();
                str = sSrcAlt ? "镜像" : "file";
            } else {
                // system_server 的读法（别每 1.5 秒去叫醒 App 进程）：
                // ① 先看镜像文件 mtime —— 改了才读，命中就是「改完立刻生效」
                //    （App 里保存设置时 Toggle/showSettings 都会 sync 镜像）
                // ② 镜像没变就不做事；每 10 秒才用 provider 问一次 App 进程，
                //    兜住「用户手改 /sdcard 的 conf、镜像没同步」这种情况
                long mt = mirrorMtime();
                if (mt > 0 && mt != sMirrorMtime) {
                    sMirrorMtime = mt;
                    readFileText = readFileText();
                    str = sSrcAlt ? "镜像" : "file";
                } else {
                    readFileText = null;
                    str = "镜像";
                }
                // ★ 只有"镜像根本不存在"时才用 provider 兜底：
                //   system_server 每 10 秒去 call 一次 App 的 provider，会在 App 没开时
                //   把它反复拉起来（耗电、还让人以为谁在用手机）。镜像正常时不需要。
                if ((readFileText == null || readFileText.length() == 0)
                        && sMirrorMtime <= 0
                        && currentTimeMillis - sLastProvider > 10000L) {
                    sLastProvider = currentTimeMillis;
                    readFileText = readViaProvider();
                    str = "provider";
                    if (readFileText == null || readFileText.length() == 0) {
                        readFileText = readFileText();
                        str = sSrcAlt ? "镜像" : "file";
                    }
                }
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

    /**
     * 当前是不是本 App 自己的进程。
     * 不能只看 HookState.attached：作用域只勾「系统框架」时 App 进程没被注入，
     * attached=false，就会错走 system_server 那套"只看镜像 mtime"的读法，
     * 结果 App 里读配置永远读到默认值（自检 ① 就是这样失败的）。
     */
    static boolean isAppProcess() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app == null) {
                return false;
            }
            String p = ((android.content.Context) app).getPackageName();
            return SELF.equals(p);
        } catch (Throwable th) {
            return false;
        }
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
        // 读到半截（写入瞬间被读到、U 盘式目录权限抖一下）时别把配置洗成默认值：
        // 正常配置一定带 game_mode 这一行，没有就当这次读取失败，保留上一次的值。
        if (str == null || !str.contains("game_mode")) {
            sSrcAlt = false;
            return;
        }
        Map<String, String> parse = parse(str);
        blockSco = flag(parse, "block_sco", blockSco);
        blockCommDevice = flag(parse, "block_comm_device", blockCommDevice);
        hideScoDevices = flag(parse, "hide_sco_devices", hideScoDevices);
        forceMic = flag(parse, "force_mic", forceMic);
        voiceToMedia = flag(parse, "voice_to_media", voiceToMedia);
        legacy = flag(parse, "legacy", legacy);
        keepModeNormal = flag(parse, "keep_mode_normal", keepModeNormal);
        onlyA2dp = flag(parse, "only_a2dp", onlyA2dp);
        scoAll = flag(parse, "sco_all", scoAll);
        strategyPin = flag(parse, "strategy_pin", strategyPin);
        volMirror = flag(parse, "vol_mirror", volMirror);
        clearStale = flag(parse, "clear_stale", clearStale);
        allowSpeaker = flag(parse, "allow_speaker", allowSpeaker);
        focusHelp = flag(parse, "focus_help", focusHelp);
        tuneWindow = clamp(intVal(parse, "tune_window", tuneWindow), 20, 600);
        tuneTickActive = clamp(intVal(parse, "tune_tick_active", tuneTickActive), 500, 5000);
        tuneTickIdle = clamp(intVal(parse, "tune_tick_idle", tuneTickIdle), 2000, 15000);
        tunePull = clamp(intVal(parse, "tune_pull", tunePull), 1000, 15000);
        String c = parse.get("cmd");
        cmd = c == null ? "" : c.trim();
        String fg = parse.get("focus_gain");
        if (fg != null) {
            try {
                int g = Integer.parseInt(fg.trim());
                if (g == 3 || g == 4) {
                    focusGain = g;
                }
            } catch (Throwable unused) {
            }
        }
        logToFile = flag(parse, "log_file", logToFile);
        verbose = flag(parse, "verbose", verbose);
        srcTarget = intVal(parse, "src_target", srcTarget);
        extraOn = parseExtra(parse.get("apps_extra"), extraOn);
        CUSTOM_APPS = parseNames(parse.get("apps_on"));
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
            scoAll = true;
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
        sb.append(",legacy=");
        sb.append(legacy);
        sb.append(",modeNormal=");
        sb.append(keepModeNormal);
        sb.append(",onlyA2dp=");
        sb.append(onlyA2dp);
        sb.append(",srcTarget=");
        sb.append(srcTarget);
        sb.append(",scoAll=");
        sb.append(scoAll);
        sb.append(",speaker=");
        sb.append(allowSpeaker);
        sb.append(",focus=");
        sb.append(focusHelp);
        sb.append(",cmd=").append(cmd);
        sb.append(",win=").append(tuneWindow).append("s,tick=").append(tuneTickActive).append(",").append(tuneTickIdle).append(",pull=").append(tunePull);
        sb.append(",gain=");
        sb.append(focusGain);
        sb.append(",custom=");
        sb.append(CUSTOM_APPS.length);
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

    /** 变体包名 → 主包名（不是变体就原样返回） */
    public static String canonical(String str) {
        if (str == null) {
            return null;
        }
        for (String[] v : VARIANT_APPS) {
            if (v[0].equals(str)) {
                return v[1];
            }
        }
        return str;
    }

    public static boolean appEnabled(String str) {
        String base = base(str);
        if (base == null) {
            return false;
        }
        // 变体包名（腾讯会议旧包等）归到主包上：主包关了，变体也一起关
        String canon = canonical(base);
        if (isOff(canon)) {
            return false;
        }
        for (String str2 : BUILTIN_APPS) {
            if (str2.equals(canon)) {
                return true;
            }
        }
        boolean[] zArr = extraOn;
        for (int i = 0; i < EXTRA_APPS.length; i++) {
            if (EXTRA_APPS[i][0].equals(canon)) {
                return i < zArr.length ? zArr[i] : true;
            }
        }
        // 配置里手写的包名（apps_on）→ 一并认
        for (String c : CUSTOM_APPS) {
            if (c.equals(base) || c.equals(canon)) {
                return true;
            }
        }
        return false;
    }

    /** 给自检用：当前手写包名拼回逗号串 */
    public static String customCsv() {
        StringBuilder sb = new StringBuilder();
        for (String c : CUSTOM_APPS) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    static String[] parseNames(String str) {
        if (str == null || str.trim().length() == 0) {
            return new String[0];
        }
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        for (String one : str.split(",")) {
            String t = one.trim();
            if (t.length() > 0 && t.indexOf('.') > 0) {
                list.add(t);
            }
        }
        return list.toArray(new String[0]);
    }

    static boolean[] parseExtra(String str, boolean[] zArr) {
        boolean[] zArr2 = new boolean[EXTRA_APPS.length];
        for (int i = 0; i < zArr2.length; i++) {
            zArr2[i] = i < zArr.length ? zArr[i] : true;
        }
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

    static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 加锁：更新线程和界面线程会并发保存，原来读-改-写会互相覆盖丢键。 */
    public static synchronized String save(Map<String, String> map) {
        Map<String, String> current = current();
        if (map != null) {
            current.putAll(map);
        }
        String text = compose(current);
        // 直接写 CONF_PATH，不再走 Sink.write：Sink 会缓存"第一个能写的目录"，
        // 万一缓存的是旧目录（DSH-Go/Download），配置就写到别处、读的还是老文件。
        try {
            java.io.File f = new java.io.File(CONF_PATH);
            java.io.File dir = f.getParentFile();
            if (dir != null && !dir.exists()) {
                dir.mkdirs();
            }
            // 先写临时文件再改名：写到一半被杀掉也不会留下半截配置
            java.io.File tmp = new java.io.File(f.getAbsolutePath() + ".tmp");
            java.io.FileOutputStream out = new java.io.FileOutputStream(tmp, false);
            try {
                out.write(text.getBytes("UTF-8"));
                out.flush();
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(f)) {
                // rename 失败（个别 FUSE 挂载）：退回直接覆盖
                java.io.FileOutputStream out2 = new java.io.FileOutputStream(f, false);
                try {
                    out2.write(text.getBytes("UTF-8"));
                    out2.flush();
                } finally {
                    out2.close();
                }
                tmp.delete();
            }
            return f.getAbsolutePath();
        } catch (Throwable th) {
            // 落到 Sink 再试一次（至少别丢配置）
            String p = Sink.write(Sink.CONF_NAME, text);
            return p;
        }
    }

    public static synchronized void forceReload() {
        sLastLoad = 0;
        sLastText = "";
        maybeReload();
    }
}
