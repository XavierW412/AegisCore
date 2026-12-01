package de.robv.android.xposed;

import java.lang.reflect.Member;

/**
 * Xposed API 桩（编译用）：钩子回调与参数对象。
 * 真机由 Xposed 框架提供，签名要与官方 api-82.jar 兼容。
 */
public abstract class XC_MethodHook {

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }

    public static class MethodHookParam {
        /** 被钩方法的this（实例方法才有）。 */
        public Object thisObject;
        /** 入参数组，可原地改写。 */
        public Object[] args;
        /** 被钩的方法。 */
        public Member method;

        public Object getResult() {
            return null;
        }

        public void setResult(Object result) {
        }

        public Throwable getThrowable() {
            return null;
        }

        public void setThrowable(Throwable throwable) {
        }

        public boolean isFirstResult() {
            return false;
        }
    }
}
