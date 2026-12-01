package de.robv.android.xposed;

import java.lang.reflect.Member;
import java.util.Set;

/**
 * Xposed API 桩（编译用）。
 *
 * 真机上这些类由 LSPosed / Xposed 框架在 app_process 里提供，
 * 本 jar 只参与 javac 编译，不会被打进 APK（d8 用 --classpath 引它，不进 dex）。
 *
 * 官方 xposed api-82.jar 没进这个公开仓库，所以这里按模块实际用到的
 * 那几个方法手写一份最小实现，保证 `src/aegiscore` 能独立编译。
 */
public final class XposedBridge {
    private XposedBridge() {
    }

    public static void log(String text) {
    }

    public static void log(Throwable throwable) {
    }

    /** 钩一个具体方法（模块里传的是 java.lang.reflect.Method）。 */
    public static Object hookMethod(Member hookMethod, XC_MethodHook callback) {
        return null;
    }

    public static Object hookMethod(Class<?> clazz, String methodName, XC_MethodHook callback) {
        return null;
    }

    public static Object hookMethod(Class<?> clazz, String methodName, Class<?>[] parameterTypes, XC_MethodHook callback) {
        return null;
    }

    public static Set<?> hookAllMethods(Class<?> hookClass, String methodName, XC_MethodHook callback) {
        return null;
    }

    public static Set<?> hookAllConstructors(Class<?> hookClass, XC_MethodHook callback) {
        return null;
    }
}
