package com.dsh.aegiscore;

import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public final class SystemHooks {
    static final int MODE_IN_COMMUNICATION = 3;
    static final int MODE_IN_CALL = 2;
    static final int MODE_NORMAL = 0;
    static volatile int cntDev;
    static volatile int cntPull;
    static volatile int cntSco;
    static volatile long sLastOursReq;
    static boolean sMarking;
    static volatile boolean sPulledOff;
    static volatile int sRestored;
    static volatile Object sService;
    static volatile boolean sWatchdog;
    static volatile long sLastTickAt;
    static volatile long sLastBeat;
    static volatile int cntStuck;
    static volatile boolean sWarnedField;
    static volatile long sLastGen = -1;
    static volatile int sMode3Ticks;
    static volatile long sCallUntil;
    // 真电话（MODE_IN_CALL）没有可靠字段可读时，用"谁在调 setMode"来认：
    // 电话栈以 android / com.android.phone / telecom 名义发起；VoIP 不走这条路。
    static final ThreadLocal<Boolean> CLEAR_GUARD = new ThreadLocal<>();
    static volatile long sRealCallUntil;
    static Boolean sLastOn;
    static volatile long sLastPullAt;
    static final java.util.HashMap<String, Integer> sPkgCnt = new java.util.HashMap<>();

    public static String install(XC_LoadPackage.LoadPackageParam loadPackageParam) {
        int i;
        int i2;
        StringBuilder sb = new StringBuilder();
        String[] strArr = {"com.android.server.audio.AudioService", "android.media.AudioService"};
        for (int i3 = 0; i3 < 2; i3++) {
            String str = strArr[i3];
            try {
                Class<?> cls = Class.forName(str, false, loadPackageParam.classLoader);
                try {
                    i = XposedBridge.hookAllMethods(cls, "setMode", new XC_MethodHook() {
                        protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                            try {
                                SystemHooks.onSetMode(methodHookParam);
                            } catch (Throwable th) {
                                SystemHooks.log("setMode 钩子异常: " + th);
                                SystemHooks.trip();
                            }
                        }
                    }).size();
                } catch (Throwable th) {
                    sb.append(str);
                    sb.append(".setMode 失败 ");
                    sb.append(th);
                    sb.append("; ");
                    i = 0;
                }
                try {
                    i2 = XposedBridge.hookAllMethods(cls, "setModeInt", new XC_MethodHook() {
                        protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                            try {
                                SystemHooks.onSetMode(methodHookParam);
                            } catch (Throwable th2) {
                                SystemHooks.log("setModeInt 钩子异常: " + th2);
                                SystemHooks.trip();
                            }
                        }
                    }).size();
                } catch (Throwable th2) {
                    sb.append(str);
                    sb.append(".setModeInt 失败 ");
                    sb.append(th2);
                    sb.append("; ");
                    i2 = 0;
                }
                int hookScoAndRoute = hookScoAndRoute(cls, sb);
                sb.append(str);
                sb.append(": setMode x");
                sb.append(i);
                sb.append(", setModeInt x");
                sb.append(i2);
                sb.append(", sco/route x");
                sb.append(hookScoAndRoute);
                sb.append("; ");
            } catch (Throwable unused) {
                sb.append(str);
                sb.append(": 不存在; ");
            }
        }
        // broker 只能挂一次：挂在循环里会挂两遍（拦一次算两次、日志双份）
        int brokerHooks = hookBroker(loadPackageParam.classLoader, sb);
        sb.append("AudioDeviceBroker: sco x");
        sb.append(brokerHooks);
        sb.append("; ");
        try {
            int attrHooks = hookAttributes(loadPackageParam.classLoader, sb);
            sb.append("流属性改写 x");
            sb.append(attrHooks);
            sb.append("; ");
        } catch (Throwable thAttr) {
            sb.append("流属性改写挂不上: ");
            sb.append(thAttr);
            sb.append("; ");
        }
        try {
            int volHooks = hookVolume(loadPackageParam.classLoader, sb);
            sb.append("音量联动 x");
            sb.append(volHooks);
            sb.append("; ");
        } catch (Throwable unusedVol) {
        }
        try {
            hookFocus(loadPackageParam.classLoader, sb);
        } catch (Throwable unusedFocus) {
        }
        try {
            refreshUidMap();
        } catch (Throwable unusedMap) {
        }
        try {
            // 以前只有「匹配到目标 App」才起看门狗，微信这种走 native 的永远匹配不到，
            // 看门狗就永远不启动，于是"系统层显示活着、实际一动不动"。改成注入即启动。
            startWatchdog();
        } catch (Throwable th) {
            sb.append("看门狗起不来 ");
            sb.append(th);
            sb.append("; ");
        }
        try {
            Class<?> audioServiceCls = Class.forName("com.android.server.audio.AudioService", false, loadPackageParam.classLoader);
            StringBuilder sb2 = new StringBuilder("setMode 家族: ");
            java.lang.reflect.Method[] methodArr = audioServiceCls.getDeclaredMethods();
            for (int m = 0; m < methodArr.length; m++) {
                if (!methodArr[m].getName().contains("setMode")) {
                    continue;
                }
                sb2.append(methodArr[m].getName());
                sb2.append("(");
                Class<?>[] parameterTypes = methodArr[m].getParameterTypes();
                for (int k = 0; k < parameterTypes.length; k++) {
                    if (k > 0) {
                        sb2.append(",");
                    }
                    sb2.append(parameterTypes[k].getSimpleName());
                }
                sb2.append(") ");
            }
            log(sb2.toString());
        } catch (Throwable unused6) {
        }
        mark("系统钩子: " + ((Object) sb));
        return sb.toString();
    }

    static int hookScoAndRoute(Class<?> cls, StringBuilder sb) {
        try {
            int i = 0;
            for (final Method method : cls.getDeclaredMethods()) {
                String name = method.getName();
                // 不锁死方法名：有的 ROM 叫 startBluetoothSco、有的 connectSco，
                // 通信设备那组也有 *Internal 变体，一律按"名字里有什么"宽匹配
                String lower = name.toLowerCase(Locale.US);
                // 只拦「要去连 SCO」的动作。is*/has*/get*/post* 是查询和状态广播，
                // 拦了就变成"系统以为 SCO 没连上/连上了"，音频会来回跳（真实踩过的坑）。
                boolean query = lower.startsWith("is") || lower.startsWith("has")
                        || lower.startsWith("get") || lower.startsWith("post");
                boolean contains = !query && (lower.contains("bluetoothsco")
                        || lower.equals("startsco") || lower.equals("setscoon")
                        || lower.equals("connectsco"));
                boolean z = lower.contains("communicationdevice")
                        || lower.contains("communicationroute")
                        || lower.contains("addpreferreddeviceforstrategy")
                        || lower.contains("setpreferreddeviceforstrategy")
                        // 输入侧钉设备：微信要抢 SCO 麦克风时会走这里，拦下来它就只能用机身麦
                        || lower.contains("preferreddeviceforcapture");
                // 只侦察、不改行为的：蓝牙/耳机/A2DP 相关的方法全记一笔，
                // 微信走 native 时到底谁把耳机切到 SCO，靠这个抓
                boolean watch = !lower.startsWith("log") && (lower.contains("bluetooth") || lower.contains("headset")
                        || lower.contains("sco") || lower.contains("a2dp"));
                // ColorOS 自带 replaceBtScoStreamWithVoiceCall：微信这类不走 AudioManager 的 App
                // 直接叫它把播放流换成通话流，等于绕过了我们所有的 SCO 判断。这里单拎出来处理。
                if (lower.contains("replacebtscostream")) {
                    try {
                        final boolean voidReturn = method.getReturnType() == Void.TYPE;
                        final String oemName = name;
                        XposedBridge.hookMethod(method, new XC_MethodHook() {
                            protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                                try {
                                    Object obj = methodHookParam.thisObject;
                                    if (SystemHooks.isTripped()) {
                                        return;
                                    }
                                    // 它干的事和「拦通信设备」是同一件：把播放流换成通话流。
                                    // 开关按 block_comm_device 走，别再用 voice_to_media 判（那会让
                                    // 关了通信设备开关的人照样被拦，属于互相打架）。
                                    if (!Cfg.blockCommDevice && !Cfg.blockSco) {
                                        return;
                                    }
                                    // 「1.1.3 兼容」原本让这个方法过去，但 2.0.6 实测：放它过去 → 微信立刻
                                    // 把播放流换成通话流，A2DP 被挂起、音质塌成窄带。它和「拦通信设备」
                                    // 本质是同一件事，所以改跟 block_comm_device 走：开关开着就拦，关了才放行。
                                    if (Cfg.legacy && !Cfg.blockCommDevice) {
                                        return;
                                    }
                                    int uid = Binder.getCallingUid();
                                    String pkg = pkgFast(uid);
                                    boolean sysUid = uid == 1000 || uid == 0;
                                    if (sysUid && sModeCache == 2) {
                                        return; // 真电话：一切照旧
                                    }
                                    long nowR = SystemClock.uptimeMillis();
                                    boolean ours = matches(pkg);
                                    // 系统内部替某个 App 调用时，第一个 int 实参往往就是那个 App 的 uid。
                                    // 认出来就按监听列表判，别再一刀切成"未监听"放过去。
                                    if (!ours && sysUid) {
                                        int u = uidArg(methodHookParam.args);
                                        if (u > 0) {
                                            String p2 = pkgFast(u);
                                            if (p2 != null && matches(p2)) {
                                                pkg = p2;
                                                ours = true;
                                            }
                                        }
                                    }
                                    boolean follow = !Cfg.legacy && !ours && Cfg.scoAll && sysUid
                                            && (sCallUntil > nowR || sRecCache);
                                    if (!ours && !follow) {
                                        if (Cfg.verbose) {
                                            log("放行 " + nameOf(false, pkg, uid) + " 的 " + oemName
                                                    + "（未监听 窗口=" + (sCallUntil > nowR ? "开" : "关")
                                                    + " 录音归属=" + (sRecCache ? "是" : "否") + "）");
                                        }
                                        return;
                                    }
                                    cntSco++;
                                    log("拦住 " + oemName + "：" + nameOf(true, pkg, uid)
                                            + (ours ? "" : "（跟拦·系统内部）") + " 想把播放流换成通话流");
                                    // ★ 绝不在钩子里抓 dumpsys：这是本地 binder 的 dump()，
                                    // 会回头进 AudioPolicyService 抢同一批锁 —— 实测直接把 system_server 卡死。
                                    if (voidReturn) {
                                        methodHookParam.setResult(null);
                                    }
                                    sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
                                    sLastOursReq = SystemClock.uptimeMillis();
                                    if (obj != null) {
                                        sService = obj;
                                    }
                                } catch (Throwable th) {
                                    log(oemName + " 钩子异常: " + th);
                                    trip();
                                }
                            }
                        });
                    } catch (Throwable unused5) {
                        sb.append(name);
                        sb.append(" 挂不上; ");
                    }
                }
                // 只对「不拦但要侦察」的方法挂侦察钩子：要拦的方法已有拦截钩子，挂两遍等于派发两次。
                // 侦察钩子本身只在 verbose 打开时才写日志，关着时只剩一次空调用，成本可忽略。
                if (!contains && !z && watch && !lower.contains("replacebtscostream")) {
                    try {
                        final String watchName = name;
                        XposedBridge.hookMethod(method, new XC_MethodHook() {
                            protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                                try {
                                    if (Cfg.verbose) {
                                        log("侦察 " + watchName + " <- " + nameOf(false, pkgFast(Binder.getCallingUid()), Binder.getCallingUid()));
                                    }
                                } catch (Throwable unused3) {
                                }
                            }
                        });
                    } catch (Throwable unused4) {
                    }
                }
                if (contains || z) {
                    try {
                        XposedBridge.hookMethod(method, new XC_MethodHook() {
                            protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                                try {
                                    SystemHooks.onScoOrRoute(methodHookParam, method.getName());
                                } catch (Throwable th) {
                                    SystemHooks.log(method.getName() + " 钩子异常: " + th);
                                    SystemHooks.trip();
                                }
                            }
                        });
                        i++;
                    } catch (Throwable th) {
                        sb.append(name);
                        sb.append(" 挂不上 ");
                        sb.append(th);
                        sb.append("; ");
                    }
                }
            }
            try {
                writeStats();
            } catch (Throwable unused) {
            }
            return i;
        } catch (Throwable th2) {
            sb.append("枚举方法失败 ");
            sb.append(th2);
            sb.append("; ");
            return 0;
        }
    }

    /** 钩子里出了异常就记一笔；短时间太多说明这套钩子在这台 ROM 上不成立，整体熔断 */
    static boolean isTripped() {
        return sTripped;
    }

    static void trip() {
        long now = SystemClock.uptimeMillis();
        if (now - sTripAt > 60000) {
            sTripAt = now;
            sTripCnt = 0;
        }
        sTripCnt++;
        if (sTripCnt > 120 && !sTripped) {
            sTripped = true;
            sTripStopAt = now;
            log("异常过多（" + sTripCnt + " 次/分钟），模块整体熔断，60 秒后自动尝试恢复");
            // 熔断也要把焦点还回去，否则游戏/音乐会被一直压着
            try {
                if (sFocusHeld) {
                    focusSync(false, sService);
                }
            } catch (Throwable unused) {
            }
        }
    }

    static void onScoOrRoute(XC_MethodHook.MethodHookParam methodHookParam, String str) {
        // 注意：这里在 AudioService 的锁里跑，绝不读配置、绝不跨进程调用（配置由看门狗 reload）
        if (sTripped) {
            return;
        }
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            return;
        }
        if (sService == null && methodHookParam.thisObject != null
                && methodHookParam.thisObject.getClass().getName().endsWith("AudioService")) {
            sService = methodHookParam.thisObject;
        }
        int uid = Binder.getCallingUid();
        String pkg = pkgFast(uid);
        boolean ours = matches(pkg);
        // 跟拦的对象只有「系统内部」（uid 1000/0，查不到具体是谁）——微信这类走 native 的 App，
        // SCO 是系统替它发起的。反过来：调用者明确是某个 App、又没在监听列表里（比如关掉的抖音），
        // 就老老实实放行，不能强行接管。
        boolean sysUid = uid == 1000 || uid == 0;
        // 兜底还要看「现在在录音的是谁」：录音归属能认出来，就按监听的应用判断，
        // 认不出来（老 ROM）才退回「刚才有人要通话」的窗口
        // 「现在录音的是谁」比"刚才有人要通话"的窗口可靠得多，所以录音归属在兼容模式下也认；
        // 只有纯窗口（sCallUntil）才受 legacy 影响 —— 那是 1.6.x 的激进做法，会误伤别的 App。
        boolean follow = Cfg.scoAll && sysUid
                && (sRecCache || (!Cfg.legacy && sCallUntil > SystemClock.uptimeMillis()));
        // ★ ColorOS 真正干这件事的方法叫 setCommunicationRouteForClient(int uid, AudioDeviceAttributes, …)，
        //   设备对象在 args[1]，不是 args[0]。以前只看 args[0] → 认不出是"钉蓝牙通话设备"，
        //   于是「拦通信设备」从上线起一次都没生效（日志里 拦设备=0，而策略却在
        //   setCommunicationRouteForClient → Active communication device: bt_sco_hs）。
        Object arg = deviceArg(methodHookParam.args);
        String nm = str.toLowerCase(Locale.US);
        // 1.1.3 为什么能压住微信？它不做"是不是 start"的判断：只要 args[0] 不是 Boolean、
        // 又不是设备对象，就一律当 SCO 请求拦掉 —— setCommunicationDevice(cb, device)
        // 的 args[0] 是 IBinder，正好被它兜住。
        // 我后来为了不误拦 stopBluetoothSco/disconnect 加了 start/connect 判定，
        // 结果把 setCommunicationDevice 一起放过了（这就是 1.1.3 正常、现在不正常的分水岭）。
        // 这里按"这件事是不是在钉通话设备"来判断名字，不再靠参数位置：
        boolean deviceMethod = arg != null
                || nm.contains("communicationdevice")
                || nm.contains("communicationroute")
                || nm.contains("preferreddevicefor");
        boolean isDevice = deviceMethod;
        // 系统内部替某个 App 调用时（uid1000），方法第一个 int 参数往往就是那个 App 的 uid，
        // 拿它认领到具体包名，「监听的应用」开关才有效。
        // 只在"确实是带客户端身份的调用"上用 uid 认领；broker 里有些方法第一个 int 是
        // sessionId / 流序号，恰好等于某个 App 的 uid 时会误判，所以按名字收口。
        boolean clientish = nm.contains("client") || nm.contains("route");
        if ((uid == 1000 || uid == 0) && clientish) {
            int u = uidArg(methodHookParam.args);
            if (u > 0) {
                String p2 = pkgFast(u);
                if (p2 != null && matches(p2)) {
                    pkg = p2;
                    ours = true;
                }
            }
        }
        // 真电话（mode=2）一律放行，否则接电话没声音
        if (sModeCache == 2 || sRealCallUntil > SystemClock.uptimeMillis()) {
            if (ours) {
                log(str + " 真电话中，放行 " + pkg);
            }
            return;
        }
        if (isDevice) {
            if (!Cfg.blockCommDevice) {
                return;
            }
            // 「清空通信设备」一律放行：那是 App 在收尾（挂断、切回媒体），拦了会让它
            // 卡在"通话设备还在"的状态里，下一通更糟。1.1.3 当年连这个都拦，是它的小毛病。
            if (nm.contains("clear")) {
                return;
            }
            // 只拦经典蓝牙的 SCO(7)。LE Audio 的 BLE_HEADSET(26)/BLE_SPEAKER(27) 本来就是
            // 双向高清，拦了反而把好路堵死。
            // 参数里找不到设备对象（例如 clearCommunicationDevice 之类）也按"钉通话设备"处理；
            // 找不到类型时当作 7（SCO），不要因为读不到就整段放行。
            int type = arg == null ? 7 : typeOf(arg);
            if (type < 0) {
                type = 7;
            }
            // 连着蓝牙耳机时，「把通信设备钉成听筒/外放」同样要拦：微信就是先钉了听筒，
            // 通话声从手机自己出来（听着像外放），A2DP 只在旁边放着媒体流。
            // 外放单独一个开关：有人就是想通话里切免提（微信会请求 type=2），尊重它
            if (!AudioPolicy.shouldBlockCommunicationDevice(type, sA2dpCache, Cfg.allowSpeaker)) {
                return;
            }
            if (!ours && !follow) {
                if (Cfg.verbose) {
                    log("放行 " + nameOf(ours, pkg, uid) + " 的蓝牙通话设备请求（未监听）");
                }
                return;
            }
            if (!scoResult(methodHookParam, str)) {
                return;
            }
            cntDev++;
            bumpPkg(ours ? pkg : ("uid" + uid));
            bumpStats();
            log(str + " 拦住 " + nameOf(ours, pkg, uid) + (type == 7 ? " 的蓝牙通话设备请求 type=7" : " 的听筒/外放通信设备请求 type=" + type + "（留在 A2DP）"));
            // 我们回了个 true（在 App 眼里"钉成功了"），可系统内部的通信设备可能还停在
            // 上一次的外放/听筒上，于是通话声从手机自己出来。把残留清掉，让它走默认策略。
            if (Cfg.clearStale && (type == 1 || type == 2) && CLEAR_GUARD.get() == null) {
                CLEAR_GUARD.set(Boolean.TRUE);
                try {
                    XposedHelpersCompat.callMethod(methodHookParam.thisObject, "clearCommunicationDevice", new Object[0]);
                    log("顺手清掉残留的通信设备（防外放）");
                } catch (Throwable th) {
                    // 清不掉就算了，别让主流程崩
                } finally {
                    CLEAR_GUARD.remove();
                }
                pinPhoneStrategy(methodHookParam.thisObject);
            }
            if (ours) {
                sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
            }
            return;
        }
        // deviceArg() only returns a device, never a Boolean. Inspect real arguments
        // so setBluetoothScoOn(false) is a release request, not an enable request.
        if (!AudioPolicy.scoEnableRequest(str, methodHookParam.args) || !Cfg.blockSco) {
            return;
        }
        // 微信这类走 native 的 App，SCO 是系统内部以 uid 1000 发起的，光认包名根本拦不住，
        // 所以默认连 uid 1000 一起拦（config: sco_all=1）。
        if (!ours && !follow) {
            if (Cfg.verbose) {
                log("放行 " + nameOf(ours, pkg, uid) + " 的 SCO 请求（未监听）");
            }
            return;
        }
        if (!scoResult(methodHookParam, str)) {
            return;
        }
        cntSco++;
        bumpPkg(ours ? pkg : ("uid" + uid));
        bumpStats();
        log(str + " 拦住 " + nameOf(ours, pkg, uid) + " 的 SCO 请求");
        // ★ 同上：钩子里只记一行日志，抓现场交给 App 侧手动按钮
        sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
    }

    /** AudioDeviceBroker 里名字含 sco 的方法：系统内部重试 SCO 走的是这里，callingUid=1000。 */
    /**
     * App 层钩子管不到 native 的微信，但它最终还是要告诉 AudioService「我这个流是什么用途」。
     * 在系统层把 usage=VOICE_COMMUNICATION 的流改写成 MEDIA、把 capturePreset=VOICE_COMMUNICATION
     * 改写成 MIC —— 等价于「游戏内开麦」：播放留在 A2DP，收音走机身麦。
     */

    static final ThreadLocal<Boolean> VOL_GUARD = new ThreadLocal<>();
    /** 通话开始前的媒体音量，挂断时还原：通话里调的是"通话音量"，别把刷视频的音量改掉。 */
    static volatile int sMediaSaved = -1;
    static volatile int sLastMusic = -1;
    static volatile int sLastCall = -1;
    static volatile long sLastMirrorAt;
    /** 用户在通话里自己拧过音量：挂断别把人家调好的值还原回去。 */
    static volatile boolean sFineUsed;

    /**
     * 通话时音量键要"真的调到通话声"。
     * 我们的通话流被改写成媒体用途之后，音量键动的是媒体条(STREAM_MUSIC)，
     * 但微信那侧的音量条还是通话音量(STREAM_VOICE_CALL)，两边各调各的 →
     * 用户按音量键看着没反应。这里在通话窗口里把两条音量镜像成同一个值。
     */
    /** 通话音量按 16 档走：媒体上限 160 时一档正好 10 格。 */
    static final int VOL_STEPS = 16;

    static boolean inCallWindow() {
        return sCallUntil > SystemClock.uptimeMillis() || sRecCache;
    }

    /**
     * 通话里的音量键：不再只走通话流那 9 格，直接把媒体流 ±1 格（160 格全给用户），
     * 通话条按比例跟随，系统音量面板也看得见在动。返回 true 表示已接管。
     */
    static boolean fineVolume(Object svc, int dir) {
        if (!Cfg.volMirror || svc == null || dir == 0) {
            return false;
        }
        if (!inCallWindow() || VOL_GUARD.get() != null) {
            return false;
        }
        try {
            int musicMax = (Integer) XposedHelpersCompat.callMethod(svc, "getStreamMaxVolume", Integer.valueOf(3));
            int music = (Integer) XposedHelpersCompat.callMethod(svc, "getStreamVolume", Integer.valueOf(3));
            int callMax = (Integer) XposedHelpersCompat.callMethod(svc, "getStreamMaxVolume", Integer.valueOf(0));
            if (musicMax <= 0) {
                musicMax = 160;
            }
            if (callMax <= 0) {
                callMax = 9;
            }
            int nv = music + dir;
            if (nv < 0) {
                nv = 0;
            }
            if (nv > musicMax) {
                nv = musicMax;
            }
            if (nv == music) {
                return true;
            }
            int vc = Math.round(nv * (float) callMax / (float) musicMax);
            VOL_GUARD.set(Boolean.TRUE);
            try {
                // 通话条一律不碰：用户要调的就是通话音量，那 9 格交给系统自己走。
                // 以前这里按比例写回过，结果就是"拉满又被拽回第 3 格"。
                setStreamVolumeQuiet(svc, 3, nv);
            } finally {
                VOL_GUARD.remove();
            }
            sLastMusic = nv;
            sLastCall = vc;
            sLastMirrorAt = SystemClock.uptimeMillis();
            sFineUsed = true;
            if (sMediaSaved < 0) {
                sMediaSaved = music;
            }
            log("通话音量细调：媒体 " + music + "→" + nv + "/" + musicMax + "，通话条 " + vc + "/" + callMax);
            return true;
        } catch (Throwable th) {
            if (Cfg.verbose) {
                log("通话音量细调失败：" + th);
            }
            return false;
        }
    }

    /**
     * 音量钩子的"观测"分支：只记基线、什么都不改。
     * <p>
     * 以前这里会把媒体音量按 16 档量化（一档 10 格），本意是让通话条的 9 格和媒体条的
     * 160 格对上；可 6.0 起播放已经走媒体流、通话条也不写了，量化就只剩下"一下跳 10 格"
     * 的副作用 —— 刷视频时按音量键、或者窗口被微信收语音撑开时尤其明显。
     * 现在统一交给系统自己的 ±1，模块不再改写任何音量。
     */
    static void mirrorVolume(Object svc, boolean userAction, int dir) {
        if (svc == null) {
            return;
        }
        try {
            int music = (Integer) XposedHelpersCompat.callMethod(svc, "getStreamVolume", Integer.valueOf(3));
            int call = (Integer) XposedHelpersCompat.callMethod(svc, "getStreamVolume", Integer.valueOf(0));
            sLastMusic = music;
            sLastCall = call;
            sLastMirrorAt = SystemClock.uptimeMillis();
            if (Cfg.verbose) {
                log("音量采样：媒体 " + music + " 通话 " + call + "（不改写，交给系统）");
            }
        } catch (Throwable unused) {
        }
    }

    /** 调 setStreamVolume，签名各 ROM 不一样，按参数类型自动填。 */
    /** 调 setStreamVolume，签名各 ROM 不一样，按参数类型自动填。返回是否成功写进去。 */
    static boolean setStreamVolumeQuiet(Object svc, int stream, int index) {
        try {
            XposedHelpersCompat.callMethod(svc, "setStreamVolume", Integer.valueOf(stream), Integer.valueOf(index), Integer.valueOf(0), "android");
            return true;
        } catch (Throwable unused) {
        }
        try {
            XposedHelpersCompat.callMethod(svc, "setStreamVolume", Integer.valueOf(stream), Integer.valueOf(index), "android");
            return true;
        } catch (Throwable unused2) {
        }
        try {
            XposedHelpersCompat.callMethod(svc, "setStreamVolume", Integer.valueOf(stream), Integer.valueOf(index), Integer.valueOf(0));
            return true;
        } catch (Throwable th) {
            if (Cfg.verbose) {
                log("音量写入失败（三条签名都不认）：" + th);
            }
            return false;
        }
    }

    static int hookVolume(ClassLoader cl, StringBuilder sb) {
        int n = 0;
        try {
            Class cls = Class.forName("com.android.server.audio.AudioService", false, cl);
            java.lang.reflect.Method[] ms = cls.getDeclaredMethods();
            for (int i = 0; i < ms.length; i++) {
                String nm = ms[i].getName();
                if (!nm.equals("adjustStreamVolume") && !nm.equals("setStreamVolume")
                        && !nm.equals("adjustStreamVolumeForUid") && !nm.equals("setStreamVolumeForUid")) {
                    continue;
                }
                try {
                    final String name = nm;
                    XposedBridge.hookMethod(ms[i], new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                if (!Cfg.volMirror) {
                                    return;
                                }
                                Object[] a = p.args;
                                if (a == null || a.length == 0) {
                                    return;
                                }
                                int st = a[0] instanceof Integer ? ((Integer) a[0]).intValue() : -1;
                                if (st != 0 && st != 3) {
                                    return;
                                }
                                if (st == 0 && inCallWindow()) {
                                    int d0 = 0;
                                    if (nm.contains("adjust") && a.length > 1 && (a[1] instanceof Integer)) {
                                        int raw = ((Integer) a[1]).intValue();
                                        d0 = raw > 0 ? 1 : (raw < 0 ? -1 : 0);
                                    }
                                    fineVolume(p.thisObject, d0);   // 通话里：按 1 格细调媒体流
                                    return;
                                }
                                // adjustStreamVolume(stream, direction, ...)：direction 就是按键方向，
                                // 通话条顶到上限后音量值不再变，但方向还在，靠它才能继续走档
                                int dv = 0;
                                if (nm.contains("adjust") && a.length > 1 && (a[1] instanceof Integer)) {
                                    dv = ((Integer) a[1]).intValue();
                                    dv = dv > 0 ? 1 : (dv < 0 ? -1 : 0);
                                }
                                mirrorVolume(p.thisObject, nm.contains("adjust"), dv);
                            } catch (Throwable unused) {
                            }
                        }
                    });
                    n++;
                } catch (Throwable unused) {
                }
            }
        } catch (Throwable th) {
            sb.append("音量钩子挂不上: ");
            sb.append(th);
            sb.append("; ");
        }
        return n;
    }

    static int hookAttributes(ClassLoader cl, StringBuilder sb) {
        int n = 0;
        try {
            Class<?> cls = Class.forName("com.android.server.audio.AudioService", false, cl);
            for (Method m : cls.getDeclaredMethods()) {
                String nm = m.getName();
                if (!nm.contains("getOutputForAttr") && !nm.contains("getInputForAttr")) {
                    continue;
                }
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    protected void beforeHookedMethod(XC_MethodHook.MethodHookParam param) {
                        try {
                            if (sTripped || Cfg.legacy || (!Cfg.voiceToMedia && !Cfg.forceMic)) {
                                return;
                            }
                            String pkg = null;
                            Object attr = null;
                            for (Object arg : param.args) {
                                if (arg instanceof android.media.AudioAttributes) {
                                    attr = arg;
                                } else if (arg instanceof String && matches(Cfg.base((String) arg))) {
                                    // 只认「真的是监听列表里的包名」的字符串，
                                    // 免得把 clientId 之类的参数误当成调用者
                                    pkg = (String) arg;
                                }
                            }
                            if (attr == null) {
                                return;
                            }
                            if (pkg == null) {
                                return; // 认不出调用者就放过，热路径绝不去问 PackageManager
                            }
                            android.media.AudioAttributes original = (android.media.AudioAttributes) attr;
                            android.media.AudioAttributes.Builder builder =
                                    new android.media.AudioAttributes.Builder(original);
                            boolean output = param.method.getName().contains("getOutputForAttr");
                            boolean rewriteTrack = output && Cfg.voiceToMedia && original.getUsage() == 2;
                            boolean rewriteMic = false;
                            if (!output && Cfg.forceMic) {
                                Object preset = XposedHelpersCompat.callMethod(original, "getCapturePreset");
                                rewriteMic = preset instanceof Integer && ((Integer) preset).intValue() == 7;
                            }
                            if (rewriteTrack) {
                                builder.setUsage(1);
                            }
                            if (rewriteMic) {
                                XposedHelpersCompat.callMethod(builder, "setInternalCapturePreset", Cfg.srcTarget);
                            }
                            if (rewriteTrack || rewriteMic) {
                                android.media.AudioAttributes replacement = builder.build();
                                for (int index = 0; index < param.args.length; index++) {
                                    if (param.args[index] == original) {
                                        param.args[index] = replacement;
                                    }
                                }
                                if (rewriteTrack) HookState.trackRewrites++;
                                if (rewriteMic) HookState.micRewrites++;
                                log("流属性：改写 " + pkg + (rewriteTrack ? " 输出为 MEDIA" : " 录音为机身麦"));
                            }
                        } catch (Throwable attributeError) {
                            // An OEM attribute API mismatch must not disable all SCO hooks.
                            log("流属性改写失败，保留原参数: " + attributeError);
                        }
                    }
                });
                n++;
            }
        } catch (Throwable th) {
            sb.append("AudioService 打不开: ");
            sb.append(th);
        }
        return n;
    }

    static int hookBroker(ClassLoader classLoader, StringBuilder sb) {
        int i = 0;
        String[] strArr = {"com.android.server.audio.AudioDeviceBroker", "com.android.server.audio.AudioDeviceBroker$BrokerHandler"};
        for (String str : strArr) {
            try {
                Class<?> cls = Class.forName(str, false, classLoader);
                // 内部类可能改叫 BrokerHandler/BrokerHandlerEx…，一起挂
                Class<?>[] clsArr = new Class[]{cls};
                try {
                    Class<?>[] declaredClasses = cls.getDeclaredClasses();
                    if (declaredClasses != null && declaredClasses.length > 0) {
                        Class<?>[] clsArr2 = new Class[(declaredClasses.length + 1)];
                        clsArr2[0] = cls;
                        System.arraycopy(declaredClasses, 0, clsArr2, 1, declaredClasses.length);
                        clsArr = clsArr2;
                    }
                } catch (Throwable unused2) {
                }
                for (int i2 = 0; i2 < clsArr.length; i2++) {
                    for (final Method method : clsArr[i2].getDeclaredMethods()) {
                    String lower = method.getName().toLowerCase(Locale.US);
                    if (!lower.contains("sco")) {
                        continue;
                    }
                    try {
                        XposedBridge.hookMethod(method, new XC_MethodHook() {
                            protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                                try {
                                    SystemHooks.onScoOrRoute(methodHookParam, method.getName());
                                } catch (Throwable th) {
                                    SystemHooks.log(method.getName() + " 钩子异常: " + th);
                                    SystemHooks.trip();
                                }
                            }
                        });
                        i++;
                    } catch (Throwable th) {
                            sb.append(method.getName());
                        sb.append(" 挂不上 ");
                        sb.append(th);
                        sb.append("; ");
                    }
                }
                }
            } catch (Throwable unused) {
                sb.append(str);
                sb.append(" 不存在; ");
            }
        }
        return i;
    }

    /**
     * ColorOS 上 AudioService#setMode(int,String) 根本不存在（日志：NoSuchMethodError），
     * 以前每次"拉回普通"其实都失败了、还记成成功。这里按签名挨个试，记住能用的那个。
     */
    static volatile java.lang.reflect.Method sSetModeMethod;

    /* 拉回普通：各家 ROM 的 setMode 签名不一样，候选一个个试，用成功的那个记下来。
       本机实测 AudioService#setMode(Integer,String) 不存在（NoSuchMethodError），所以不能赌。 */
    /* ================= 通话焦点（让游戏/音乐自己压低） ================= */

    /**
     * 为什么需要这个：我们把通话播放改成了"媒体用途"才留得住 A2DP，
     * 代价是它跟游戏/音乐挤在同一条音量上——调大吵、调小听不清。
     * 这里替通话 App 向 AudioService 要一次 VOICE_COMMUNICATION 的
     * AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK，别的播放器收到 LOSS_TRANSIENT_CAN_DUCK
     * 会自己把声音压下去，通话就浮出来了。
     * 只发焦点请求、不动路由、不动音量，出问题最多"没人理它"。
     */
    static void focusSync(boolean want, Object service) {
        if (!Cfg.focusHelp) {
            return;   // 默认关：这台机器的 requestAudioFocus 要真 IAudioFocusDispatcher，我们造不出来
        }
        if (service == null || want == sFocusHeld) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - sLastFocusAt < 3000) {
            return;   // 别每 1.5 秒都去敲一次 AudioService
        }
        sLastFocusAt = now;
        String pkg = sFocusPkg == null ? "com.tencent.mm" : sFocusPkg;
        try {
            if (want) {
                int r = focusRequest(service, pkg);
                if (r == -99) {
                    sFocusHeld = true;   // 记成"已试过"，别再每 3 秒重试
                    if (!sFocusWarned) {
                        sFocusWarned = true;
                        log("焦点: 这个 ROM 的 requestAudioFocus 要真正的 dispatcher，填不出来，跳过（不影响通话）");
                    }
                    return;
                }
                sFocusHeld = true;
                log("焦点: 替 " + pkg + " 要了通话焦点 gain=" + Cfg.focusGain + " → " + r + (Cfg.focusGain == 3 ? "（别的 App 会被暂停）" : "（游戏/音乐会自己压低）"));
            } else {
                int r = focusAbandon(service, pkg);
                sFocusHeld = false;
                log("焦点: 松开 → " + r);
            }
        } catch (Throwable th) {
            sFocusHeld = false;
            log("焦点: 失败 " + th);
        }
    }

    static int focusRequest(Object service, String pkg) throws Throwable {
        android.media.AudioAttributes aa = new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        Method hit = null;
        Object[] argv = null;
        for (Method m : service.getClass().getDeclaredMethods()) {
            if (!"requestAudioFocus".equals(m.getName())) {
                continue;
            }
            Class<?>[] pt = m.getParameterTypes();
            if (pt.length < 4 || pt[0] != android.media.AudioAttributes.class) {
                continue;
            }
            Object[] a2 = new Object[pt.length];
            int ints = 0;
            int strs = 0;
            boolean okFill = true;
            for (int k = 0; k < pt.length; k++) {
                Class<?> c = pt[k];
                if (c == android.media.AudioAttributes.class) {
                    a2[k] = aa;
                } else if (c == int.class || c == Integer.class) {
                    a2[k] = Integer.valueOf(ints == 0 ? Cfg.focusGain : (ints == 1 ? 0 : 26));
                    ints++;
                } else if (c == String.class) {
                    a2[k] = (strs++ == 0) ? "android" : pkg;
                } else if (c.getName().endsWith("IAudioFocusDispatcher")) {
                    // 这个参数要的是真正的 IAudioFocusDispatcher（Binder 侧接口），
                    // 传 Binder 会被 AudioService 直接判 IllegalArgumentException。
                    // 我们没法在运行时造出合法实现，就别硬来 —— 整条跳过，日志不再刷错。
                    a2[k] = null;
                    okFill = false;
                } else if (c == boolean.class || c == Boolean.class) {
                    a2[k] = Boolean.FALSE;
                } else {
                    a2[k] = null;   // 其它接口（IAudioPolicyCallback / AttributionSourceState 等）传 null
                }
            }
            if (okFill) {
                hit = m;
                argv = a2;
                break;
            }
        }
        if (hit == null) {
            return -99;   // 一个能填的签名都没有
        }
        hit.setAccessible(true);
        Object ret = hit.invoke(service, argv);
        return ret instanceof Integer ? ((Integer) ret).intValue() : 0;
    }

    static int focusAbandon(Object service, String pkg) throws Throwable {
        android.media.AudioAttributes aa = new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        Method hit = null;
        Object[] args = null;
        for (Method m : service.getClass().getDeclaredMethods()) {
            if (!"abandonAudioFocus".equals(m.getName())) {
                continue;
            }
            Class<?>[] pt = m.getParameterTypes();
            Object[] a2 = new Object[pt.length];
            int ints = 0;
            int strs = 0;
            for (int k = 0; k < pt.length; k++) {
                Class<?> c = pt[k];
                if (c == android.media.AudioAttributes.class) {
                    a2[k] = aa;
                } else if (c.getName().endsWith("IAudioFocusDispatcher")) {
                    a2[k] = null;
                } else if (c == String.class) {
                    a2[k] = (strs++ == 0) ? FOCUS_ID : pkg;
                } else if (c == int.class || c == Integer.class) {
                    a2[k] = Integer.valueOf(0);
                    ints++;
                } else if (c == boolean.class || c == Boolean.class) {
                    a2[k] = Boolean.FALSE;
                } else {
                    a2[k] = null;
                }
            }
            hit = m;
            args = a2;
            break;
        }
        if (hit == null) {
            return -99;
        }
        hit.setAccessible(true);
        Object ret = hit.invoke(service, args);
        return ret instanceof Integer ? ((Integer) ret).intValue() : 0;
    }

    /** 只看不拦：记下"谁在要焦点、要的哪种"，出问题时一眼看出游戏有没有收到 duck */
    static int hookFocus(ClassLoader cl, StringBuilder sb) {
        try {
            Class<?> cls = Class.forName("com.android.server.audio.AudioService", false, cl);
            int n = XposedBridge.hookAllMethods(cls, "requestAudioFocus", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (!Cfg.verbose) {
                            return;
                        }
                        Object[] a = p.args;
                        String pkg = null;
                        int gain = -1;
                        for (Object o : a) {
                            if (o instanceof String) {
                                String str = (String) o;
                                if (str.indexOf('.') > 0 && pkg == null) {
                                    pkg = str;
                                }
                            }
                        }
                        for (Object o : a) {
                            if (o instanceof Integer) {
                                gain = ((Integer) o).intValue();
                                break;
                            }
                        }
                        log("焦点请求: " + pkg + " gain=" + gain + " by uid" + Binder.getCallingUid());
                    } catch (Throwable unused) {
                    }
                }
            }).size();
            sb.append("焦点 x");
            sb.append(n);
            sb.append("; ");
            return n;
        } catch (Throwable th) {
            sb.append("焦点钩子失败: ");
            sb.append(th);
            sb.append("; ");
            return 0;
        }
    }

    static boolean pullToNormal(Object service, String why) {
        if (service == null) {
            return false;
        }
        java.lang.reflect.Method method = sSetModeMethod;
        if (method == null) {
            java.lang.reflect.Method[] methodArr = service.getClass().getMethods();
            for (int i = 0; i < methodArr.length; i++) {
                java.lang.reflect.Method m = methodArr[i];
                String name = m.getName();
                if (!name.equals("setMode") && !name.equals("setModeInternal") && !name.equals("setModeInt")) {
                    continue;
                }
                Class<?>[] parameterTypes = m.getParameterTypes();
                // ColorOS 上是 setMode(int, IBinder, String)，以前只认 (int)/(int,String)/(int,String,boolean)
                // → 一条签名都没匹配上，「拉回普通」全部失败。
                boolean ok = parameterTypes.length >= 1 && parameterTypes.length <= 3
                        && parameterTypes[0] == Integer.TYPE;
                for (int j = 1; ok && j < parameterTypes.length; j++) {
                    Class<?> pt = parameterTypes[j];
                    if (pt != String.class && pt != Boolean.TYPE && pt != Integer.TYPE && !pt.getName().equals("android.os.IBinder")) {
                        ok = false;
                    }
                }
                if (!ok) {
                    continue;
                }
                sSetModeMethod = m;
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < parameterTypes.length; j++) {
                    sb.append(j == 0 ? "" : ",");
                    sb.append(parameterTypes[j].getSimpleName());
                }
                log("拉回用 " + name + "(" + sb + ")");
                break;
            }
        }
        if (sSetModeMethod == null) {
            log("拉回失败(" + why + ")：这个 ROM 没有可用的 setMode 签名");
            return false;
        }
        try {
            java.lang.reflect.Method m2 = sSetModeMethod;
            m2.setAccessible(true);
            Class<?>[] parameterTypes2 = m2.getParameterTypes();
            Object[] objArr = new Object[parameterTypes2.length];
            objArr[0] = Integer.valueOf(MODE_NORMAL);
            for (int j = 1; j < parameterTypes2.length; j++) {
                Class<?> pt = parameterTypes2[j];
                if (pt == String.class) {
                    objArr[j] = "android";
                } else if (pt == Boolean.TYPE) {
                    objArr[j] = Boolean.FALSE;
                } else if (pt == Integer.TYPE) {
                    objArr[j] = Integer.valueOf(0);
                } else {
                    objArr[j] = null; // IBinder 之类：系统接受 null
                }
            }
            m2.invoke(service, objArr);
            return true;
        } catch (Throwable th) {
            log("拉回失败(" + why + "): " + th);
            sSetModeMethod = null;
            return false;
        }
    }

    static int currentMode() {
        Object obj = sService;
        if (obj == null) {
            return -1;
        }
        try {
            return modeOf(obj);
        } catch (Throwable unused) {
            return -1;
        }
    }

    /**
     * 各家 ROM（澎湃、OriginOS、One UI…）对 AudioService 的字段名动过手脚，
     * 逐个候选试，命中一个就用。老逻辑只赌 mMode，赌错就整段失效。
     */
    /**
     * ColorOS 等 ROM 把 mMode 改了名（实测本机读不到），这里在 setMode 被调用时
     * 用「调用方要设的那个值」去反查哪个 int 字段等于它——反查一次就记住，之后照用。
     */
    // ★ 热路径安全：AudioService 的钩子是在「持有 AudioService 锁」的时候跑的。
    // 在钩子里再去调 AudioService 自己的方法（getActiveRecordingConfigurations / getMode）
    // 或跨进程读配置，就会自己等自己 —— 实测表现为微信闪退 + 整机触控失灵（system_server 卡死）。
    // 所以热路径只读这三个缓存，缓存由看门狗线程（不持锁）刷新。
    static volatile java.util.Map<Integer, String> sUidMap = new java.util.HashMap<>();
    static volatile long sUidMapAt;
    static int sLastMapSize;
    static final java.util.HashMap<Integer, Long> sMissAt = new java.util.HashMap<>();
    static boolean sMapEmptyLogged;
    // 熔断：同一分钟内异常超过 120 次就整体停手，绝不让模块把手机拖死
    static volatile boolean sTripped;
    static volatile long sTripStopAt;
    static volatile String sLastCmd = "";
    static volatile int sTripCnt;
    static volatile long sTripAt;
    static volatile boolean sRecCache;
    /** 最近一次确认到「被监听 App 正在录音」的时刻（uptimeMillis）：通话的可靠标志。 */
    static volatile long sMicSeenAt;
    static volatile int sModeCache = -1;
    /** 看门狗刷新的 A2DP 在线状态：钩子里不能再去问 AudioService（会自死锁） */

    /**
     * 把「通话策略」的输出优先设备钉到 A2DP。
     * setCommunicationDevice(A2DP) 会被 AudioService 直接拒（invalid device type: 8），
     * 但 setPreferredDeviceForStrategy(STRATEGY_PHONE, A2DP) 走的是策略层的"优先设备"，
     * 不要求是通信设备白名单里的类型。钉住后通话音轨按策略走 A2DP，不再是手机外放/听筒。
     */
    static void pinPhoneStrategy(Object svc) {
        if (!Cfg.strategyPin || svc == null) {
            return;
        }
        try {
            Object strategies = XposedHelpersCompat.callMethod(svc, "getAudioProductStrategies", new Object[0]);
            if (!(strategies instanceof java.util.List)) {
                if (Cfg.verbose) {
                    log("钉策略：拿不到策略表 " + strategies);
                }
                return;
            }
            java.util.List list = (java.util.List) strategies;
            for (int i = 0; i < list.size(); i++) {
                Object st = list.get(i);
                String nm = String.valueOf(XposedHelpersCompat.callMethod(st, "getName", new Object[0]));
                if (nm == null || !nm.toUpperCase(java.util.Locale.US).contains("PHONE")) {
                    continue;
                }
                android.media.AudioDeviceInfo a2dp = BtState.pickA2dp();
                if (a2dp == null) {
                    return;
                }
                Class attrCls = Class.forName("android.media.AudioDeviceAttributes");
                Object attr = attrCls.getConstructor(android.media.AudioDeviceInfo.class).newInstance(a2dp);
                Object ok = XposedHelpersCompat.callMethod(svc, "setPreferredDeviceForStrategy", st, attr);
                log("把通话策略钉到 A2DP：" + nm + " -> " + ok);
                sPinnedStrategy = st;
                return;
            }
            if (Cfg.verbose) {
                log("钉策略：策略表里没有 PHONE 这项（共 " + list.size() + " 项）");
            }
        } catch (Throwable th) {
            if (Cfg.verbose) {
                log("钉策略失败：" + th);
            }
        }
    }

    static Object sPinnedStrategy;

    /** 挂断后把策略优先设备清掉，别影响以后的真电话。 */
    static void unpinPhoneStrategy(Object svc) {
        if (sPinnedStrategy == null || svc == null) {
            return;
        }
        try {
            XposedHelpersCompat.callMethod(svc, "clearPreferredDevicesForStrategy", sPinnedStrategy);
            log("通话结束：已清掉通话策略的 A2DP 优先");
        } catch (Throwable th) {
            // 清不掉也不影响主流程
        } finally {
            sPinnedStrategy = null;
        }
    }

    /**
     * 通话结束：只清内部状态，<b>不再回写媒体音量</b>。
     * <p>
     * 早期版本会把媒体音量"还原"成通话前的值，可那时候音量键已经改成直接调媒体流了，
     * 所谓的"还原"其实是把用户自己调好的音量硬拽回去：日志里就有 141 → 9 这种，
     * 用户感觉是"刷视频时声音突然变了"。现在通话音量就是媒体音量，挂断保持原样。
     */
    static void restoreMediaVolume(Object svc) {
        int saved = sMediaSaved;
        sMediaSaved = -1;
        sLastMusic = -1;
        sLastCall = -1;
        sFineUsed = false;
        if (saved >= 0) {
            log("通话结束：媒体音量保持用户调好的值（不再回写）");
        }
    }

    static volatile boolean sA2dpCache;
    static volatile int sWdGen;
    static volatile boolean sGuard;
    static boolean sBtWasA2dp;
    static boolean sBtInit;
    static volatile long sCacheAt;
    static volatile String sModeField;

    /* ---- 通话焦点：让正在放游戏/音乐的 App 自己 duck 下去 ---- */
    /** 当前是不是我们自己拿着通话焦点 */
    static volatile boolean sFocusWarned;
    static volatile boolean sFocusHeld;
    /** 上一次请求焦点的 App 包名（日志 + 冒充用） */
    static volatile String sFocusPkg;
    static volatile long sLastFocusAt;
    static final String FOCUS_ID = "aegiscore-call";

    static synchronized String learnModeField(Object obj, int known) {
        if (obj == null) {
            return null;
        }
        String found = null;
        String foundLoose = null;
        Class<?> cls = obj.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field[] declaredFields = cls.getDeclaredFields();
                for (int i = 0; i < declaredFields.length; i++) {
                    java.lang.reflect.Field field = declaredFields[i];
                    if (field.getType() != Integer.TYPE) {
                        continue;
                    }
                    int modifiers = field.getModifiers();
                    // static/常量字段（比如 BINAURAL_RECORD_STATE_RESTORE=3）会误判，一律跳过
                    if (java.lang.reflect.Modifier.isStatic(modifiers) || java.lang.reflect.Modifier.isFinal(modifiers)) {
                        continue;
                    }
                    String lower = field.getName().toLowerCase(Locale.US);
                    if (lower.contains("constant") || lower.contains("count") || lower.contains("max") || lower.contains("min")) {
                        continue;
                    }
                    if (!lower.contains("mode")) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        int intValue = field.getInt(obj);
                        if (intValue != known) {
                            continue;
                        }
                        if (found == null) {
                            found = field.getName();
                        }
                    } catch (Throwable unused) {
                    }
                }
            } catch (Throwable unused2) {
            }
            cls = cls.getSuperclass();
        }
        String str = found != null ? found : foundLoose;
        if (str != null) {
            sModeField = str;
            log("通话模式字段 = " + str + "（ROM 改过名，已自动认出来）");
        } else {
            if (!sWarnedField) {
                sWarnedField = true;
                log("通话模式字段认不出：setMode(" + known + ") 时没有任何 int 字段等于它（只记这一次，不影响拦截）");
            }
        }
        return str;
    }

    static int modeOf(Object obj) {
        if (obj == null) {
            return -1;
        }
        // 先问 AudioService.getMode()——ColorOS 把 mMode 藏进别的结构里，字段名全认不出，
        // 但公开 getter 一直有。
        try {
            Object gm = XposedHelpersCompat.callMethod(obj, "getMode", new Object[0]);
            if (gm instanceof Integer) {
                int v = ((Integer) gm).intValue();
                if (v >= 0) {
                    return v;
                }
            }
        } catch (Throwable unused) {
        }
        String str = sModeField;
        if (str != null) {
            try {
                int intField = XposedHelpersCompat.getIntField(obj, str, -12345);
                if (intField != -12345) {
                    return intField;
                }
            } catch (Throwable unused) {
            }
        }
        String[] strArr = {"mMode", "mAudioMode", "mModeInternal", "mSystemMode", "mCurrentMode"};
        for (int i = 0; i < strArr.length; i++) {
            try {
                int intField = XposedHelpersCompat.getIntField(obj, strArr[i], -12345);
                if (intField != -12345) {
                    return intField;
                }
            } catch (Throwable unused) {
            }
        }
        return -1;
    }

    static Object brokerOf(Object obj) {
        String[] strArr = {"mDeviceBroker", "mDeviceBrokerInternal", "mBroker", "mDevBroker", "mAudioDeviceBroker"};
        for (int i = 0; i < strArr.length; i++) {
            Object fieldOf = fieldOf(obj, strArr[i]);
            if (fieldOf != null) {
                return fieldOf;
            }
        }
        return null;
    }

    static Object commDeviceOf(Object obj) {
        String[] strArr = {"mCommunicationDevice", "mCommDevice", "mCommunicationDeviceInternal", "mPreferredCommunicationDevice"};
        for (int i = 0; i < strArr.length; i++) {
            Object fieldOf = fieldOf(obj, strArr[i]);
            if (fieldOf != null) {
                return fieldOf;
            }
        }
        return null;
    }

    static volatile long sRecAt;
    static volatile boolean sRecOurs;

    /**
     * 现在正在录音的有没有「监听列表里的 App」。
     * AudioService.getActiveRecordingConfigurations() 里每条都带 client 包名，
     * 这样 uid 1000 发起的 SCO 也能认领到具体是谁——开关（监听的应用）才真正有意义：
     * 抖音关掉、只有抖音在录音时，这里返回 false，系统内部的 SCO 请求就原样放行。
     */
    static boolean recordingOurs() {
        long now = SystemClock.uptimeMillis();
        if (now - sRecAt < 1200) {
            return sRecOurs;
        }
        sRecAt = now;
        boolean z = false;
        try {
            Object obj = sService;
            if (obj != null) {
                Object list = XposedHelpersCompat.callMethod(obj, "getActiveRecordingConfigurations", new Object[0]);
                if (list instanceof Iterable) {
                    for (Object cfg : (Iterable<?>) list) {
                        String pkg = null;
                        try {
                            Object p = XposedHelpersCompat.callMethod(cfg, "getClientPackageName", new Object[0]);
                            if (p instanceof String) {
                                pkg = (String) p;
                            }
                        } catch (Throwable unused) {
                        }
                        if (pkg != null && matches(pkg)) {
                            z = true;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable unused2) {
        }
        sRecOurs = z;
        return z;
    }

    static String nameOf(boolean z, String str, int i) {
        if (z) {
            return str;
        }
        return "uid" + i + (i == 1000 || i == 0 ? "（系统内部）" : "");
    }

    static void bumpPkg(String str) {
        if (str == null) {
            return;
        }
        synchronized (sPkgCnt) {
            Integer num = sPkgCnt.get(str);
            sPkgCnt.put(str, Integer.valueOf(num == null ? 1 : num.intValue() + 1));
        }
    }

    /** 在实参里任意位置找 AudioDeviceAttributes（不同 ROM 把它放在 args[0] 或 args[1]） */
    static Object deviceArg(Object[] args) {
        if (args == null) {
            return null;
        }
        for (Object o : args) {
            if (o != null && o.getClass().getName().contains("AudioDeviceAttributes")) {
                return o;
            }
        }
        return null;
    }

    /** 实参里第一个"像 uid"的 int（1000 以下、0 以上不算） */
    static int uidArg(Object[] args) {
        if (args == null) {
            return -1;
        }
        for (Object o : args) {
            if (o instanceof Integer) {
                int v = ((Integer) o).intValue();
                if (v >= 10000) {
                    return v;
                }
            }
        }
        return -1;
    }

    /** AudioDeviceAttributes 的设备类型：先走公开 getType()，再退字段名（不同 ROM 字段名不一样）。 */
    /** 现在的通信设备是不是蓝牙（SCO/BLE）。是的话说明真有人在蓝牙通话，别乱拉。 */
    static boolean commIsBt(Object obj) {
        try {
            Object cd = commDeviceOf(obj);
            if (cd == null) {
                return false;
            }
            int type = typeOf(cd);
            return type == 7 || type == 26 || type == 27;
        } catch (Throwable unused) {
            return false;
        }
    }

    static int typeOf(Object obj) {
        try {
            Object t = XposedHelpersCompat.callMethod(obj, "getType", new Object[0]);
            if (t instanceof Integer) {
                return ((Integer) t).intValue();
            }
        } catch (Throwable unused) {
        }
        int t2 = XposedHelpersCompat.getIntField(obj, "mType", -1);
        return t2 >= 0 ? t2 : XposedHelpersCompat.getIntField(obj, "mInternalType", -1);
    }

    static boolean scoResult(XC_MethodHook.MethodHookParam methodHookParam, String str) {
        try {
            Class<?> returnType = ((Method) methodHookParam.method).getReturnType();
            if (returnType == Boolean.TYPE || returnType == Boolean.class) {
                // 设备类的方法要「假装成功」：返回 false 会让 App 以为自己没占到耳机，
                // 转去外放/听筒；返回 true 它就安分地用系统给的路由（也就是 A2DP 媒体路）。
                boolean z = str.contains("Device") || str.contains("device");
                methodHookParam.setResult(Boolean.valueOf(z));
                return true;
            }
            if (returnType == Void.TYPE) {
                methodHookParam.setResult((Object) null);
                return true;
            }
            log(str + " 返回 " + returnType.getSimpleName() + "，不拦（免得空值崩宿主）");
            return false;
        } catch (Throwable th) {
            log("scoResult 异常: " + th);
            return false;
        }
    }

    /**
     * 热路径专用：只查内存表，绝不跨进程问 PackageManager ——
     * 在 AudioService 的锁里做 binder 调用会自己等自己（微信闪退 + 触控失灵就是这么来的）。
     */
    static String pkgFast(int uid) {
        if (uid == 1000 || uid == 0) {
            return "android";
        }
        try {
            java.util.Map<Integer, String> m = sUidMap;
            String v = (m == null) ? null : m.get(Integer.valueOf(uid));
            if (v != null) {
                return v;
            }
            // ★ 兜底：预建表在这台 ROM 上只建到 1 项（PM 反射签名对不上），
            //   光靠表就等于没开。这里像 1.1.3 一样直接问一次 getPackagesForUid，
            //   问到就写回表、下次走缓存。每个 uid 最少隔 60 秒才再问一次。
            long now = SystemClock.uptimeMillis();
            Long last = sMissAt.get(Integer.valueOf(uid));
            if (last != null && now - last.longValue() < 60000) {
                return null;
            }
            sMissAt.put(Integer.valueOf(uid), Long.valueOf(now));
            String p = pkgOf(uid);
            if (p != null) {
                synchronized (sUidMap) {
                    sUidMap.put(Integer.valueOf(uid), p);
                }
                log("uid 直连补表: " + p + "=" + uid);
                return p;
            }
            return null;
        } catch (Throwable unused) {
            return null;
        }
    }

    /** 由看门狗线程刷新（20 秒一次），这里可以安全地问 PackageManager */
    static void refreshUidMap() {
        long now = SystemClock.uptimeMillis();
        if (now - sUidMapAt < 20000) {
            return;
        }
        sUidMapAt = now;
        java.util.ArrayList<String> all = new java.util.ArrayList<>();
        for (String b : Cfg.BUILTIN_APPS) {
            all.add(b);
        }
        for (String[] e : Cfg.EXTRA_APPS) {
            all.add(e[0]);
        }
        for (String[] v : Cfg.VARIANT_APPS) {
            all.add(v[0]);
        }
        for (String c : Cfg.CUSTOM_APPS) {
            all.add(c);
        }
        java.util.HashMap<Integer, String> map = new java.util.HashMap<>();
        // ★ 2.0.1 引入的回归：以前用 AppGlobals.getPackageManager()（IPackageManager）反射
        //   getPackageUid(String,int)。这个方法在 Android 13+ 的签名是
        //   getPackageUid(String,long,int) / getPackageUidAsUser(String,long,int)，
        //   按 (String,int) 反射必然 NoSuchMethodException → 整张 uid 表是空的 →
        //   pkgFast() 永远返回 null → matches() 永远 false → 一句都不拦，日志里全是
        //   「放行 uid10366 的 …（未监听）」。这就是"2.0.x 之后微信彻底不生效"的真凶。
        //   这里改用公开的 PackageManager（ActivityThread.getSystemContext()），
        //   getPackageUid(String,int) / getPackageUidAsUser(String,int,int) 都是 SDK 24 起就有的。
        try {
            Object ctxObj = XposedHelpersCompat.callStatic("android.app.ActivityThread", "getSystemContext", new Object[0]);
            if (ctxObj instanceof android.content.Context) {
                android.content.pm.PackageManager pm = ((android.content.Context) ctxObj).getPackageManager();
                if (pm != null) {
                    for (String one : all) {
                        try {
                            map.put(Integer.valueOf(pm.getPackageUid(one, 0)), one);
                        } catch (Throwable unused) {
                        }
                    }
                    // getPackageUidAsUser 是隐藏 API（不在公开 SDK 里），只能反射；
                    // 用它把"分身/工作资料"（u999 等）的 uid 也映射到同一个包名。
                    int[] users = {999, 10};
                    java.lang.reflect.Method asUser = null;
                    try {
                        asUser = pm.getClass().getMethod("getPackageUidAsUser", String.class, Integer.TYPE, Integer.TYPE);
                    } catch (Throwable unused) {
                    }
                    if (asUser != null) {
                        for (int userId : users) {
                            for (String one : all) {
                                try {
                                    Object v = asUser.invoke(pm, one, Integer.valueOf(0), Integer.valueOf(userId));
                                    if (v instanceof Integer && ((Integer) v).intValue() > 0) {
                                        map.put((Integer) v, one);
                                    }
                                } catch (Throwable unused) {
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable unused) {
        }
        // 公开 API 也拿不到时，退回 IPackageManager，但把签名都试一遍
        if (map.isEmpty()) {
            try {
                Object ipm = XposedHelpersCompat.callStatic("android.app.AppGlobals", "getPackageManager", new Object[0]);
                if (ipm != null) {
                    java.lang.reflect.Method muid = null;
                    java.lang.reflect.Method muser = null;
                    for (java.lang.reflect.Method m : ipm.getClass().getMethods()) {
                        if (!m.getName().equals("getPackageUid") && !m.getName().equals("getPackageUidAsUser")) {
                            continue;
                        }
                        Class<?>[] ps = m.getParameterTypes();
                        if (ps.length == 2 && ps[0] == String.class) {
                            muid = m;
                        } else if (ps.length == 3 && ps[0] == String.class) {
                            muser = m;
                        }
                    }
                    for (String one : all) {
                        if (muid != null) {
                            try {
                                Object v = muid.invoke(ipm, one, Integer.valueOf(0));
                                if (v instanceof Integer && ((Integer) v).intValue() > 0) {
                                    map.put((Integer) v, one);
                                }
                            } catch (Throwable unused) {
                            }
                        }
                        if (muser != null) {
                            try {
                                Object v = muser.invoke(ipm, one, Long.valueOf(0L), Integer.valueOf(999));
                                if (v instanceof Integer && ((Integer) v).intValue() > 0) {
                                    map.put((Integer) v, one);
                                }
                            } catch (Throwable unused) {
                            }
                        }
                    }
                }
            } catch (Throwable unused) {
            }
        }
        int pmCnt = map.size();
        int listCnt = readPackagesList(map);
        // 合并而不是覆盖：钩子里学到的 uid->包名 不能被一次刷新冲掉
        java.util.HashMap<Integer, String> merged = new java.util.HashMap<>();
        // 清掉历史上可能的坏键（早期 IPackageManager 兜底会把 -1 写进来，日志里出现过「-1=包名」）
        for (java.util.Map.Entry<Integer, String> en : sUidMap.entrySet()) {
            if (en.getKey() != null && en.getKey().intValue() > 0) {
                merged.put(en.getKey(), en.getValue());
            }
        }
        merged.putAll(map);
        if (!merged.isEmpty()) {
            sUidMap = merged;
            if (merged.size() != sLastMapSize || listCnt > 0) {
                sLastMapSize = merged.size();
                log("uid 表: " + merged.size() + " 项（PM=" + pmCnt + " 列表=" + listCnt + "）样本: " + sample(merged));
            }
        } else if (!sMapEmptyLogged) {
            sMapEmptyLogged = true;
            log("uid 表为空！认不出任何 App，模块等于没开（请把这行发给我）");
        }
    }

    /**
     * 直接读系统包清单，完全绕开 PackageManager 的版本差异：
     *   /data/system/packages.list            每行「包名 uid 标志 数据目录 ...」
     *   /data/system/users/999/packages.list  分身 / 工作资料（ColorOS 应用分身跑在 u999）
     * system_server 是 uid 1000，和这些文件同属 system，读得到。
     * 这是最"笨"也最稳的一条路：不反射、不跨进程、不受 ROM 改签名影响。
     */
    static int readPackagesList(java.util.HashMap<Integer, String> map) {
        String[] files = {"/data/system/packages.list", "/data/system/users/999/packages.list", "/data/system/users/10/packages.list"};
        int added = 0;
        for (String f : files) {
            java.io.BufferedReader br = null;
            try {
                br = new java.io.BufferedReader(new java.io.FileReader(f));
                String line;
                while ((line = br.readLine()) != null) {
                    String[] p = line.trim().split("\\s+");
                    if (p.length < 2 || !monitored(p[0])) {
                        continue;
                    }
                    try {
                        int u = Integer.parseInt(p[1]);
                        if (u > 0) {
                            map.put(Integer.valueOf(u), p[0]);
                            added++;
                        }
                    } catch (NumberFormatException unused) {
                    }
                }
            } catch (Throwable unused2) {
            } finally {
                if (br != null) {
                    try {
                        br.close();
                    } catch (Throwable unused3) {
                    }
                }
            }
        }
        return added;
    }

    static String sample(java.util.Map<Integer, String> map) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (java.util.Map.Entry<Integer, String> e : map.entrySet()) {
            if (n++ >= 4) {
                break;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    static boolean monitored(String pkg) {
        // 直接复用开关逻辑：内置 3 个 + 额外 4 个（可单独关）+ 配置里手写的包名
        return pkg != null && Cfg.appEnabled(pkg);
    }

    static String pkgOf(int i) {
        String[] strArr;
        try {
            Object callStatic = XposedHelpersCompat.callStatic("android.app.AppGlobals", "getPackageManager", new Object[0]);
            if (callStatic == null || (strArr = (String[]) callStatic.getClass().getMethod("getPackagesForUid", Integer.TYPE).invoke(callStatic, Integer.valueOf(i))) == null || strArr.length <= 0) {
                return null;
            }
            return strArr[0];
        } catch (Throwable unused) {
            return null;
        }
    }

    static void startWatchdog() {
        if (sWatchdog) {
            return;
        }
        sWatchdog = true;
        final int gen = sWdGen + 1;
        sWdGen = gen;
        try {
            // ★ 不能用主线程：tick 里要问 PackageManager、读录音归属、写统计文件，
            // 全放在 system_server 主线程会拖慢整机（表现就是触控发木）。
            HandlerThread wdThread = new HandlerThread("aegiscore-wd");
            wdThread.start();
            final Handler handler = new Handler(wdThread.getLooper());
            handler.postDelayed(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    // 被新一代看门狗接管后，这一代立刻退休，不许再补发任务（否则会双跑）
                    if (gen != sWdGen) {
                        return;
                    }
                    try {
                        SystemHooks.tick();
                    } catch (Throwable th) {
                        SystemHooks.log("看门狗异常: " + th);
                    }
                    if (gen == sWdGen) {
                        handler.postDelayed(this, SystemHooks.nextDelay());
                    }
                }
            }, 3000L);
            log("看门狗已启动");
            startGuard();
        } catch (Throwable th) {
            sWatchdog = false;
            log("看门狗起不来: " + th);
        }
    }

    static long nextDelay() {
        // 开关关掉时要靠 20 秒窗口把通话模式拉回来，必须保持 3 秒；
        // 开关开着时只有 120 秒兜底，空闲就放到 5 秒，刚拦截过才加密到 1.5 秒
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            // 两个开关都关着：还没拿到 AudioService 实例时就别每 3 秒空转
            return sService == null ? 15000L : 3000L;
        }
        long since = sLastOursReq > 0 ? SystemClock.uptimeMillis() - sLastOursReq : Long.MAX_VALUE / 2;
        return since <= 130000 ? Cfg.tuneTickActive : Cfg.tuneTickIdle;
    }

    static void tick() {
        long now = SystemClock.uptimeMillis();
        if (sLastTickAt > 0 && now - sLastTickAt > 45000) {
            log("看门狗停顿 " + (now - sLastTickAt) + "ms（已恢复）");
        }
        sLastTickAt = now;
        drainLog();
        if (sStatsDirty) {
            sStatsDirty = false;
            try {
                writeStats();
            } catch (Throwable unusedS) {
            }
        }
        // 看门狗每 1.5~5 秒跑一次，顺手把配置刷新一下——开关改了要马上生效，
        // 不能等下一条拦截请求才 reload
        try {
            Cfg.maybeReload();
        } catch (Throwable unused) {
        }
        // ★ uid 表必须在这里刷，不能放在 sService 判空之后：
        //   没拦到 setMode 时 sService 一直是 null，tick 会提前 return，
        //   表就永远建不起来 → pkgFast() 恒 null → matches() 恒 false →
        //   日志里全是「放行 uid10366 的 …（未监听）」，微信/QQ 全部放行。
        try {
            refreshUidMap();
        } catch (Throwable unusedUid) {
        }
        Object obj = sService;
        if (obj == null) {
            return;
        }
        // 保险：万一 sService 抓到的是别的对象（同名方法/被替换），
        // 对它反射读字段只会白抛异常，直接丢掉、等下一次 setMode 重新抓。
        if (!obj.getClass().getName().endsWith("AudioService")) {
            log("sService 不是 AudioService（" + obj.getClass().getName() + "），丢掉重取");
            sService = null;
            return;
        }
        // 熔断自恢复：熔断只是"别再乱动"，不是永久死了。
        // 10 分钟没再出异常就放行，异常会立刻重新熔断，来回抖动也只多记一行日志。
        if (sTripped && sTripStopAt > 0 && now - sTripStopAt > 60000) {
            sTripped = false;
            sTripCnt = 0;
            sTripStopAt = 0;
            log("熔断已过 60 秒，自动恢复拦截");
        }
        // 命令通道：App 侧「一键恢复媒体路由」写 conf 的 cmd=restore-<时间戳>
        String cmd = Cfg.cmd;
        if (cmd != null && !cmd.equals(sLastCmd)) {
            sLastCmd = cmd;
            if (cmd.startsWith("on") || cmd.startsWith("resume")) {
                sTripped = false;
                sTripCnt = 0;
                sTripStopAt = 0;
                if (sRecCache || modeOf(obj) == MODE_IN_COMMUNICATION) {
                    sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
                }
                log("收到命令：立即启动接管（熔断已清，马上生效）");
            } else if (cmd.startsWith("restore")) {
                if (!Cfg.legacy) {
                    healA2dpSuspended(obj);
                }
                pullToNormal(obj, "restore");
                XposedHelpersCompat.callMethod(obj, "stopBluetoothSco", new Object[0]);
                sCallUntil = 0L;
                sMode3Ticks = 0;
                log("收到命令：恢复媒体路由（清挂起 + 停 SCO + 回普通模式）");
            }
        }
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            int intField = modeOf(obj);
            long uptimeMillis = SystemClock.uptimeMillis() - sLastOursReq;
            if (intField != MODE_IN_COMMUNICATION || sPulledOff || sLastOursReq <= 0 || uptimeMillis >= 20000) {
                if (intField != MODE_IN_COMMUNICATION) {
                    sPulledOff = false;
                    return;
                }
                return;
            }
            sPulledOff = true;
            cntPull++;
            log("开关已关：把通话模式拉回普通（立刻回 A2DP）");
            try {
                pullToNormal(obj, "tick");
            } catch (Throwable th) {
                log("主动松开失败: " + th);
            }
            writeStats();
            return;
        }
        sPulledOff = false;
        int mode = modeOf(obj);
        sModeCache = mode;
        // 真电话（mode=2）一出现就把"通话策略钉 A2DP"撤掉：蓝牙通话靠 SCO 走耳机，
        // 策略还钉在 A2DP 的话，来电会听不到、也说不出话。
        if (mode == 2) {
            unpinPhoneStrategy(obj);
            restoreMediaVolume(obj);
        }
        try {
            sA2dpCache = BtState.a2dp();
        } catch (Throwable ignored) {
        }
        // 耳机插拔/重连：把上一轮留下的窗口、卡住计数清掉。
        // 不清的话，断开时留下的 sCallUntil 会让"没耳机也拦听筒请求"，
        // 重连后又可能还按旧状态走 → 表现就是"蓝牙关掉再连上还是外放"。
        boolean a2dpNow = sA2dpCache;
        if (!sBtInit) {
            sBtInit = true;
            sBtWasA2dp = a2dpNow;
        } else if (a2dpNow != sBtWasA2dp) {
            sBtWasA2dp = a2dpNow;
            sCallUntil = 0L;
            sMode3Ticks = 0;
            log(a2dpNow ? "蓝牙耳机已连上：重置内部状态（媒体重新走耳机）" : "蓝牙耳机已断开：重置内部状态");
            if (a2dpNow) {
                try {
                    healA2dpSuspended(obj);
                } catch (Throwable unusedBt) {
                }
            }
        }
        sRecCache = recordingOurs();
        if (sRecCache) {
            sMicSeenAt = SystemClock.uptimeMillis();
        }
        sCacheAt = SystemClock.uptimeMillis();
        // 开关是"实时的"：配置一改（哪怕正在通话），立刻按新配置松手
        if (Cfg.gen != sLastGen) {
            sLastGen = Cfg.gen;
            // 方向很重要：关的时候必须无条件松手（哪怕正在录音），否则"关了还在拦/还糊"，
            // 用户只能靠重启系统框架恢复——这正是之前踩过的坑。
            boolean on = Cfg.gameMode || Cfg.blockSco || Cfg.blockCommDevice;
            if (!on) {
                sCallUntil = 0L;
                sMode3Ticks = 3;
                log("开关→关：松开通话模式，回到 A2DP");
                try {
                    pullToNormal(obj, "off");
                } catch (Throwable unused0) {
                }
                try {
                    XposedHelpersCompat.callMethod(obj, "stopBluetoothSco", new Object[0]);
                } catch (Throwable unused1) {
                }
                writeStats();
            } else if (sLastOn != null && !sLastOn.booleanValue()) {
                log("开关→开：开始接管（通话中会先从下一句 SCO 请求起拦）");
                sCallUntil = recordingOurs() ? SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L : 0L;
            } else if (recordingOurs()) {
                // 其他配置项变了、且有 App 正在通话 → 立刻接管
                sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
            } else {
                // 开关整体还开着，但已经没有任何"监听中的应用"在录音/通话了
                // （典型：通话中把微信开关拨到关）→ 立刻松手，别让通话模式卡在 3。
                sCallUntil = 0L;
                if (mode == MODE_IN_COMMUNICATION) {
                    try {
                        pullToNormal(obj, "appoff");
                        XposedHelpersCompat.callMethod(obj, "stopBluetoothSco", new Object[0]);
                        // 顶回去一次，让 SCO 立刻释放（只在这条"用户主动关掉"的路径上做）
                        pullToNormal(obj, "appoff2");
                        log("监听的应用都关了：松开通话模式，回到 A2DP");
                    } catch (Throwable unusedOff) {
                    }
                }
            }
            sLastOn = Boolean.valueOf(on);
            if (on && mode == MODE_IN_COMMUNICATION && sCallUntil <= SystemClock.uptimeMillis() && !recordingOurs()) {
                sMode3Ticks = 3;
                log("开关变了：松开通话模式，回到 A2DP");
                try {
                    pullToNormal(obj, "tick");
                } catch (Throwable unused) {
                }
                try {
                    XposedHelpersCompat.callMethod(obj, "stopBluetoothSco", new Object[0]);
                } catch (Throwable unused2) {
                }
                writeStats();
            }
        }
        if (mode < 0 && !sWarnedField) {
            sWarnedField = true;
            log("读不到通话模式字段（ROM 可能改过名），已尝试 mMode/mAudioMode/mModeInternal/mSystemMode/mCurrentMode");
        }
        if (mode == MODE_IN_COMMUNICATION) {
            sMode3Ticks++;
        } else {
            sMode3Ticks = 0;
        }
        // 核心兜底：只要开着「通话时保持普通模式」，通话模式一冒头就按回去（5 秒最多一次）。
        // 微信这类走 native 的 App 我们钩不到它的 setMode，只能靠这里把通话路由打掉，
        // 否则它一句 native setPhoneState 就能把整机切进通话模式、A2DP 被挂起、音质塌掉。
        long now3 = SystemClock.uptimeMillis();
        // 通话结束了就把窗口关掉，别让下一个 App（可能还是关掉的）背锅
        // 别用 mode 判断通话结束：我们本来就在把 mode 按回 NORMAL，
        // 那样通话中每一拍都会误判成"结束了"，于是 restoreMediaVolume 把媒体音量改回
        // 通话前的值——表现就是"音量拉满又自己掉回去"。
        boolean callOver = sCallUntil <= now3 && mode != MODE_IN_COMMUNICATION && !recordingOurs();
        if (callOver && (sMediaSaved >= 0 || sPinnedStrategy != null)) {
            // 窗口到点、或者音量/策略还留着没还，都要收尾一次（以前只在窗口内才收，
            // 窗口一过就再也不会还原，媒体音量会一直停在通话时调的那个值）
            sCallUntil = 0L;
            unpinPhoneStrategy(obj);
            restoreMediaVolume(obj);
        }
        // 1.1.3 兼容模式：当年只在「匹配到的 App 刚请求过」的 120 秒窗口里拉回，
        // 平常一律不主动改模式（这版就是靠这个让微信正常的）
        boolean inWindow = Cfg.legacy
                ? (sLastOursReq > 0 && now3 - sLastOursReq <= 120000)
                : (sCallUntil > now3 || recordingOurs());
        // 通话里让别的 App 自己让路：只发/收焦点，不改路由、不改音量。
        // ★ 只认"录音中"（真在通话），不再用 120 秒遗留窗口 —— 微信收条语音、刚挂断
        // 都可能让窗口还在，那段时间别的 App 会被一直 duck（刷视频突然变小就是这个）。
        try {
            focusSync(Cfg.focusHelp && Cfg.blockCommDevice && recordingOurs(), obj);
        } catch (Throwable thFocus) {
            log("焦点同步失败: " + thFocus);
        }
        if (Cfg.keepModeNormal && Cfg.blockSco && inWindow && mode == MODE_IN_COMMUNICATION && now3 - sLastPullAt >= Cfg.tunePull) {
            sLastPullAt = now3;
            cntPull++;
            log("通话模式被顶起(mode=3)，拉回普通(第 " + cntPull + " 次)");
            try {
                pullToNormal(obj, "tick");
            } catch (Throwable th) {
                log("拉回失败: " + th);
            }
            sMode3Ticks = 0;
            writeStats();
            return;
        }
        // 过了 120 秒窗口也别放任：连续 3 次（约 15 秒）都停在通话模式，说明有别的路把它顶上去了
        // （我们的钩子没匹配到，或者系统自己改的），这种状态不拉回来 A2DP 就一直哑着，只能重启系统框架
        // 两道保险，免得把别人的正常通话打掉：
        // ① 用户关掉了「通话时保持普通模式」就不管；
        // ② 只有「通话模式但没有任何通信设备」才是卡死的样子——真在通话的 App 会设一个通信设备。
        // 读不到通话模式（ROM 改名字还没认出来）也不能干看着：窗口一开就定期拉回
        if (!Cfg.legacy && mode < 0 && Cfg.keepModeNormal && Cfg.blockSco && inWindow && now3 - sLastPullAt >= Cfg.tunePull) {
            sLastPullAt = now3;
            cntPull++;
            log("读不到通话模式，按窗口直接拉回普通（第 " + cntPull + " 次）");
            pullToNormal(obj, "unknown-mode");
            writeStats();
        }
        boolean stuck = Cfg.keepModeNormal && Cfg.blockSco && mode == MODE_IN_COMMUNICATION && sMode3Ticks >= 3
                && (inWindow || commDeviceOf(obj) == null || (!commIsBt(obj) && Cfg.legacy));
        if (stuck) {
            cntStuck++;
            sMode3Ticks = 0;
            log("通话模式卡住（第 " + cntStuck + " 次），拉回普通");
            try {
                if (pullToNormal(obj, "tick") && currentMode() == MODE_IN_COMMUNICATION) {
                    log("拉回后读回还是通话模式，说明有人在反复顶（第 " + cntStuck + " 次）");
                }
            } catch (Throwable th) {
                log("卡住拉回失败: " + th);
            }
            sLastOursReq = 0L;
            writeStats();
            return;
        }
        // A2DP 挂起标志一旦卡在 true，媒体就一直没声音，只能重启系统框架——
        // 所以空闲态（mode==0 且没有监听的应用在录音）无条件清一次；真电话/通话中不碰。
        if (mode != 2 && (mode != MODE_IN_COMMUNICATION || !sRecCache)) {
            healA2dpSuspended(obj);
        }
        heartbeat();
        if (Cfg.keepModeNormal && Cfg.blockSco
                && SystemClock.uptimeMillis() - sLastOursReq <= 120000 && modeOf(obj) == MODE_IN_COMMUNICATION) {
            sRestored++;
            log("看门狗: 通话模式又回来了，拉回普通 (第 " + sRestored + " 次)");
            try {
                pullToNormal(obj, "tick");
            } catch (Throwable th2) {
                log("看门狗拉回失败: " + th2);
            }
            sLastOursReq = 0L;
        }
    }

    // 看门狗防呆：tick 里要调 binder（问录音归属、取设备表、查包名），
    // 万一某个 ROM 上卡住，看门狗会静默停摆——那时模块看着"活着"，其实一动不动。
    // 这里另外起一条极轻的线程，每 15 秒看一眼心跳，超 60 秒就换一代看门狗。
    static void startGuard() {
        if (sGuard) {
            return;
        }
        sGuard = true;
        try {
            Thread thread = new Thread(new Runnable() {
                @Override // java.lang.Runnable
                public void run() {
                    while (true) {
                        try {
                            Thread.sleep(15000L);
                        } catch (InterruptedException unused) {
                            return;
                        }
                        try {
                            long gap = SystemClock.uptimeMillis() - sLastTickAt;
                            if (sLastTickAt > 0 && gap > 60000) {
                                log("看门狗卡住 " + gap + "ms，换一代继续");
                                sWatchdog = false;
                                startWatchdog();
                            }
                        } catch (Throwable unused2) {
                        }
                    }
                }
            }, "aegiscore-guard");
            thread.setDaemon(true);
            thread.start();
        } catch (Throwable unused) {
            sGuard = false;
        }
    }

    static void mark(String str) {
        log(str);
        final String str2 = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + str;
        synchronized (SystemHooks.class) {
            if (!sMarking) {
                sMarking = true;
                new Thread(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        // 原来失败会连睡 30 次 × 8 秒（4 分钟）一直占着线程，失败基本都是环境问题，重试 3 次够了
                        try {
                            for (int i = 0; i < 3 && !SystemHooks.writeMark(str2); i++) {
                                try {
                                    Thread.sleep(5000L);
                                } catch (InterruptedException unused) {
                                    return;
                                }
                            }
                        } finally {
                            SystemHooks.sMarking = false;
                        }
                    }
                }, "aegiscore-mark").start();
            }
        }
        try {
            // 属性值上限 91 字节，超了整个 set 直接失败（日志里那句 "longer than 91 bytes" 就是它），
            // 所以这条通道只放一个短状态，详细内容看 /data/misc/aegiscore/aegiscore_sys.log
            Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class).invoke(null, "sys.aegiscore.sys", new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " 系统层已接管");
        } catch (Throwable th) {
            log("属性通道也没成: " + cause(th));
        }
    }

    static Object fieldOf(Object obj, String str) {
        Class<?> cls = obj.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field declaredField = cls.getDeclaredField(str);
                declaredField.setAccessible(true);
                return declaredField.get(obj);
            } catch (NoSuchFieldException unused) {
                cls = cls.getSuperclass();
            } catch (Throwable unused2) {
                return null;
            }
        }
        return null;
    }

    static boolean setBool(Object obj, String str, boolean z) {
        Class<?> cls = obj.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field declaredField = cls.getDeclaredField(str);
                declaredField.setAccessible(true);
                declaredField.setBoolean(obj, z);
                return true;
            } catch (NoSuchFieldException unused) {
                cls = cls.getSuperclass();
            } catch (Throwable unused2) {
                return false;
            }
        }
        return false;
    }

    /** 有些机型被拦下 SCO 后 A2DP 的挂起标志会一直留 true，媒体就哑在蓝牙上，只有重启系统框架能恢复。 */
    static void healA2dpSuspended(Object obj) {
        try {
            Object broker = brokerOf(obj);
            if (broker == null) {
                return;
            }
            // 挂起标志的名字也各家不同，命中哪个清哪个
            String[] strArr = {"mA2dpSuspended", "mA2dpSuspendedLocked", "mBluetoothA2dpSuspended", "mScoSuspended"};
            for (int i = 0; i < strArr.length; i++) {
                Object fieldOf = fieldOf(broker, strArr[i]);
                if (!(fieldOf instanceof Boolean) || !((Boolean) fieldOf).booleanValue()) {
                    continue;
                }
                if (setBool(broker, strArr[i], false)) {
                    log("A2DP 挂起标志卡住了（" + strArr[i] + "），已清掉");
                    writeStats();
                    return;
                }
            }
        } catch (Throwable unused) {
        }
    }

    static void heartbeat() {
        long uptimeMillis = SystemClock.uptimeMillis();
        if (uptimeMillis - sLastBeat < 300000) {
            return;
        }
        sLastBeat = uptimeMillis;
        Object obj = sService;
        int intField = modeOf(obj);
        log("心跳 mode=" + intField + " 拦SCO=" + cntSco + " 拦设备=" + cntDev + " 拉回=" + cntPull + " 卡住=" + cntStuck + (SystemClock.uptimeMillis() < sCallUntil ? " 跟随窗口=开" : " 跟随窗口=关"));
    }

    // 拦到东西时只打个脏标记，落盘交给看门狗线程（钩子里写文件会被 IO 拖住）
    static volatile boolean sStatsDirty;

    static void bumpStats() {
        sStatsDirty = true;
    }

    /* 只留判断路由要用的行，别把几万行 dumpsys 全塞进日志 */
    static void writeStats() {
        try {
            File file = new File("/data/misc/aegiscore");
            if (!file.exists()) {
                file.mkdirs();
            }
            String str = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " 拦SCO=" + cntSco + " 拦设备=" + cntDev + " 拉回=" + cntPull + " 卡住=" + cntStuck + " uid表=" + (sUidMap == null ? 0 : sUidMap.size()) + "\n" + topPkgs() + "\n";
            FileWriter fileWriter = new FileWriter(new File(file, "aegiscore_stats.txt"), false);
            try {
                fileWriter.write(str);
                fileWriter.close();
            } catch (Throwable th) {
                fileWriter.close();
                throw th;
            }
        } catch (Throwable unused) {
        }
    }

    static String topPkgs() {
        StringBuilder sb = new StringBuilder("按包: ");
        synchronized (sPkgCnt) {
            java.util.ArrayList<java.util.Map.Entry<String, Integer>> arrayList = new java.util.ArrayList<>(sPkgCnt.entrySet());
            java.util.Collections.sort(arrayList, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
                public int compare(java.util.Map.Entry<String, Integer> e1, java.util.Map.Entry<String, Integer> e2) {
                    return e2.getValue().intValue() - e1.getValue().intValue();
                }
            });
            int i = 0;
            for (java.util.Map.Entry<String, Integer> entry : arrayList) {
                if (i >= 5) {
                    break;
                }
                if (i > 0) {
                    sb.append(" | ");
                }
                sb.append(entry.getKey());
                sb.append("=");
                sb.append(entry.getValue());
                i++;
            }
        }
        return sb.toString();
    }

    static boolean writeMarkFile(String str) {
        try {
            File file = new File("/data/misc/aegiscore");
            if (!file.exists()) {
                file.mkdirs();
            }
            FileWriter fileWriter = new FileWriter(new File(file, "aegiscore_sys.txt"), true);
            try {
                fileWriter.write(str + "\n");
                return true;
            } finally {
                fileWriter.close();
            }
        } catch (Throwable th) {
            log("写 /data/misc 失败: " + cause(th));
            return false;
        }
    }

    static boolean writeMark(String str) {
        boolean z = true;
        if (writeMarkFile(str)) {
            return true;
        }
        try {
            Object invoke = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread", new Class[0]).invoke(null, new Object[0]);
            Object invoke2 = invoke.getClass().getMethod("getSystemContext", new Class[0]).invoke(invoke, new Object[0]);
            Object invoke3 = invoke2.getClass().getMethod("getContentResolver", new Class[0]).invoke(invoke2, new Object[0]);
            Bundle bundle = new Bundle();
            bundle.putString("line", str);
            Object invoke4 = invoke3.getClass().getMethod("call", Uri.class, String.class, String.class, Bundle.class).invoke(invoke3, Uri.parse("content://com.dsh.aegiscore.logsink"), "sysmark", null, bundle);
            if (!(invoke4 instanceof Bundle) || !((Bundle) invoke4).getBoolean("ok")) {
                z = false;
            }
            if (!z) {
                log("写 App 返回 false");
            }
            return z;
        } catch (Throwable th) {
            log("写 App 失败: " + cause(th));
            return false;
        }
    }

    static String cause(Throwable th) {
        while (th.getCause() != null) {
            th = th.getCause();
        }
        return th.getClass().getSimpleName() + ": " + th.getMessage();
    }

    static void onSetMode(XC_MethodHook.MethodHookParam methodHookParam) {
        int intValue;
        if (methodHookParam.thisObject != null) {
            sService = methodHookParam.thisObject;
        }
        // Configuration is refreshed by tick(), outside AudioService's audio locks.
        if (!Cfg.keepModeNormal || methodHookParam.args == null || methodHookParam.args.length == 0) {
            return;
        }
        int i = -1;
        String str = null;
        for (int i2 = 0; i2 < methodHookParam.args.length; i2++) {
            Object obj = methodHookParam.args[i2];
            if ((obj instanceof Integer) && i < 0) {
                i = i2;
            } else if ((obj instanceof String) && str == null) {
                str = (String) obj;
            }
        }
        if (i >= 0 && (intValue = ((Integer) methodHookParam.args[i]).intValue()) == MODE_IN_COMMUNICATION) {
            if (str == null) {
                try {
                    str = pkgFast(Binder.getCallingUid());
                } catch (Throwable unused2) {
                }
            }
            if (sModeField == null) {
                try {
                    learnModeField(methodHookParam.thisObject, intValue);
                } catch (Throwable unused3) {
                }
            }
            boolean isPhone = "android".equals(str) || "com.android.phone".equals(str)
                    || "com.android.server.telecom".equals(str);
            if (isPhone) {
                sRealCallUntil = SystemClock.uptimeMillis() + 60000L;
            }
            boolean matches = matches(str) && !isPhone;
            // ★ 顺手把「调用者 uid = 这个包」记进表里：微信 setMode(3) 时
            //   Binder.getCallingUid() 就是 10366，之后它发 SCO/设备请求时
            //   即使预建表残缺，也能立刻认出是谁，不再「未监听」全放行。
            if (matches && str != null) {
                synchronized (sUidMap) {
                    sUidMap.put(Integer.valueOf(Binder.getCallingUid()), str);
                }
                sFocusPkg = str;   // 通话焦点冒充这个包名
            }
            if (!matches) {
                sLastOursReq = 0L;
            }
            StringBuilder sb = new StringBuilder("setMode(");
            sb.append(intValue);
            sb.append(") pkg=");
            sb.append(str);
            sb.append(matches ? " -> 改成 NORMAL" : "");
            if (Cfg.verbose) {
                log(sb.toString());
            }
            if (matches) {
                methodHookParam.args[i] = 0;
                sService = methodHookParam.thisObject;
                sLastOursReq = SystemClock.uptimeMillis();
                // 关键：微信这类 App 自己只调一次 setMode(3)，真正把流换成通话流的是
                // uid1000 的系统内部调用。这里开窗口，好让后面的 uid1000 请求被认出来。
                sCallUntil = SystemClock.uptimeMillis() + Cfg.tuneWindow * 1000L;
                startWatchdog();
            }
        }
    }

    static boolean matches(String str) {
        if (str == null) {
            return false;
        }
        return Cfg.appEnabled(str);
    }

    static String sLastLogKey;
    static long sLastLogAt;
    static int sLogBurst;
    static long sLogBurstAt;

    /** 同一句话（数字归一化）1 秒内只写一条；再叠一个每秒 30 条的硬上限。 */
    static boolean skipLog(String str) {
        String key = str.replaceAll("[0-9]+", "#");
        long now = SystemClock.uptimeMillis();
        if (key.equals(sLastLogKey) && now - sLastLogAt < 1000) {
            sLastLogAt = now;
            return true;
        }
        if (now - sLogBurstAt >= 1000) {
            sLogBurstAt = now;
            sLogBurst = 0;
        }
        sLogBurst++;
        sLastLogKey = key;
        sLastLogAt = now;
        return sLogBurst > 30;
    }

    // 热路径只入队（内存操作），落盘由看门狗线程统一做：
    // 在 AudioService 锁里写 /data/misc 是会被 IO 拖住的，严重时整机发木。
    static final java.util.concurrent.ArrayBlockingQueue<String> sLogQ =
            new java.util.concurrent.ArrayBlockingQueue<>(2048);

    static void log(String str) {
        if (skipLog(str)) {
            return;
        }
        try {
            // 热路径上别每次 new SimpleDateFormat：用 ThreadLocal 复用，省 GC
            sLogQ.offer(fmt().format(new Date()) + " " + str);
        } catch (Throwable unused) {
        }
    }

    private static final ThreadLocal<SimpleDateFormat> FMT = new ThreadLocal<SimpleDateFormat>() {
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        }
    };

    static SimpleDateFormat fmt() {
        return FMT.get();
    }

    /** 看门狗线程调用：把队列里的日志写进 /data/misc/aegiscore/aegiscore_sys.log */
    static void drainLog() {
        if (sLogQ.isEmpty()) {
            return;
        }
        try {
            File dir = new File("/data/misc/aegiscore");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File f = new File(dir, "aegiscore_sys.log");
            if (f.length() > 262144L) {
                File old = new File(dir, "aegiscore_sys.log.old");
                old.delete();
                f.renameTo(old);
            }
            FileWriter fw = new FileWriter(f, true);
            try {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < 400; i++) {
                    String line = sLogQ.poll();
                    if (line == null) {
                        break;
                    }
                    sb.append(line).append('\n');
                }
                fw.write(sb.toString());
            } finally {
                fw.close();
            }
        } catch (Throwable unused2) {
        }
    }

    static String brief(Method method) {
        return method.getName() + Arrays.toString(method.getParameterTypes());
    }
}
