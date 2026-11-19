package com.dsh.hdaudio;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 模块入口。只在微信 / QQ / 自己的自检 App 里加载。
 */
public class HookMain implements IXposedHookLoadPackage {

    static final String[] PKGS = {
            "com.tencent.mm",        // 微信
            "com.tencent.mobileqq",  // QQ
            "com.tencent.tim",       // TIM
            "com.dsh.hdaudio"        // 自己的自检界面（用来确认钩子真的装上了）
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if ("android".equals(lp.packageName)) {
            // system_server：在 AudioService 那一层兜底（分身、native 都盖得住）
            try {
                XposedBridge.log("[HDAudio-SYS] attach system_server");
                String r = SystemHooks.install(lp);
                XposedBridge.log("[HDAudio-SYS] install: " + r);
            } catch (Throwable t) {
                XposedBridge.log("[HDAudio-SYS] 初始化失败: " + t);
            }
            return;
        }
        if (!isTarget(lp.packageName)) {
            return;
        }
        try {
            HookState.attached = true;
            HookState.processName = lp.processName;
            HookState.uid = android.os.Process.myUid();
            Cfg.maybeReload();
            HLog.d("====== attach " + lp.packageName + " proc=" + lp.processName
                    + " cfg=" + Cfg.dump() + " ======");
            HLog.d("环境: " + envInfo(lp.packageName));
            String report = AudioHooks.install(lp);
            HLog.d("====== " + report + " ======");
            heartbeat();
        } catch (Throwable t) {
            HLog.d("初始化失败: " + t);
        }
    }

    /** 系统版本 + 宿主 App 版本（主人问过微信/QQ 版本，这里每次注入都记一条） */
    static String envInfo(String pkg) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("Android ").append(android.os.Build.VERSION.RELEASE)
                    .append("(API ").append(android.os.Build.VERSION.SDK_INT).append(") ")
                    .append(android.os.Build.MODEL).append(' ')
                    .append(android.os.Build.DISPLAY);
        } catch (Throwable t) {
            sb.append("系统版本读取失败");
        }
        try {
            Object app = XposedHelpersCompat.currentApplication();
            if (app instanceof android.content.Context) {
                android.content.pm.PackageInfo pi = ((android.content.Context) app)
                        .getPackageManager().getPackageInfo(pkg, 0);
                sb.append(" | ").append(pkg).append(' ').append(pi.versionName)
                        .append('(').append(pi.versionCode).append(')')
                        .append(" 更新于 ").append(new java.text.SimpleDateFormat(
                                "yyyy-MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date(pi.lastUpdateTime)));
            }
        } catch (Throwable t) {
            sb.append(" | ").append(pkg).append(" 版本读取失败: ").append(t.getClass().getSimpleName());
        }
        return sb.toString();
    }

    /** 每 3 秒刷一次状态文件，自检界面才能知道模块还活着 */
    static void heartbeat() {
        try {
            final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        StateFile.persist(true);
                    } catch (Throwable ignored) {
                    }
                    h.postDelayed(this, 3000);
                }
            }, 3000);
        } catch (Throwable t) {
            HLog.d("心跳起不来: " + t);
        }
    }

    static boolean isTarget(String pkg) {
        for (String p : PKGS) {
            if (p.equals(pkg)) {
                return true;
            }
        }
        return false;
    }
}
