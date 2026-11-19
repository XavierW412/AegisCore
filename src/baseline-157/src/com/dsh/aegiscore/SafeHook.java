package com.dsh.aegiscore;

import de.robv.android.xposed.XC_MethodHook;

/* loaded from: classes.dex */
public abstract class SafeHook extends XC_MethodHook {
    protected void after(XC_MethodHook.MethodHookParam methodHookParam) throws Throwable {
    }

    protected void before(XC_MethodHook.MethodHookParam methodHookParam) throws Throwable {
    }

    private static String nameOf(XC_MethodHook.MethodHookParam methodHookParam) {
        try {
            if (methodHookParam != null && methodHookParam.method != null) {
                return methodHookParam.method.getName();
            }
        } catch (Throwable unused) {
        }
        return "?";
    }

    protected final void beforeHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
        try {
            Cfg.maybeReload();
            if (!Cfg.enabledHere()) {
                return;
            }
            before(methodHookParam);
        } catch (Throwable th) {
            try {
                HookState.hookErrors++;
                HLog.d("钩子异常(before) " + nameOf(methodHookParam) + ": " + th);
            } catch (Throwable unused) {
            }
        }
    }

    protected final void afterHookedMethod(XC_MethodHook.MethodHookParam methodHookParam) {
        try {
            Cfg.maybeReload();
            if (!Cfg.enabledHere()) {
                return;
            }
            after(methodHookParam);
        } catch (Throwable th) {
            try {
                HookState.hookErrors++;
                HLog.d("钩子异常(after) " + nameOf(methodHookParam) + ": " + th);
            } catch (Throwable unused) {
            }
        }
    }
}
