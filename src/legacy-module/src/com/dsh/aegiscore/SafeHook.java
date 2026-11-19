package com.dsh.aegiscore;

import de.robv.android.xposed.XC_MethodHook;

/**
 * 所有钩子的底座：任何异常都在这里被吃掉并记一笔，
 * 绝不让模块自己的 bug 把微信/QQ 弄崩。
 */
public abstract class SafeHook extends XC_MethodHook {

    @Override
    protected final void beforeHookedMethod(MethodHookParam param) {
        try {
            Cfg.maybeReload();
            before(param);
        } catch (Throwable t) {
            HookState.hookErrors++;
            HLog.d("钩子异常(before) " + param.method.getName() + ": " + t);
        }
    }

    @Override
    protected final void afterHookedMethod(MethodHookParam param) {
        try {
            Cfg.maybeReload();
            after(param);
        } catch (Throwable t) {
            HookState.hookErrors++;
            HLog.d("钩子异常(after) " + param.method.getName() + ": " + t);
        }
    }

    protected void before(MethodHookParam param) throws Throwable {
    }

    protected void after(MethodHookParam param) throws Throwable {
    }
}
