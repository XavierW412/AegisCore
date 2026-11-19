package com.dsh.hdaudio;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 系统框架（system_server）里的钩子。
 *
 * 为什么要这一层：应用进程里的钩子只能改「自己进程发起的请求」。
 * QQ/微信分身在另一个用户（u999）里，那个进程没被注入，
 * 它一句 setMode(通话模式) 就把整台手机切进通话路由，耳机就从 A2DP 掉到听筒。
 *
 * 所以在 AudioService 这一层按「是谁申请的」拦：只要是微信/QQ/TIM 要进通话模式，
 * 就改成普通模式。这样不管主号、分身、还是 native 发的，都盖得住。
 */
public final class SystemHooks {

    static final String[] PKGS = {"com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim",
            "com.tencent.mm:push", "com.tencent.mobileqq:video"};

    static volatile Object sService;
    static volatile long sLastOursReq;
    static volatile boolean sWatchdog;
    static volatile int sRestored;

    static final int MODE_IN_COMMUNICATION = 3;
    static final int MODE_NORMAL = 0;

    public static String install(XC_LoadPackage.LoadPackageParam lp) {
        StringBuilder sb = new StringBuilder();
        String[] classes = {
                "com.android.server.audio.AudioService",
                "android.media.AudioService"
        };
        for (String cn : classes) {
            Class<?> cls = null;
            try {
                cls = Class.forName(cn, false, lp.classLoader);
            } catch (Throwable t) {
                sb.append(cn).append(": 不存在; ");
                continue;
            }
            int n1 = 0;
            int n2 = 0;
            try {
                n1 = XposedBridge.hookAllMethods(cls, "setMode", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            onSetMode(p);
                        } catch (Throwable t) {
                            log("setMode 钩子异常: " + t);
                        }
                    }
                }).size();
            } catch (Throwable t) {
                sb.append(cn).append(".setMode 失败 ").append(t).append("; ");
            }
            try {
                n2 = XposedBridge.hookAllMethods(cls, "setModeInt", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            onSetMode(p);
                        } catch (Throwable t) {
                            log("setModeInt 钩子异常: " + t);
                        }
                    }
                }).size();
            } catch (Throwable t) {
                sb.append(cn).append(".setModeInt 失败 ").append(t).append("; ");
            }
            int n3 = hookScoAndRoute(cls, sb);
            sb.append(cn).append(": setMode x").append(n1).append(", setModeInt x").append(n2)
                    .append(", sco/route x").append(n3).append("; ");
        }
        mark("系统钩子: " + sb);
        return sb.toString();
    }

    /** 把 AudioService 里所有名字带 BluetoothSco / setCommunicationDevice 的方法都挂上 */
    static int hookScoAndRoute(Class<?> cls, StringBuilder sb) {
        int cnt = 0;
        java.lang.reflect.Method[] ms;
        try {
            ms = cls.getDeclaredMethods();
        } catch (Throwable t) {
            sb.append("枚举方法失败 ").append(t).append("; ");
            return 0;
        }
        for (final java.lang.reflect.Method m : ms) {
            String n = m.getName();
            boolean sco = n.toLowerCase(java.util.Locale.US).contains("bluetoothsco");
            boolean comm = n.equals("setCommunicationDevice") || n.equals("addPreferredDeviceForStrategy")
                    || n.equals("setPreferredDeviceForStrategy");
            if (!sco && !comm) {
                continue;
            }
            try {
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            onScoOrRoute(p, m.getName());
                        } catch (Throwable t) {
                            log(m.getName() + " 钩子异常: " + t);
                        }
                    }
                });
                cnt++;
            } catch (Throwable t) {
                sb.append(n).append(" 挂不上 ").append(t).append("; ");
            }
        }
        return cnt;
    }

    /** 拦掉 QQ/微信发起的 SCO 通话路由请求 */
    static void onScoOrRoute(XC_MethodHook.MethodHookParam p, String name) {
        try {
            Cfg.maybeReload();
        } catch (Throwable ignored) {
        }
        if (!Cfg.blockSco && !Cfg.blockCommDevice) {
            return;
        }
        int uid = android.os.Binder.getCallingUid();
        String pkg = pkgOf(uid);
        boolean ours = pkg != null && matches(pkg);
        if (!ours) {
            return;
        }
        Object a0 = (p.args != null && p.args.length > 0) ? p.args[0] : null;
        if (a0 instanceof Boolean && !((Boolean) a0)) {
            return; // 关掉的请求不用管
        }
        if (a0 != null && a0.getClass().getName().contains("AudioDeviceAttributes")) {
            int type = XposedHelpersCompat.getIntField(a0, "mInternalType", -1);
            if (type == 7 || type == 26 || type == 27) {
                log(name + " 拦住 " + pkg + " 的蓝牙通话设备请求 type=" + type);
                scoResult(p, name);
            }
            return;
        }
        log(name + " 拦住 " + pkg + " 的 SCO 请求");
        scoResult(p, name);
    }

    /**
     * 按返回类型给结果：布尔方法必须给 Boolean，
     * 给 null 会让调用方在 Parcel 里 NPE（QQ 分身就是这么闪退的）。
     */
    static void scoResult(XC_MethodHook.MethodHookParam p, String name) {
        try {
            java.lang.reflect.Method m = (java.lang.reflect.Method) p.method;
            Class<?> rt = m.getReturnType();
            if (rt == boolean.class || rt == Boolean.class) {
                p.setResult(Boolean.FALSE);
            } else if (rt == void.class) {
                p.setResult(null);
            } else {
                log(name + " 返回 " + rt.getSimpleName() + "，不拦（免得空值崩宿主）");
            }
        } catch (Throwable t) {
            log("scoResult 异常: " + t);
        }
    }

    /** uid -> 包名（system_server 里可以直接问 PackageManager） */
    static String pkgOf(int uid) {
        try {
            Object pm = XposedHelpersCompat.callStatic("android.app.AppGlobals", "getPackageManager");
            if (pm == null) {
                return null;
            }
            String[] pkgs = (String[]) pm.getClass().getMethod("getPackagesForUid", int.class).invoke(pm, uid);
            return (pkgs != null && pkgs.length > 0) ? pkgs[0] : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 看门狗：只要 QQ/微信最近申请过通话模式，就每 2 秒检查一次，被切走就拉回来 */
    static void startWatchdog() {
        if (sWatchdog) {
            return;
        }
        sWatchdog = true;
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        tick();
                    } catch (Throwable t) {
                        log("看门狗异常: " + t);
                    }
                    h.postDelayed(this, 2000);
                }
            }, 3000);
            log("看门狗已启动");
        } catch (Throwable t) {
            log("看门狗起不来: " + t);
        }
    }

    static void tick() {
        Object s = sService;
        if (s == null) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastOursReq > 120000L) {
            return;
        }
        int mode = XposedHelpersCompat.getIntField(s, "mMode", 0);
        if (mode != MODE_IN_COMMUNICATION) {
            return;
        }
        sRestored++;
        log("看门狗: 通话模式又回来了，拉回普通 (第 " + sRestored + " 次)");
        try {
            XposedHelpersCompat.callMethod(s, "setMode", MODE_NORMAL, "android");
        } catch (Throwable t) {
            log("看门狗拉回失败: " + t);
        }
    }

    /** 往 sdcard 写一行；system_server 通常没存储权限，写不进就只留 LSPosed 日志 */
    static void mark(String s) {
        log(s);
        String stamp = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date()) + " " + s;
        // 主通道：调 App 的 ContentProvider 落盘（不需要任何权限，最稳）
        try {
            Object at = Class.forName("android.app.ActivityThread")
                    .getMethod("currentActivityThread").invoke(null);
            Object ctx = at.getClass().getMethod("getSystemContext").invoke(at);
            Object cr = ctx.getClass().getMethod("getContentResolver").invoke(ctx);
            android.os.Bundle b = new android.os.Bundle();
            b.putString("line", stamp);
            cr.getClass().getMethod("call", android.net.Uri.class, String.class,
                    String.class, android.os.Bundle.class)
                    .invoke(cr, android.net.Uri.parse("content://com.dsh.hdaudio.logsink"),
                            "sysmark", null, b);
        } catch (Throwable t) {
            log("写 App 失败: " + t);
        }
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            sp.getMethod("set", String.class, String.class)
                    .invoke(null, "sys.hdaudio.sys", stamp);
        } catch (Throwable ignored) {
        }
    }

    static boolean matches(String pkg) {
        for (String p : HookMain.PKGS) {
            if (p.equals(pkg)) {
                return true;
            }
        }
        return false;
    }

    /** AudioService.setMode：把 QQ/微信 的通话模式改回普通，抢在系统切路由之前 */
    static void onSetMode(XC_MethodHook.MethodHookParam p) {
        try {
            Cfg.maybeReload();
        } catch (Throwable ignored) {
        }
        if (!Cfg.keepModeNormal && !Cfg.blockSco) {
            return;
        }
        if (p.args == null || p.args.length == 0) {
            return;
        }
        int modeIdx = -1;
        String pkg = null;
        for (int i = 0; i < p.args.length; i++) {
            Object a = p.args[i];
            if (a instanceof Integer && modeIdx < 0) {
                modeIdx = i;
            } else if (a instanceof String && pkg == null) {
                pkg = (String) a;
            }
        }
        if (modeIdx < 0) {
            return;
        }
        int mode = (Integer) p.args[modeIdx];
        if (mode != MODE_IN_COMMUNICATION) {
            return;
        }
        boolean ours = pkg != null && matches(pkg);
        log("setMode(" + mode + ") pkg=" + pkg + (ours ? " -> 改成 NORMAL" : ""));
        if (ours) {
            p.args[modeIdx] = MODE_NORMAL;
            sService = p.thisObject;
            sLastOursReq = android.os.SystemClock.uptimeMillis();
            startWatchdog();
        }
    }

    static void log(String s) {
        try {
            XposedBridge.log("[HDAudio-SYS] " + s);
        } catch (Throwable ignored) {
        }
    }

    static String brief(Method m) {
        return m.getName() + Arrays.toString(m.getParameterTypes());
    }
}
