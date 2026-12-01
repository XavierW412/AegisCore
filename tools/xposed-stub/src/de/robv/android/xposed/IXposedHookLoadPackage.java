package de.robv.android.xposed;

import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Xposed API 桩（编译用）：包加载回调。
 * 真机由 Xposed 框架提供，签名要与官方 api-82.jar 兼容。
 */
public interface IXposedHookLoadPackage {
    void handleLoadPackage(XC_LoadPackage.LoadPackageParam loadPackageParam);
}
