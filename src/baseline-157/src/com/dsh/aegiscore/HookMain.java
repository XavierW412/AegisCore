package com.dsh.aegiscore;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/* loaded from: classes.dex */
public class HookMain implements IXposedHookLoadPackage {
    static final String[] PKGS = {"com.dsh.aegiscore", "com.tencent.mm", "com.tencent.mobileqq", "com.tencent.tim", "com.ss.android.ugc.aweme", "com.ss.android.ugc.aweme.lite", "com.smile.gifmaker", "com.kuaishou.nebula"};

    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam loadPackageParam) {
        if ("android".equals(loadPackageParam.packageName)) {
            try {
                XposedBridge.log("[HDAudio-SYS] attach system_server");
                XposedBridge.log("[HDAudio-SYS] install: " + SystemHooks.install(loadPackageParam));
                return;
            } catch (Throwable th) {
                XposedBridge.log("[HDAudio-SYS] 初始化失败: " + th);
                return;
            }
        }
        if (isTarget(loadPackageParam.packageName)) {
            try {
                if ("com.dsh.aegiscore".equals(loadPackageParam.packageName)) {
                    Object ca = XposedHelpersCompat.currentApplication();
                    if (ca instanceof Context) {
                        try {
                            Integrity.check((Context) ca);
                        } catch (Throwable unused) {
                        }
                    }
                }
                HookState.attached = true;
                HookState.processName = loadPackageParam.processName;
                HookState.uid = Process.myUid();
                Cfg.maybeReload();
                HLog.d("====== attach " + loadPackageParam.packageName + " proc=" + loadPackageParam.processName + " cfg=" + Cfg.dump() + " ======");
                StringBuilder sb = new StringBuilder("环境: ");
                sb.append(envInfo(loadPackageParam.packageName));
                HLog.d(sb.toString());
                HLog.d("====== " + AudioHooks.install(loadPackageParam) + " ======");
                heartbeat();
            } catch (Throwable th2) {
                HLog.d("初始化失败: " + th2);
            }
        }
    }

    static String envInfo(String str) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("Android ");
            sb.append(Build.VERSION.RELEASE);
            sb.append("(API ");
            sb.append(Build.VERSION.SDK_INT);
            sb.append(") ");
            sb.append(Build.MODEL);
            sb.append(' ');
            sb.append(Build.DISPLAY);
        } catch (Throwable unused) {
            sb.append("系统版本读取失败");
        }
        try {
            Object currentApplication = XposedHelpersCompat.currentApplication();
            if (currentApplication instanceof Context) {
                PackageInfo packageInfo = ((Context) currentApplication).getPackageManager().getPackageInfo(str, 0);
                sb.append(" | ");
                sb.append(str);
                sb.append(' ');
                sb.append(packageInfo.versionName);
                sb.append('(');
                sb.append(packageInfo.versionCode);
                sb.append(')');
                sb.append(" 更新于 ");
                sb.append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(packageInfo.lastUpdateTime)));
            }
        } catch (Throwable th) {
            sb.append(" | ");
            sb.append(str);
            sb.append(" 版本读取失败: ");
            sb.append(th.getClass().getSimpleName());
        }
        return sb.toString();
    }

    static void heartbeat() {
        try {
            final Handler handler = new Handler(Looper.getMainLooper());
            handler.postDelayed(new Runnable() { // from class: com.dsh.aegiscore.HookMain.1
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        StateFile.persist(true);
                    } catch (Throwable unused) {
                    }
                    handler.postDelayed(this, 5000L);
                }
            }, 5000L);
        } catch (Throwable th) {
            HLog.d("心跳起不来: " + th);
        }
    }

    static boolean isTarget(String str) {
        // 关键：先把配置读进来再判。原来 maybeReload 在 isTarget 之后才调，
        // 于是「关掉某个 App」在进程刚 attach 的这一瞬间读到的还是默认值（全开），
        // 钩子照样装上去；要等几秒后配置重载、SafeHook 闸门才把它拦住。
        // 放在这里，attach 时就按用户真正关掉的名单决定注入不注入。
        Cfg.maybeReload();
        for (String str2 : PKGS) {
            if (str2.equals(str)) {
                if ("com.dsh.aegiscore".equals(str2)) {
                    return true;
                }
                return Cfg.appEnabled(str2);
            }
        }
        return false;
    }
}
