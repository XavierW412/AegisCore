package de.robv.android.xposed;

/**
 * Xposed API 桩（编译用）：反射工具。
 * 真机由 Xposed 框架提供，签名要与官方 api-82.jar 兼容。
 */
public final class XposedHelpers {
    private XposedHelpers() {
    }

    public static Class<?> findClass(String className, ClassLoader classLoader) {
        return null;
    }

    public static Class<?> findClassIfExists(String className, ClassLoader classLoader) {
        return null;
    }

    public static Object callMethod(Object obj, String methodName, Object... args) {
        return null;
    }

    public static Object callStaticMethod(Class<?> clazz, String methodName, Object... args) {
        return null;
    }

    public static int getIntField(Object obj, String fieldName) {
        return 0;
    }

    public static Object getObjectField(Object obj, String fieldName) {
        return null;
    }

    public static void setIntField(Object obj, String fieldName, int value) {
    }

    public static void setObjectField(Object obj, String fieldName, Object value) {
    }
}
