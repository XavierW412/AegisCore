package com.dsh.aegiscore;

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

    static final int MODE_IN_COMMUNICATION = 3;
    static final int MODE_NORMAL = 0;

    public static String install(XC_LoadPackage.LoadPackageParam lp) {
        StringBuilder sb = new StringBuilder();
        try {
            Class<?> as = Class.forName("android.media.AudioService", false, lp.classLoader);
            int n = XposedBridge.hookAllMethods(as, "setMode", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        onSetMode(p);
                    } catch (Throwable t) {
                        log("setMode 钩子异常: " + t);
                    }
                }
            }).size();
            sb.append("AudioService.setMode x").append(n);
        } catch (Throwable t) {
            sb.append("AudioService.setMode 失败: ").append(t);
        }
        log("系统钩子: " + sb);
        return sb.toString();
    }

    static void onSetMode(XC_MethodHook.MethodHookParam p) {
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
        }
    }

    static boolean matches(String pkg) {
        String base = pkg;
        int c = base.indexOf(':');
        if (c > 0) {
            base = base.substring(0, c);
        }
        for (String p : PKGS) {
            if (p.equals(pkg) || p.equals(base)) {
                return true;
            }
        }
        return false;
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
