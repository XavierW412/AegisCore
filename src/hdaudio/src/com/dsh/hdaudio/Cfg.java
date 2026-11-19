package com.dsh.hdaudio;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

/**
 * 配置：/sdcard/Download/DSH-Go/hdaudio.conf
 * 写不出就不用管，程序用默认值。改完不用重装模块，几秒后自动生效。
 */
public final class Cfg {

    public static final String CONF_PATH = "/sdcard/Download/DSH-Go/hdaudio.conf";

    /** 配置项：{键, 默认值, 说明}，顺序就是文件里的顺序 */
    static final String[][] KEYS = {
            {"game_mode", "1", "游戏开麦模式：下面几项全部打开"},
            {"block_sco", "1", "拦截 App 主动切蓝牙通话(SCO/HFP)"},
            {"block_comm_device", "1", "拦截 setCommunicationDevice(蓝牙耳机)"},
            {"hide_sco_devices", "1", "枚举音频设备时藏掉蓝牙通话设备"},
            {"force_mic", "1", "录音钉到机身麦克风(音源改 MIC)"},
            {"voice_to_media", "1", "播放的通话音轨改成媒体用途(留 A2DP)"},
            {"keep_mode_normal", "1", "连 setMode(IN_COMMUNICATION) 也改掉"},
            {"only_a2dp", "1", "只在连着蓝牙耳机(A2DP)时才动手"},
            {"src_target", "1", "录音音源改成哪个：1=麦克风 6=语音识别 7=语音通信"},
            {"log_file", "1", "日志写 /sdcard/Download/DSH-Go/hdaudio.log"},
            {"verbose", "1", "详细日志（每次调用都记）"},
    };

    public static final String HEADER = "# SoundBarrier 配置（改完保存，几秒内自动生效；1=开 0=关）\n";

    /** 由 KEYS 生成一份完整、干净的配置文本 */
    public static String compose(Map<String, String> kv) {
        StringBuilder sb = new StringBuilder(HEADER);
        for (String[] k : KEYS) {
            String v = kv.get(k[0]);
            sb.append(k[0]).append('=').append(v == null ? k[1] : v);
            sb.append("  # ").append(k[2]).append('\n');
        }
        return sb.toString();
    }

    public static final String DEFAULTS = compose(new HashMap<String, String>());

    /** 当前配置（文件没有就用默认值） */
    public static Map<String, String> current() {
        Map<String, String> kv;
        try {
            kv = parse(readConfForApp());
        } catch (Throwable t) {
            kv = new HashMap<String, String>();
        }
        if (kv.isEmpty()) {
            kv = parse(DEFAULTS);
        }
        return kv;
    }

    /** 改一个开关并把整份配置写回（去重、去重影） */
    public static String setFlag(String key, boolean val) {
        Map<String, String> kv = current();
        kv.put(key, val ? "1" : "0");
        return Sink.write(Sink.CONF_NAME, compose(kv));
    }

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

    private static long sLastLoad;
    private static long sLastStamp = -1;

    private Cfg() {
    }

    public static synchronized void maybeReload() {
        long now = System.currentTimeMillis();
        if (now - sLastLoad < 4000) {
            return;
        }
        sLastLoad = now;
        File f = new File(CONF_PATH);
        long stamp = f.exists() ? f.lastModified() : -1;
        if (stamp == sLastStamp) {
            return;
        }
        sLastStamp = stamp;
        load(f);
    }

    private static void load(File f) {
        Map<String, String> kv = parse(readText(f));
        blockSco = flag(kv, "block_sco", blockSco);
        blockCommDevice = flag(kv, "block_comm_device", blockCommDevice);
        hideScoDevices = flag(kv, "hide_sco_devices", hideScoDevices);
        forceMic = flag(kv, "force_mic", forceMic);
        voiceToMedia = flag(kv, "voice_to_media", voiceToMedia);
        keepModeNormal = flag(kv, "keep_mode_normal", keepModeNormal);
        onlyA2dp = flag(kv, "only_a2dp", onlyA2dp);
        logToFile = flag(kv, "log_file", logToFile);
        verbose = flag(kv, "verbose", verbose);
        srcTarget = intVal(kv, "src_target", srcTarget);
        gameMode = flag(kv, "game_mode", gameMode);
        if (gameMode) {
            // 游戏开麦：一整套一起上
            blockSco = true;
            blockCommDevice = true;
            hideScoDevices = true;
            forceMic = true;
            voiceToMedia = true;
            keepModeNormal = true;
            onlyA2dp = true;
        }
    }

    /** 先自己读；读不到（别的 App 没存储权限）就走本模块的 App 代读 */
    private static String readText(File f) {
        if (f.exists()) {
            try {
                StringBuilder sb = new StringBuilder(1024);
                BufferedReader r = new BufferedReader(new FileReader(f));
                try {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                } finally {
                    r.close();
                }
                if (sb.length() > 0) {
                    return sb.toString();
                }
            } catch (Throwable t) {
                HLog.d("读配置失败(自己读): " + t);
            }
        }
        try {
            Object app = XposedHelpersCompat.currentApplication();
            if (app instanceof android.content.Context) {
                android.os.Bundle b = ((android.content.Context) app).getContentResolver()
                        .call(HLog.SINK_URI, "conf", null, null);
                if (b != null) {
                    String text = b.getString("text");
                    if (text != null && text.length() > 0) {
                        HLog.d("配置改走本 App 代读 ✓");
                        return text;
                    }
                }
            }
        } catch (Throwable t) {
            HLog.d("读配置失败(代读): " + t);
        }
        return "";
    }

    private static Map<String, String> parse(String text) {
        Map<String, String> kv = new HashMap<String, String>();
        if (text == null || text.isEmpty()) {
            return kv;
        }
        for (String raw : text.split("\n")) {
            String line = raw;
            int hash = line.indexOf('#');
            if (hash >= 0) {
                line = line.substring(0, hash);
            }
            line = line.trim();
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            kv.put(line.substring(0, eq).trim().toLowerCase(), line.substring(eq + 1).trim());
        }
        return kv;
    }

    private static int intVal(Map<String, String> kv, String key, int def) {
        String v = kv.get(key);
        if (v == null) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    private static boolean flag(Map<String, String> kv, String key, boolean def) {
        String v = kv.get(key);
        if (v == null) {
            return def;
        }
        v = v.trim();
        return "1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v);
    }

    public static String dump() {
        return "{game=" + gameMode + ",sco=" + blockSco + ",comm=" + blockCommDevice + ",hideSco=" + hideScoDevices
                + ",mic=" + forceMic + ",toMedia=" + voiceToMedia + ",modeNormal=" + keepModeNormal
                + ",onlyA2dp=" + onlyA2dp + ",srcTarget=" + srcTarget + ",verbose=" + verbose
                + ",conf=" + (sLastStamp > 0 ? "本App" : "默认") + "}";
    }
}
