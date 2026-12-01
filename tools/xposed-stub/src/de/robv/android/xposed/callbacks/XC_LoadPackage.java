package de.robv.android.xposed.callbacks;

import android.content.pm.ApplicationInfo;

/**
 * Xposed API 桩（编译用）：被加载的包信息。
 * 真机由 Xposed 框架提供，签名要与官方 api-82.jar 兼容。
 */
public class XC_LoadPackage {

    public String packageName;
    public String processName;
    public ClassLoader classLoader;
    public ApplicationInfo appInfo;
    public boolean isFirstApplication;

    public static class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public ApplicationInfo appInfo;
        public boolean isFirstApplication;
    }
}
