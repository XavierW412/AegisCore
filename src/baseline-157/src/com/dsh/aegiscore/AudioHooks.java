package com.dsh.aegiscore;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/* loaded from: classes.dex */
public final class AudioHooks {
    static final int MODE_IN_COMMUNICATION = 3;
    static final int MODE_NORMAL = 0;
    static final int SRC_CAMCORDER = 5;
    static final int SRC_DEFAULT = 0;
    static final int SRC_MIC = 1;
    static final int SRC_UNPROCESSED = 9;
    static final int SRC_VOICE_COMMUNICATION = 7;
    static final int SRC_VOICE_RECOGNITION = 6;
    static final int STREAM_MUSIC = 3;
    static final int STREAM_VOICE_CALL = 0;
    static final int T_BLE_HEADSET = 26;
    static final int T_BLE_SPEAKER = 27;
    static final int T_BT_A2DP = 8;
    static final int T_BT_SCO = 7;
    static final int T_BUILTIN_MIC = 15;
    static final int USAGE_MEDIA = 1;
    static final int USAGE_VOICE_COMMUNICATION = 2;
    static final int USAGE_VOICE_COMMUNICATION_SIGNALLING = 3;
    static volatile AudioManager sAm;
    static final ThreadLocal<Boolean> IN_DEVICES = new ThreadLocal<>();
    static final List<String> OK = new ArrayList();
    static final List<String> FAIL = new ArrayList();

    static boolean isBtCallType(int i) {
        return i == 7 || i == T_BLE_HEADSET || i == T_BLE_SPEAKER;
    }

    private AudioHooks() {
    }

    public static String install(XC_LoadPackage.LoadPackageParam loadPackageParam) {
        String str;
        OK.clear();
        FAIL.clear();
        try {
            audioManagerHooks();
        } catch (Throwable th) {
            HLog.d("AudioManager 钩子整体失败: " + th);
        }
        try {
            audioRecordHooks();
        } catch (Throwable th2) {
            HLog.d("AudioRecord 钩子整体失败: " + th2);
        }
        try {
            audioTrackHooks();
        } catch (Throwable th3) {
            HLog.d("AudioTrack 钩子整体失败: " + th3);
        }
        HookState.hookTotal = OK.size();
        try {
            HLog.d("音频状态: " + BtState.describe() + " 输出设备: " + BtState.devices());
        } catch (Throwable th4) {
            HLog.d("设备快照失败: " + th4);
        }
        StringBuilder sb = new StringBuilder("钩子成功 ");
        List<String> list = OK;
        sb.append(list.size());
        sb.append(" 个: ");
        sb.append(list);
        List<String> list2 = FAIL;
        if (list2.isEmpty()) {
            str = "";
        } else {
            str = "；失败 " + list2.size() + " 个: " + list2;
        }
        sb.append(str);
        String sb2 = sb.toString();
        HookState.hookReport = sb2;
        return sb2;
    }

    static void hook(Class<?> cls, String str, XC_MethodHook xC_MethodHook) {
        try {
            java.util.Set<?> set = XposedBridge.hookAllMethods(cls, str, xC_MethodHook);
            if (set == null || set.isEmpty()) {
                FAIL.add(cls.getSimpleName() + "." + str + "(没有这个方法)");
                return;
            }
            OK.add(cls.getSimpleName() + "." + str + "x" + set.size());
        } catch (Throwable th) {
            FAIL.add(cls.getSimpleName() + "." + str + "(" + brief(th) + ")");
        }
    }

    static void hookCtors(Class<?> cls, XC_MethodHook xC_MethodHook) {
        try {
            java.util.Set<?> set = XposedBridge.hookAllConstructors(cls, xC_MethodHook);
            if (set == null || set.isEmpty()) {
                FAIL.add(cls.getSimpleName() + ".<init>(没有构造器)");
                return;
            }
            OK.add(cls.getSimpleName() + ".<init>x" + set.size());
        } catch (Throwable th) {
            FAIL.add(cls.getSimpleName() + ".<init>(" + brief(th) + ")");
        }
    }

    static String brief(Throwable th) {
        String th2 = th.toString();
        return th2.length() > 60 ? th2.substring(0, 60) : th2;
    }

    static Class<?> returnType(XC_MethodHook.MethodHookParam methodHookParam) {
        if (methodHookParam.method instanceof Method) {
            return ((Method) methodHookParam.method).getReturnType();
        }
        return null;
    }

    static void grabAm(XC_MethodHook.MethodHookParam methodHookParam) {
        if (sAm == null && (methodHookParam.thisObject instanceof AudioManager)) {
            sAm = (AudioManager) methodHookParam.thisObject;
        }
    }

    static synchronized AudioManager am() {
        synchronized (AudioHooks.class) {
            if (sAm != null) {
                return sAm;
            }
            try {
                Object currentApplication = XposedHelpersCompat.currentApplication();
                if (currentApplication != null) {
                    Object callMethod = XposedHelpersCompat.callMethod(currentApplication, "getSystemService", "audio");
                    if (callMethod instanceof AudioManager) {
                        sAm = (AudioManager) callMethod;
                    }
                }
            } catch (Throwable th) {
                HLog.d("拿 AudioManager 失败: " + brief(th));
            }
            return sAm;
        }
    }

    static boolean btGuard() {
        if (Cfg.onlyA2dp) {
            return BtState.a2dp();
        }
        return true;
    }

    /* JADX WARN: Code restructure failed: missing block: B:24:0x0044, code lost:
    
        if (r3 == null) goto L22;
     */
    /* JADX WARN: Code restructure failed: missing block: B:25:0x0046, code lost:
    
        com.dsh.aegiscore.AudioHooks.IN_DEVICES.remove();
     */
    /* JADX WARN: Code restructure failed: missing block: B:26:0x006e, code lost:
    
        return null;
     */
    /* JADX WARN: Code restructure failed: missing block: B:27:0x004c, code lost:
    
        com.dsh.aegiscore.AudioHooks.IN_DEVICES.set(r3);
     */
    /* JADX WARN: Code restructure failed: missing block: B:31:0x006b, code lost:
    
        if (r3 != null) goto L23;
     */
    static AudioDeviceInfo firstOf(int type, boolean forInput) {
        AudioManager am = am();
        if (am == null) {
            return null;
        }
        Boolean prev = IN_DEVICES.get();
        if (Boolean.TRUE.equals(prev)) {
            return null;
        }
        IN_DEVICES.set(Boolean.TRUE);
        try {
            AudioDeviceInfo[] devices = am.getDevices(forInput ? AudioManager.GET_DEVICES_INPUTS : AudioManager.GET_DEVICES_OUTPUTS);
            for (int i = 0; i < devices.length; i++) {
                AudioDeviceInfo d = devices[i];
                if (d.getType() == type) {
                    return d;
                }
            }
            return null;
        } catch (Throwable th) {
            HLog.d("找设备失败: " + brief(th));
            return null;
        } finally {
            if (prev == null) {
                IN_DEVICES.remove();
            } else {
                IN_DEVICES.set(prev);
            }
        }
    }

    public static String dev(AudioDeviceInfo audioDeviceInfo) {
        if (audioDeviceInfo == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder("id=");
        sb.append(audioDeviceInfo.getId());
        sb.append(" type=");
        sb.append(audioDeviceInfo.getType());
        sb.append(" name=");
        sb.append((Object) audioDeviceInfo.getProductName());
        sb.append(audioDeviceInfo.isSource() ? "[in]" : "");
        sb.append(audioDeviceInfo.isSink() ? "[out]" : "");
        return sb.toString();
    }

    static AudioAttributes toMedia() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    static void audioManagerHooks() {
        String[] strArr = {"startBluetoothSco", "startBluetoothScoOn", "stopBluetoothSco", "stopBluetoothScoOn", "setBluetoothScoOn"};
        for (int i = 0; i < strArr.length; i++) {
            String str = strArr[i];
            hook(AudioManager.class, str, scoBlocker(str));
        }
        hook(AudioManager.class, "isBluetoothScoOn", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.1
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                if (Cfg.blockSco && AudioHooks.btGuard()) {
                    HookState.blockedScoInfo++;
                    HLog.d("isBluetoothScoOn() -> false");
                    methodHookParam.setResult(Boolean.FALSE);
                }
            }
        });
        hook(AudioManager.class, "isBluetoothScoAvailableOffCall", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.2
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                if (Cfg.blockSco && AudioHooks.btGuard()) {
                    HookState.blockedScoInfo++;
                    methodHookParam.setResult(Boolean.FALSE);
                }
            }
        });
        hook(AudioManager.class, "setCommunicationDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.3
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                if (methodHookParam.args == null || methodHookParam.args.length == 0 || !(methodHookParam.args[0] instanceof AudioDeviceInfo)) {
                    return;
                }
                AudioDeviceInfo audioDeviceInfo = (AudioDeviceInfo) methodHookParam.args[0];
                HLog.d("setCommunicationDevice -> " + AudioHooks.dev(audioDeviceInfo));
                if (Cfg.blockCommDevice && AudioHooks.btGuard() && AudioHooks.isBtCallType(audioDeviceInfo.getType())) {
                    HookState.blockedCommDev++;
                    HLog.d("  ^ 拦下（保持 A2DP）");
                    methodHookParam.setResult(Boolean.TRUE);
                }
            }
        });
        hook(AudioManager.class, "clearCommunicationDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.4
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                HLog.d("clearCommunicationDevice()");
            }
        });
        hook(AudioManager.class, "getCommunicationDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.5
            @Override // com.dsh.aegiscore.SafeHook
            protected void after(XC_MethodHook.MethodHookParam methodHookParam) {
                Object result = methodHookParam.getResult();
                if (result instanceof AudioDeviceInfo) {
                    HLog.d("getCommunicationDevice -> " + AudioHooks.dev((AudioDeviceInfo) result));
                }
            }
        });
        hook(AudioManager.class, "setMode", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.6
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                Cfg.maybeReload();
                int intValue = (methodHookParam.args == null || methodHookParam.args.length <= 0 || !(methodHookParam.args[0] instanceof Integer)) ? -1 : ((Integer) methodHookParam.args[0]).intValue();
                StringBuilder sb = new StringBuilder("setMode(");
                sb.append(intValue);
                sb.append(") ");
                sb.append(BtState.describe());
                sb.append(intValue == 3 ? AudioHooks.caller() : "");
                HLog.d(sb.toString());
                if (Cfg.keepModeNormal && intValue == 3 && AudioHooks.btGuard()) {
                    methodHookParam.args[0] = 0;
                    HLog.d("  ^ 改写成 MODE_NORMAL");
                }
            }
        });
        hook(AudioManager.class, "setBluetoothA2dpOn", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.7
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                HLog.d("setBluetoothA2dpOn" + Arrays.toString(methodHookParam.args));
                if (Cfg.blockSco && methodHookParam.args != null && methodHookParam.args.length > 0 && Boolean.FALSE.equals(methodHookParam.args[0]) && BtState.a2dp()) {
                    methodHookParam.args[0] = Boolean.TRUE;
                    HookState.blockedScoInfo++;
                    HLog.d("  ^ 改成 true（别把 A2DP 关掉）");
                }
            }
        });
        hook(AudioManager.class, "setSpeakerphoneOn", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.8
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                HLog.d("setSpeakerphoneOn" + Arrays.toString(methodHookParam.args));
            }
        });
        hook(AudioManager.class, "getDevices", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.9
            @Override // com.dsh.aegiscore.SafeHook
            protected void after(XC_MethodHook.MethodHookParam methodHookParam) {
                Cfg.maybeReload();
                if (!Cfg.hideScoDevices || Boolean.TRUE.equals(AudioHooks.IN_DEVICES.get())) {
                    return;
                }
                AudioHooks.grabAm(methodHookParam);
                Object result = methodHookParam.getResult();
                if ((result instanceof AudioDeviceInfo[]) && AudioHooks.btGuard()) {
                    AudioDeviceInfo[] audioDeviceInfoArr = (AudioDeviceInfo[]) result;
                    ArrayList arrayList = new ArrayList(audioDeviceInfoArr.length);
                    for (AudioDeviceInfo audioDeviceInfo : audioDeviceInfoArr) {
                        // 只藏 SCO(7)：那是窄带通话通道。
                        // BLE_HEADSET(26)/BLE_SPEAKER(27) 是 LE Audio 设备，是正经的媒体出口，
                        // 藏掉会让 App 以为没有耳机，反而把声音丢回外放。
                        if (audioDeviceInfo.getType() != AudioHooks.T_BT_SCO) {
                            arrayList.add(audioDeviceInfo);
                        }
                    }
                    if (arrayList.size() != audioDeviceInfoArr.length) {
                        methodHookParam.setResult(arrayList.toArray(new AudioDeviceInfo[0]));
                        HookState.deviceListRewrites++;
                        HLog.d("设备表藏掉 " + (audioDeviceInfoArr.length - arrayList.size()) + " 个蓝牙通话设备");
                    }
                }
            }
        });
    }

    static SafeHook scoBlocker(final String str) {
        return new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.10
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioHooks.grabAm(methodHookParam);
                Cfg.maybeReload();
                Object[] objArr = methodHookParam.args;
                Object obj0 = (objArr == null || objArr.length <= 0) ? null : objArr[0];
                boolean isStart = str.toLowerCase(java.util.Locale.US).contains("start");
                if (str.equals("setBluetoothScoOn")) {
                    isStart = (obj0 instanceof Boolean) && ((Boolean) obj0).booleanValue();
                }
                if (!isStart) {
                    return;
                }
                if (Cfg.blockSco && AudioHooks.btGuard()) {
                    HookState.blockedSco++;
                    StringBuilder sb = new StringBuilder("拦 ");
                    sb.append(str);
                    sb.append(Arrays.toString(methodHookParam.args == null ? new Object[0] : methodHookParam.args));
                    HLog.d(sb.toString());
                    Class<?> returnType = AudioHooks.returnType(methodHookParam);
                    if (returnType == Boolean.TYPE) {
                        methodHookParam.setResult(Boolean.TRUE);
                    } else if (returnType == Integer.TYPE) {
                        methodHookParam.setResult(0);
                    } else {
                        methodHookParam.setResult((Object) null);
                    }
                }
            }
        };
    }

    static void audioRecordHooks() {
        hookCtors(AudioRecord.class, new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.11
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                Cfg.maybeReload();
                HLog.d("new AudioRecord" + Arrays.toString(methodHookParam.args) + AudioHooks.caller());
                if (!Cfg.forceMic || !AudioHooks.btGuard() || methodHookParam.args == null || methodHookParam.args.length == 0) {
                    return;
                }
                if (methodHookParam.args[0] instanceof AudioAttributes) {
                    AudioHooks.rewriteRecordAttributes(methodHookParam, 0);
                } else if (methodHookParam.args[0] instanceof Integer) {
                    AudioHooks.rewriteSource(methodHookParam, 0);
                }
            }
        });
        hook(AudioRecord.class, "startRecording", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.12
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                HLog.d("AudioRecord.startRecording" + AudioHooks.caller());
                try {
                    Object obj = methodHookParam.thisObject;
                    HLog.d("  ^ 实际音源=" + XposedHelpersCompat.callMethod(obj, "getAudioSource", new Object[0]) + " 设备=" + AudioHooks.dev((AudioDeviceInfo) XposedHelpersCompat.callMethod(obj, "getRoutedDevice", new Object[0])));
                } catch (Throwable unused) {
                }
            }
        });
        hook(AudioRecord.class, "setPreferredDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.13
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                if (Cfg.forceMic && AudioHooks.btGuard() && methodHookParam.args != null && methodHookParam.args.length != 0 && (methodHookParam.args[0] instanceof AudioDeviceInfo)) {
                    AudioDeviceInfo audioDeviceInfo = (AudioDeviceInfo) methodHookParam.args[0];
                    HLog.d("AudioRecord.setPreferredDevice " + AudioHooks.dev(audioDeviceInfo));
                    if (AudioHooks.isBtCallType(audioDeviceInfo.getType())) {
                        AudioDeviceInfo firstOf = AudioHooks.firstOf(AudioHooks.T_BUILTIN_MIC, true);
                        if (firstOf != null) {
                            methodHookParam.args[0] = firstOf;
                            HookState.micRewrites++;
                            HLog.d("  ^ 换成机身麦 " + AudioHooks.dev(firstOf));
                            return;
                        }
                        HLog.d("  ^ 没找到机身麦，放行");
                    }
                }
            }
        });
        hook(AudioRecord.class, "getPreferredDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.14
            @Override // com.dsh.aegiscore.SafeHook
            protected void after(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioDeviceInfo firstOf;
                Object result = methodHookParam.getResult();
                if (Cfg.forceMic && (result instanceof AudioDeviceInfo) && AudioHooks.isBtCallType(((AudioDeviceInfo) result).getType()) && (firstOf = AudioHooks.firstOf(AudioHooks.T_BUILTIN_MIC, true)) != null) {
                    methodHookParam.setResult(firstOf);
                }
            }
        });
        try {
            Class<?> cls = Class.forName("android.media.AudioRecord$Builder", false, AudioRecord.class.getClassLoader());
            hook(cls, "setAudioSource", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.15
                @Override // com.dsh.aegiscore.SafeHook
                protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                    Cfg.maybeReload();
                    if (Cfg.forceMic && AudioHooks.btGuard() && methodHookParam.args != null && methodHookParam.args.length != 0 && (methodHookParam.args[0] instanceof Integer)) {
                        HLog.d("Builder.setAudioSource(" + methodHookParam.args[0] + ")" + AudioHooks.caller());
                        AudioHooks.rewriteSource(methodHookParam, 0);
                    }
                }
            });
            hook(cls, "build", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.16
                @Override // com.dsh.aegiscore.SafeHook
                protected void after(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (methodHookParam.getResult() instanceof AudioRecord) {
                        HLog.d("AudioRecord.Builder.build 完成" + AudioHooks.caller());
                    }
                }
            });
        } catch (Throwable th) {
            FAIL.add("AudioRecord.Builder(" + brief(th) + ")");
        }
    }

    static void rewriteSource(XC_MethodHook.MethodHookParam methodHookParam, int i) {
        int intValue = ((Integer) methodHookParam.args[i]).intValue();
        int i2 = Cfg.srcTarget;
        if (intValue != i2 && intValue == 7) {
            methodHookParam.args[i] = Integer.valueOf(i2);
            HookState.micRewrites++;
            HLog.d("  ^ 音源 " + intValue + " -> " + i2 + "（不再触发通话路由）");
        }
    }

    static void rewriteRecordAttributes(XC_MethodHook.MethodHookParam methodHookParam, int i) {
        int i2 = -1;
        try {
            Object callMethod = XposedHelpersCompat.callMethod((AudioAttributes) methodHookParam.args[i], "getCapturePreset", new Object[0]);
            if (callMethod instanceof Integer) {
                i2 = ((Integer) callMethod).intValue();
            }
        } catch (Throwable unused) {
        }
        HLog.d("  ^ AudioAttributes 构造，capturePreset=" + i2);
        if (i2 != 7) {
            return;
        }
        try {
            AudioAttributes.Builder contentType = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH);
            XposedHelpersCompat.callMethod(contentType, "setInternalCapturePreset", Integer.valueOf(Cfg.srcTarget));
            methodHookParam.args[i] = contentType.build();
            HookState.micRewrites++;
            HLog.d("  ^ 属性改成 capturePreset=" + Cfg.srcTarget);
        } catch (Throwable th) {
            HLog.d("  ^ 重建属性失败: " + brief(th));
        }
    }

    static String caller() {
        if (!Cfg.verbose) {
            return "";
        }
        try {
            StackTraceElement[] stackTrace = new Throwable().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int i = 0;
            for (StackTraceElement stackTraceElement : stackTrace) {
                String className = stackTraceElement.getClassName();
                if (!className.startsWith("android.") && !className.startsWith("java.") && !className.startsWith("com.dsh.aegiscore") && !className.startsWith("de.robv") && !className.startsWith("com.android.internal") && !className.startsWith("androidx.") && !className.startsWith("reflect.")) {
                    sb.append(" ← ");
                    sb.append(className);
                    sb.append('.');
                    sb.append(stackTraceElement.getMethodName());
                    i++;
                    if (i >= 3) {
                        break;
                    }
                }
            }
            return sb.toString();
        } catch (Throwable unused) {
            return "";
        }
    }

    static void audioTrackHooks() {
        hookCtors(AudioTrack.class, new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.17
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                Cfg.maybeReload();
                HLog.d("new AudioTrack" + Arrays.toString(methodHookParam.args) + AudioHooks.caller());
                if (!Cfg.voiceToMedia || !AudioHooks.btGuard() || methodHookParam.args == null || methodHookParam.args.length == 0) {
                    return;
                }
                if (methodHookParam.args[0] instanceof AudioAttributes) {
                    int usage = ((AudioAttributes) methodHookParam.args[0]).getUsage();
                    if (usage == AudioHooks.USAGE_VOICE_COMMUNICATION) {
                        methodHookParam.args[0] = AudioHooks.toMedia();
                        HookState.trackRewrites++;
                        HLog.d("  ^ usage " + usage + " -> MEDIA（留 A2DP）");
                        return;
                    }
                    return;
                }
                if ((methodHookParam.args[0] instanceof Integer) && ((Integer) methodHookParam.args[0]).intValue() == 0) {
                    methodHookParam.args[0] = 3;
                    HookState.trackRewrites++;
                    HLog.d("  ^ streamType VOICE_CALL -> MUSIC");
                }
            }
        });
        try {
            hook(Class.forName("android.media.AudioTrack$Builder", false, AudioTrack.class.getClassLoader()), "setAudioAttributes", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.18
                @Override // com.dsh.aegiscore.SafeHook
                protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                    if (Cfg.voiceToMedia && AudioHooks.btGuard() && methodHookParam.args != null && methodHookParam.args.length != 0 && (methodHookParam.args[0] instanceof AudioAttributes)) {
                        int usage = ((AudioAttributes) methodHookParam.args[0]).getUsage();
                        if (usage == AudioHooks.USAGE_VOICE_COMMUNICATION) {
                            methodHookParam.args[0] = AudioHooks.toMedia();
                            HookState.trackRewrites++;
                            HLog.d("Builder.setAudioAttributes usage " + usage + " -> MEDIA");
                        }
                    }
                }
            });
        } catch (Throwable th) {
            FAIL.add("AudioTrack.Builder(" + brief(th) + ")");
        }
        try {
            hook(Class.forName("android.media.AudioAttributes$Builder", false, AudioTrack.class.getClassLoader()), "setUsage", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.19
                @Override // com.dsh.aegiscore.SafeHook
                protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                    Cfg.maybeReload();
                    if (Cfg.voiceToMedia && AudioHooks.btGuard() && methodHookParam.args != null && methodHookParam.args.length != 0 && (methodHookParam.args[0] instanceof Integer)) {
                        int intValue = ((Integer) methodHookParam.args[0]).intValue();
                        if (intValue == AudioHooks.USAGE_VOICE_COMMUNICATION) {
                            methodHookParam.args[0] = 1;
                            HookState.trackRewrites++;
                            HLog.d("AudioAttributes.setUsage " + intValue + " -> MEDIA" + AudioHooks.caller());
                        }
                    }
                }
            });
        } catch (Throwable th2) {
            FAIL.add("AudioAttributes.Builder(" + brief(th2) + ")");
        }
        hook(AudioTrack.class, "setPreferredDevice", new SafeHook() { // from class: com.dsh.aegiscore.AudioHooks.20
            @Override // com.dsh.aegiscore.SafeHook
            protected void before(XC_MethodHook.MethodHookParam methodHookParam) {
                AudioDeviceInfo firstOf;
                if (methodHookParam.args == null || methodHookParam.args.length == 0 || !(methodHookParam.args[0] instanceof AudioDeviceInfo)) {
                    return;
                }
                AudioDeviceInfo audioDeviceInfo = (AudioDeviceInfo) methodHookParam.args[0];
                HLog.d("AudioTrack.setPreferredDevice " + AudioHooks.dev(audioDeviceInfo));
                if (AudioHooks.btGuard() && AudioHooks.isBtCallType(audioDeviceInfo.getType()) && (firstOf = AudioHooks.firstOf(AudioHooks.T_BT_A2DP, false)) != null) {
                    methodHookParam.args[0] = firstOf;
                    HookState.trackRewrites++;
                    HLog.d("  ^ 换成 A2DP " + AudioHooks.dev(firstOf));
                }
            }
        });
    }
}
