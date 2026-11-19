package com.dsh.aegiscore;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 真正下钩子的地方。
 *
 * 设计原则：
 *  1) 开关在调用时读，改配置文件不用重启；
 *  2) 默认只在连着蓝牙耳机（A2DP）时才动手，没连耳机完全放行；
 *  3) 每个钩子都包在 SafeHook 里，模块自己有 bug 也不会把 App 搞崩；
 *  4) 钩子装没装上都会记录，自检界面能看。
 */
public final class AudioHooks {

    static final int T_BT_SCO = 7;
    static final int T_BT_A2DP = 8;
    static final int T_BUILTIN_MIC = 15;
    static final int T_BLE_HEADSET = 26;
    static final int T_BLE_SPEAKER = 27;

    static final int MODE_NORMAL = 0;
    static final int MODE_IN_COMMUNICATION = 3;

    static final int STREAM_VOICE_CALL = 0;
    static final int STREAM_MUSIC = 3;

    static final int USAGE_MEDIA = 1;
    static final int USAGE_VOICE_COMMUNICATION = 2;
    static final int USAGE_VOICE_COMMUNICATION_SIGNALLING = 3;

    static final int SRC_DEFAULT = 0;
    static final int SRC_MIC = 1;
    static final int SRC_CAMCORDER = 5;
    static final int SRC_VOICE_RECOGNITION = 6;
    static final int SRC_VOICE_COMMUNICATION = 7;
    static final int SRC_UNPROCESSED = 9;

    static volatile AudioManager sAm;
    static final ThreadLocal<Boolean> IN_DEVICES = new ThreadLocal<Boolean>();

    static final List<String> OK = new ArrayList<String>();
    static final List<String> FAIL = new ArrayList<String>();

    private AudioHooks() {
    }

    public static String install(XC_LoadPackage.LoadPackageParam lp) {
        OK.clear();
        FAIL.clear();
        try {
            audioManagerHooks();
        } catch (Throwable t) {
            HLog.d("AudioManager 钩子整体失败: " + t);
        }
        try {
            audioRecordHooks();
        } catch (Throwable t) {
            HLog.d("AudioRecord 钩子整体失败: " + t);
        }
        try {
            audioTrackHooks();
        } catch (Throwable t) {
            HLog.d("AudioTrack 钩子整体失败: " + t);
        }
        HookState.hookTotal = OK.size();
        try {
            HLog.d("音频状态: " + BtState.describe() + " 输出设备: " + BtState.devices());
        } catch (Throwable t) {
            HLog.d("设备快照失败: " + t);
        }
        String report = "钩子成功 " + OK.size() + " 个: " + OK
                + (FAIL.isEmpty() ? "" : "；失败 " + FAIL.size() + " 个: " + FAIL);
        HookState.hookReport = report;
        return report;
    }

    // ────────────────────────────── 工具 ──────────────────────────────

    static void hook(Class<?> cls, String name, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllMethods(cls, name, cb);
            OK.add(cls.getSimpleName() + "." + name);
        } catch (Throwable t) {
            FAIL.add(cls.getSimpleName() + "." + name + "(" + brief(t) + ")");
        }
    }

    static void hookCtors(Class<?> cls, XC_MethodHook cb) {
        try {
            XposedBridge.hookAllConstructors(cls, cb);
            OK.add(cls.getSimpleName() + ".<init>");
        } catch (Throwable t) {
            FAIL.add(cls.getSimpleName() + ".<init>(" + brief(t) + ")");
        }
    }

    static String brief(Throwable t) {
        String m = t.toString();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }

    static Class<?> returnType(XC_MethodHook.MethodHookParam p) {
        if (p.method instanceof Method) {
            return ((Method) p.method).getReturnType();
        }
        return null;
    }

    static void grabAm(XC_MethodHook.MethodHookParam p) {
        if (sAm == null && p.thisObject instanceof AudioManager) {
            sAm = (AudioManager) p.thisObject;
        }
    }

    static synchronized AudioManager am() {
        if (sAm != null) {
            return sAm;
        }
        try {
            Object app = XposedHelpersCompat.currentApplication();
            if (app != null) {
                Object svc = XposedHelpersCompat.callMethod(app, "getSystemService", android.content.Context.AUDIO_SERVICE);
                if (svc instanceof AudioManager) {
                    sAm = (AudioManager) svc;
                }
            }
        } catch (Throwable t) {
            HLog.d("拿 AudioManager 失败: " + brief(t));
        }
        return sAm;
    }

    static boolean isBtCallType(int type) {
        return type == T_BT_SCO || type == T_BLE_HEADSET || type == T_BLE_SPEAKER;
    }

    static boolean btGuard() {
        if (!Cfg.onlyA2dp) {
            return true;
        }
        return BtState.a2dp();
    }

    static boolean a2dpPresent() {
        return BtState.a2dp();
    }

    static AudioDeviceInfo firstOf(int type, boolean input) {
        AudioManager a = am();
        if (a == null) {
            return null;
        }
        Boolean prev = IN_DEVICES.get();
        if (Boolean.TRUE.equals(prev)) {
            return null;
        }
        IN_DEVICES.set(Boolean.TRUE);
        try {
            AudioDeviceInfo[] list = a.getDevices(input
                    ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : list) {
                if (d.getType() == type) {
                    return d;
                }
            }
        } catch (Throwable t) {
            HLog.d("找设备失败: " + brief(t));
        } finally {
            if (prev == null) {
                IN_DEVICES.remove();
            } else {
                IN_DEVICES.set(prev);
            }
        }
        return null;
    }

    public static String dev(AudioDeviceInfo d) {
        if (d == null) {
            return "null";
        }
        return "id=" + d.getId() + " type=" + d.getType() + " name=" + d.getProductName()
                + (d.isSource() ? "[in]" : "") + (d.isSink() ? "[out]" : "");
    }

    static AudioAttributes toMedia() {
        return new AudioAttributes.Builder()
                .setUsage(USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    // ────────────────────────── AudioManager ──────────────────────────

    static void audioManagerHooks() {
        for (String name : new String[]{
                "startBluetoothSco", "startBluetoothScoOn", "stopBluetoothSco",
                "stopBluetoothScoOn", "setBluetoothScoOn"}) {
            hook(AudioManager.class, name, scoBlocker(name));
        }

        hook(AudioManager.class, "isBluetoothScoOn", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                if (!Cfg.blockSco || !btGuard()) {
                    return;
                }
                HookState.blockedScoInfo++;
                HLog.d("isBluetoothScoOn() -> false");
                p.setResult(Boolean.FALSE);
            }
        });

        hook(AudioManager.class, "isBluetoothScoAvailableOffCall", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                if (!Cfg.blockSco || !btGuard()) {
                    return;
                }
                HookState.blockedScoInfo++;
                p.setResult(Boolean.FALSE);
            }
        });

        hook(AudioManager.class, "setCommunicationDevice", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                if (p.args == null || p.args.length == 0 || !(p.args[0] instanceof AudioDeviceInfo)) {
                    return;
                }
                AudioDeviceInfo d = (AudioDeviceInfo) p.args[0];
                HLog.d("setCommunicationDevice -> " + dev(d));
                if (!Cfg.blockCommDevice || !btGuard() || !isBtCallType(d.getType())) {
                    return;
                }
                HookState.blockedCommDev++;
                HLog.d("  ^ 拦下（保持 A2DP）");
                p.setResult(Boolean.TRUE);
            }
        });

        hook(AudioManager.class, "clearCommunicationDevice", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                HLog.d("clearCommunicationDevice()");
            }
        });

        hook(AudioManager.class, "getCommunicationDevice", new SafeHook() {
            @Override
            protected void after(MethodHookParam p) {
                Object r = p.getResult();
                if (r instanceof AudioDeviceInfo) {
                    HLog.d("getCommunicationDevice -> " + dev((AudioDeviceInfo) r));
                }
            }
        });

        hook(AudioManager.class, "setMode", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                Cfg.maybeReload();
                int mode = p.args != null && p.args.length > 0 && p.args[0] instanceof Integer
                        ? (Integer) p.args[0] : -1;
                HLog.d("setMode(" + mode + ") " + BtState.describe()
                        + (mode == MODE_IN_COMMUNICATION ? caller() : ""));
                if (Cfg.keepModeNormal && Cfg.blockSco && mode == MODE_IN_COMMUNICATION && btGuard()) {
                    p.args[0] = MODE_NORMAL;
                    HLog.d("  ^ 改写成 MODE_NORMAL");
                }
            }
        });

        hook(AudioManager.class, "setBluetoothA2dpOn", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                HLog.d("setBluetoothA2dpOn" + Arrays.toString(p.args));
                if (Cfg.blockSco && p.args != null && p.args.length > 0 && Boolean.FALSE.equals(p.args[0])
                        && BtState.a2dp()) {
                    p.args[0] = Boolean.TRUE;
                    HookState.blockedScoInfo++;
                    HLog.d("  ^ 改成 true（别把 A2DP 关掉）");
                }
            }
        });

        hook(AudioManager.class, "setSpeakerphoneOn", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                HLog.d("setSpeakerphoneOn" + Arrays.toString(p.args));
            }
        });

        hook(AudioManager.class, "getDevices", new SafeHook() {
            @Override
            protected void after(MethodHookParam p) {
                Cfg.maybeReload();
                if (!Cfg.hideScoDevices || Boolean.TRUE.equals(IN_DEVICES.get())) {
                    return;
                }
                grabAm(p);
                Object r = p.getResult();
                if (!(r instanceof AudioDeviceInfo[])) {
                    return;
                }
                if (!btGuard()) {
                    return;
                }
                AudioDeviceInfo[] arr = (AudioDeviceInfo[]) r;
                List<AudioDeviceInfo> keep = new ArrayList<AudioDeviceInfo>(arr.length);
                for (AudioDeviceInfo d : arr) {
                    if (!isBtCallType(d.getType())) {
                        keep.add(d);
                    }
                }
                if (keep.size() != arr.length) {
                    p.setResult(keep.toArray(new AudioDeviceInfo[0]));
                    HookState.deviceListRewrites++;
                    HLog.d("设备表藏掉 " + (arr.length - keep.size()) + " 个蓝牙通话设备");
                }
            }
        });
    }

    static SafeHook scoBlocker(final String name) {
        return new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                grabAm(p);
                Cfg.maybeReload();
                if (!Cfg.blockSco || !btGuard()) {
                    return;
                }
                HookState.blockedSco++;
                HLog.d("拦 " + name + Arrays.toString(p.args == null ? new Object[0] : p.args));
                Class<?> rt = returnType(p);
                if (rt == boolean.class) {
                    p.setResult(Boolean.TRUE);
                } else if (rt == int.class) {
                    p.setResult(0);
                } else {
                    p.setResult(null);
                }
            }
        };
    }

    // ─────────────────────────── 录音 ───────────────────────────

    static void audioRecordHooks() {
        hookCtors(AudioRecord.class, new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                Cfg.maybeReload();
                HLog.d("new AudioRecord" + Arrays.toString(p.args) + caller());
                if (!Cfg.forceMic || !btGuard() || p.args == null || p.args.length == 0) {
                    return;
                }
                if (p.args[0] instanceof AudioAttributes) {
                    rewriteRecordAttributes(p, 0);
                    return;
                }
                if (p.args[0] instanceof Integer) {
                    rewriteSource(p, 0);
                }
            }
        });

        hook(AudioRecord.class, "startRecording", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                HLog.d("AudioRecord.startRecording" + caller());
                try {
                    Object r = p.thisObject;
                    Object src = XposedHelpersCompat.callMethod(r, "getAudioSource");
                    HLog.d("  ^ 实际音源=" + src + " 设备=" + dev((AudioDeviceInfo)
                            XposedHelpersCompat.callMethod(r, "getRoutedDevice")));
                } catch (Throwable ignored) {
                }
            }
        });

        hook(AudioRecord.class, "setPreferredDevice", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                if (!Cfg.forceMic || !btGuard() || p.args == null || p.args.length == 0
                        || !(p.args[0] instanceof AudioDeviceInfo)) {
                    return;
                }
                AudioDeviceInfo d = (AudioDeviceInfo) p.args[0];
                HLog.d("AudioRecord.setPreferredDevice " + dev(d));
                if (!isBtCallType(d.getType())) {
                    return;
                }
                AudioDeviceInfo mic = firstOf(T_BUILTIN_MIC, true);
                if (mic != null) {
                    p.args[0] = mic;
                    HookState.micRewrites++;
                    HLog.d("  ^ 换成机身麦 " + dev(mic));
                } else {
                    HLog.d("  ^ 没找到机身麦，放行");
                }
            }
        });

        hook(AudioRecord.class, "getPreferredDevice", new SafeHook() {
            @Override
            protected void after(MethodHookParam p) {
                Object r = p.getResult();
                if (!(r instanceof AudioDeviceInfo) || !isBtCallType(((AudioDeviceInfo) r).getType())) {
                    return;
                }
                AudioDeviceInfo mic = firstOf(T_BUILTIN_MIC, true);
                if (mic != null) {
                    p.setResult(mic);
                }
            }
        });

        try {
            Class<?> b = Class.forName("android.media.AudioRecord$Builder", false, AudioRecord.class.getClassLoader());
            hook(b, "setAudioSource", new SafeHook() {
                @Override
                protected void before(MethodHookParam p) {
                    Cfg.maybeReload();
                    if (!Cfg.forceMic || !btGuard() || p.args == null || p.args.length == 0
                            || !(p.args[0] instanceof Integer)) {
                        return;
                    }
                    HLog.d("Builder.setAudioSource(" + p.args[0] + ")" + caller());
                    rewriteSource(p, 0);
                }
            });
            hook(b, "build", new SafeHook() {
                @Override
                protected void after(MethodHookParam p) {
                    if (p.getResult() instanceof AudioRecord) {
                        HLog.d("AudioRecord.Builder.build 完成" + caller());
                    }
                }
            });
        } catch (Throwable t) {
            FAIL.add("AudioRecord.Builder(" + brief(t) + ")");
        }
    }

    /** 把“语音通信音源”改成普通麦克风（游戏开麦的做法） */
    static void rewriteSource(XC_MethodHook.MethodHookParam p, int idx) {
        int src = (Integer) p.args[idx];
        int target = Cfg.srcTarget;
        if (src == target) {
            return;
        }
        if (src != SRC_VOICE_COMMUNICATION) {
            return;
        }
        p.args[idx] = target;
        HookState.micRewrites++;
        HLog.d("  ^ 音源 " + src + " -> " + target + "（不再触发通话路由）");
    }

    /** AudioRecord(AudioAttributes, ...) 这一支：重建一份 capture preset=MIC 的属性 */
    static void rewriteRecordAttributes(XC_MethodHook.MethodHookParam p, int idx) {
        AudioAttributes a = (AudioAttributes) p.args[idx];
        int preset = -1;
        try {
            Object v = XposedHelpersCompat.callMethod(a, "getCapturePreset");
            if (v instanceof Integer) {
                preset = (Integer) v;
            }
        } catch (Throwable ignored) {
        }
        HLog.d("  ^ AudioAttributes 构造，capturePreset=" + preset);
        if (preset != SRC_VOICE_COMMUNICATION) {
            return;
        }
        try {
            AudioAttributes.Builder b = new AudioAttributes.Builder()
                    .setUsage(USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH);
            XposedHelpersCompat.callMethod(b, "setInternalCapturePreset", Cfg.srcTarget);
            p.args[idx] = b.build();
            HookState.micRewrites++;
            HLog.d("  ^ 属性改成 capturePreset=" + Cfg.srcTarget);
        } catch (Throwable t) {
            HLog.d("  ^ 重建属性失败: " + brief(t));
        }
    }

    /** 调用者栈（只留 App 自己的帧，用来认出是谁在调） */
    static String caller() {
        if (!Cfg.verbose) {
            return "";
        }
        try {
            StackTraceElement[] st = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (StackTraceElement e : st) {
                String c = e.getClassName();
                if (c.startsWith("android.") || c.startsWith("java.") || c.startsWith("com.dsh.aegiscore")
                        || c.startsWith("de.robv") || c.startsWith("com.android.internal")
                        || c.startsWith("androidx.") || c.startsWith("reflect.")) {
                    continue;
                }
                sb.append(" ← ").append(c).append('.').append(e.getMethodName());
                if (++n >= 3) {
                    break;
                }
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    // ─────────────────────────── 播放 ───────────────────────────

    static void audioTrackHooks() {
        hookCtors(AudioTrack.class, new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                Cfg.maybeReload();
                HLog.d("new AudioTrack" + Arrays.toString(p.args) + caller());
                if (!Cfg.voiceToMedia || !btGuard() || p.args == null || p.args.length == 0) {
                    return;
                }
                if (p.args[0] instanceof AudioAttributes) {
                    AudioAttributes a = (AudioAttributes) p.args[0];
                    int u = a.getUsage();
                    if (u == USAGE_VOICE_COMMUNICATION || u == USAGE_VOICE_COMMUNICATION_SIGNALLING) {
                        p.args[0] = toMedia();
                        HookState.trackRewrites++;
                        HLog.d("  ^ usage " + u + " -> MEDIA（留 A2DP）");
                    }
                } else if (p.args[0] instanceof Integer) {
                    int st = (Integer) p.args[0];
                    if (st == STREAM_VOICE_CALL) {
                        p.args[0] = STREAM_MUSIC;
                        HookState.trackRewrites++;
                        HLog.d("  ^ streamType VOICE_CALL -> MUSIC");
                    }
                }
            }
        });

        try {
            Class<?> b = Class.forName("android.media.AudioTrack$Builder", false, AudioTrack.class.getClassLoader());
            hook(b, "setAudioAttributes", new SafeHook() {
                @Override
                protected void before(MethodHookParam p) {
                    if (!Cfg.voiceToMedia || !btGuard() || p.args == null || p.args.length == 0
                            || !(p.args[0] instanceof AudioAttributes)) {
                        return;
                    }
                    AudioAttributes a = (AudioAttributes) p.args[0];
                    int u = a.getUsage();
                    if (u == USAGE_VOICE_COMMUNICATION || u == USAGE_VOICE_COMMUNICATION_SIGNALLING) {
                        p.args[0] = toMedia();
                        HookState.trackRewrites++;
                        HLog.d("Builder.setAudioAttributes usage " + u + " -> MEDIA");
                    }
                }
            });
        } catch (Throwable t) {
            FAIL.add("AudioTrack.Builder(" + brief(t) + ")");
        }

        try {
            Class<?> ab = Class.forName("android.media.AudioAttributes$Builder", false,
                    AudioTrack.class.getClassLoader());
            hook(ab, "setUsage", new SafeHook() {
                @Override
                protected void before(MethodHookParam p) {
                    Cfg.maybeReload();
                    if (!Cfg.voiceToMedia || !btGuard() || p.args == null || p.args.length == 0
                            || !(p.args[0] instanceof Integer)) {
                        return;
                    }
                    int u = (Integer) p.args[0];
                    if (u == USAGE_VOICE_COMMUNICATION || u == USAGE_VOICE_COMMUNICATION_SIGNALLING) {
                        p.args[0] = USAGE_MEDIA;
                        HookState.trackRewrites++;
                        HLog.d("AudioAttributes.setUsage " + u + " -> MEDIA" + caller());
                    }
                }
            });
        } catch (Throwable t) {
            FAIL.add("AudioAttributes.Builder(" + brief(t) + ")");
        }

        hook(AudioTrack.class, "setPreferredDevice", new SafeHook() {
            @Override
            protected void before(MethodHookParam p) {
                if (p.args == null || p.args.length == 0 || !(p.args[0] instanceof AudioDeviceInfo)) {
                    return;
                }
                AudioDeviceInfo d = (AudioDeviceInfo) p.args[0];
                HLog.d("AudioTrack.setPreferredDevice " + dev(d));
                if (!btGuard() || !isBtCallType(d.getType())) {
                    return;
                }
                AudioDeviceInfo a2dp = firstOf(T_BT_A2DP, false);
                if (a2dp != null) {
                    p.args[0] = a2dp;
                    HookState.trackRewrites++;
                    HLog.d("  ^ 换成 A2DP " + dev(a2dp));
                }
            }
        });
    }
}
