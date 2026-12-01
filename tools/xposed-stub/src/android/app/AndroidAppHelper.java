package android.app;

/**
 * Xposed API 桩（编译用）：Xposed 放在 android.app 包下的那个小工具类。
 * 真机由 Xposed 框架提供（api-82.jar 里的 android.app.AndroidAppHelper），
 * 这里只为让 javac 过编译，不会被打进 APK。
 */
public final class AndroidAppHelper {
    private AndroidAppHelper() {
    }

    public static Application currentApplication() {
        return null;
    }
}
