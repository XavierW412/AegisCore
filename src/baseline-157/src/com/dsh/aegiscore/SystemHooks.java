package com.dsh.aegiscore;

import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

/* loaded from: classes.dex */
public final class SystemHooks {
    static final int MODE_IN_COMMUNICATION = 3;
    static final int MODE_NORMAL = 0;
    static volatile int cntDev;
    static volatile int cntPull;
    static volatile int cntSco;
    static volatile long sLastOursReq;
    static boolean sMarking;
    static volatile long sLastStats;
    static volatile boolean sPulledOff;
    static volatile int sRestored;
    static volatile Object sService;
    static volatile boolean sWatchdog;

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
                    i = XposedBridge.hookAllMethods(cls, "setMode", new XC_MethodHook() { // from class: com.dsh.aegiscore.SystemHooks.1
                        protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                            try {
                                SystemHooks.onSetMode(methodHookParam);
                            } catch (Throwable th) {
                                SystemHooks.log("setMode 钩子异常: " + th);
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
                    i2 = XposedBridge.hookAllMethods(cls, "setModeInt", new XC_MethodHook() { // from class: com.dsh.aegiscore.SystemHooks.2
                        protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                            try {
                                SystemHooks.onSetMode(methodHookParam);
                            } catch (Throwable th2) {
                                SystemHooks.log("setModeInt 钩子异常: " + th2);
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
        mark("系统钩子: " + ((Object) sb));
        return sb.toString();
    }

    static int hookScoAndRoute(Class<?> cls, StringBuilder sb) {
        try {
            int i = 0;
            for (final Method method : cls.getDeclaredMethods()) {
                String name = method.getName();
                boolean contains = name.toLowerCase(Locale.US).contains("bluetoothsco");
                boolean z = name.equals("setCommunicationDevice") || name.equals("addPreferredDeviceForStrategy") || name.equals("setPreferredDeviceForStrategy");
                if (contains || z) {
                    try {
                        XposedBridge.hookMethod(method, new XC_MethodHook() { // from class: com.dsh.aegiscore.SystemHooks.3
                            protected void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
                                try {
                                    SystemHooks.onScoOrRoute(methodHookParam, method.getName());
                                } catch (Throwable th) {
                                    SystemHooks.log(method.getName() + " 钩子异常: " + th);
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

    static void onScoOrRoute(XC_MethodHook.MethodHookParam methodHookParam, String str) {
        try {
            Cfg.maybeReload();
        } catch (Throwable unused) {
        }
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            return;
        }
        String pkg = pkgOf(Binder.getCallingUid());
        if (pkg == null || !matches(pkg)) {
            return;
        }
        Object arg = (methodHookParam.args == null || methodHookParam.args.length <= 0) ? null : methodHookParam.args[0];
        boolean isStart = str.toLowerCase(Locale.US).contains("start");
        if (str.equals("setBluetoothScoOn")) {
            isStart = (arg instanceof Boolean) && ((Boolean) arg).booleanValue();
        }
        if (arg != null && arg.getClass().getName().contains("AudioDeviceAttributes")) {
            if (!Cfg.blockCommDevice) {
                return;
            }
            int type = typeOf(arg);
            // 只拦经典蓝牙的 SCO(7)。LE Audio 的 BLE_HEADSET(26)/BLE_SPEAKER(27) 本来就是
            // 双向高清，拦了反而把好路堵死。
            if (type == 7) {
                cntDev++;
                bumpStats();
                log(str + " 拦住 " + pkg + " 的蓝牙通话设备请求 type=" + type);
                scoResult(methodHookParam, str);
            }
            return;
        }
        if (!isStart || !Cfg.blockSco) {
            return;
        }
        cntSco++;
        bumpStats();
        log(str + " 拦住 " + pkg + " 的 SCO 请求");
        scoResult(methodHookParam, str);
    }

    /** AudioDeviceAttributes 的设备类型：先走公开 getType()，再退字段名（不同 ROM 字段名不一样）。 */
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

    static void scoResult(XC_MethodHook.MethodHookParam methodHookParam, String str) {
        try {
            Class<?> returnType = ((Method) methodHookParam.method).getReturnType();
            if (returnType == Boolean.TYPE || returnType == Boolean.class) {
                // 设备类的方法要「假装成功」：返回 false 会让 App 以为自己没占到耳机，
                // 转去外放/听筒；返回 true 它就安分地用系统给的路由（也就是 A2DP 媒体路）。
                boolean z = str.contains("Device") || str.contains("device");
                methodHookParam.setResult(Boolean.valueOf(z));
            } else if (returnType == Void.TYPE) {
                methodHookParam.setResult((Object) null);
            } else {
                log(str + " 返回 " + returnType.getSimpleName() + "，不拦（免得空值崩宿主）");
            }
        } catch (Throwable th) {
            log("scoResult 异常: " + th);
        }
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
        try {
            final Handler handler = new Handler(Looper.getMainLooper());
            handler.postDelayed(new Runnable() { // from class: com.dsh.aegiscore.SystemHooks.4
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        SystemHooks.tick();
                    } catch (Throwable th) {
                        SystemHooks.log("看门狗异常: " + th);
                    }
                    handler.postDelayed(this, SystemHooks.nextDelay());
                }
            }, 3000L);
            log("看门狗已启动");
        } catch (Throwable th) {
            log("看门狗起不来: " + th);
        }
    }

    static long nextDelay() {
        // 开关关掉时要靠 20 秒窗口把通话模式拉回来，必须保持 3 秒；
        // 开关开着时只有 120 秒兜底，空闲就放到 5 秒，刚拦截过才加密到 1.5 秒
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            return 3000L;
        }
        long since = sLastOursReq > 0 ? SystemClock.uptimeMillis() - sLastOursReq : Long.MAX_VALUE / 2;
        return since <= 130000 ? 1500L : 5000L;
    }

    static void tick() {
        Object obj = sService;
        if (obj == null) {
            return;
        }
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            int intField = XposedHelpersCompat.getIntField(obj, "mMode", 0);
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
                XposedHelpersCompat.callMethod(obj, "setMode", 0, "android");
            } catch (Throwable th) {
                log("主动松开失败: " + th);
            }
            writeStats();
            return;
        }
        sPulledOff = false;
        if (SystemClock.uptimeMillis() - sLastOursReq <= 120000 && XposedHelpersCompat.getIntField(obj, "mMode", 0) == MODE_IN_COMMUNICATION) {
            sRestored++;
            log("看门狗: 通话模式又回来了，拉回普通 (第 " + sRestored + " 次)");
            try {
                XposedHelpersCompat.callMethod(obj, "setMode", 0, "android");
            } catch (Throwable th2) {
                log("看门狗拉回失败: " + th2);
            }
            sLastOursReq = 0L;
        }
    }

    static void mark(String str) {
        log(str);
        final String str2 = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + str;
        synchronized (SystemHooks.class) {
            if (!sMarking) {
                sMarking = true;
                new Thread(new Runnable() { // from class: com.dsh.aegiscore.SystemHooks.5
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
            Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class).invoke(null, "sys.aegiscore.sys", str2);
        } catch (Throwable th) {
            log("属性通道也没成: " + cause(th));
        }
    }

    static void bumpStats() {
        long uptimeMillis = SystemClock.uptimeMillis();
        if (uptimeMillis - sLastStats < 4000) {
            return;
        }
        sLastStats = uptimeMillis;
        writeStats();
    }

    static void writeStats() {
        try {
            File file = new File("/data/misc/aegiscore");
            if (!file.exists()) {
                file.mkdirs();
            }
            String str = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " 拦SCO=" + cntSco + " 拦设备=" + cntDev + " 拉回=" + cntPull + "\n";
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
        try {
            Cfg.maybeReload();
        } catch (Throwable unused) {
        }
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
                    str = pkgOf(Binder.getCallingUid());
                } catch (Throwable unused2) {
                }
            }
            boolean matches = matches(str);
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

    static volatile long sLogWrites;

    static void log(String str) {
        try {
            XposedBridge.log("[HDAudio-SYS] " + str);
        } catch (Throwable unused) {
        }
        // 系统层日志也落盘，否则日志页/诊断包看不到系统层到底动没动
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
                fw.write(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + " " + str + "\n");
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
