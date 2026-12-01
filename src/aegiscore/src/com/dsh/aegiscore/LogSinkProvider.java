package com.dsh.aegiscore;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

public class LogSinkProvider extends ContentProvider {
    public static final String AUTHORITY = "com.dsh.aegiscore.logsink";

    @Override // android.content.ContentProvider
    public int delete(Uri uri, String str, String[] strArr) {
        return 0;
    }

    @Override // android.content.ContentProvider
    public String getType(Uri uri) {
        return null;
    }

    @Override // android.content.ContentProvider
    public Uri insert(Uri uri, ContentValues contentValues) {
        return null;
    }

    @Override // android.content.ContentProvider
    public boolean onCreate() {
        return true;
    }

    @Override // android.content.ContentProvider
    public Cursor query(Uri uri, String[] strArr, String str, String[] strArr2, String str2) {
        return null;
    }

    @Override // android.content.ContentProvider
    public int update(Uri uri, ContentValues contentValues, String str, String[] strArr) {
        return 0;
    }

    @Override // android.content.ContentProvider
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle ret = new Bundle();
        if ("conf".equals(method)) {
            // 配置只给本 App 与 system_server 读；别的 App 要配置就去读 /data/misc 的 644 镜像
            int uid = Binder.getCallingUid();
            if (uid != Process.myUid() && uid != 1000) {
                ret.putBoolean("ok", false);
                return ret;
            }
            String text = Sink.readConf();
            ret.putString("text", text);
            ret.putBoolean("ok", text != null);
            return ret;
        }
        if (!callerAllowed()) {
            // 日志口子只给本 App、system_server、以及被监听的 7 个 App
            // （微信/QQ 写不进 /sdcard，它们的日志正是靠这里转投递）
            ret.putBoolean("ok", false);
            return ret;
        }
        if ("append".equals(method) && extras != null) {
            String line = extras.getString("line");
            if (line != null) {
                ret.putBoolean("ok", Sink.append(line));
                return ret;
            }
        }
        if ("lines".equals(method) && extras != null) {
            String lines = extras.getString("lines");
            if (lines != null) {
                String[] arr = lines.split("\n");
                boolean ok = true;
                for (int i = 0; i < arr.length; i++) {
                    String ln = arr[i];
                    if (ln.length() > 0 && !Sink.append(ln)) {
                        ok = false;
                    }
                }
                ret.putBoolean("ok", ok);
                return ret;
            }
        }
        if ("sysmark".equals(method) && extras != null) {
            String line = extras.getString("line");
            if (line != null) {
                String dir = Sink.dir();
                boolean ok = dir != null && Sink.appendTo(dir + "/aegiscore_system_hook.txt", line + "\n");
                ret.putBoolean("ok", ok);
                return ret;
            }
        }
        ret.putBoolean("ok", false);
        return ret;
    }

    private boolean callerAllowed() {
        int uid = Binder.getCallingUid();
        if (uid == Process.myUid() || uid == 1000) {
            return true;
        }
        try {
            Context ctx = getContext();
            if (ctx == null) {
                return false;
            }
            PackageManager pm = ctx.getPackageManager();
            String[] pkgs = pm.getPackagesForUid(uid);
            if (pkgs == null || pkgs.length == 0) {
                // 查不到归属（极少见）：放行。宁可被灌日志，也别在真出问题时连日志都没有
                return pm.getNameForUid(uid) == null;
            }
            for (int i = 0; i < pkgs.length; i++) {
                if (isTarget(Cfg.base(pkgs[i]))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable th) {
            return true;
        }
    }

    private static boolean isTarget(String base) {
        if (base == null) {
            return false;
        }
        if (Cfg.SELF.equals(base)) {
            return true;
        }
        for (int i = 0; i < Cfg.BUILTIN_APPS.length; i++) {
            if (Cfg.BUILTIN_APPS[i].equals(base)) {
                return true;
            }
        }
        for (int i = 0; i < Cfg.EXTRA_APPS.length; i++) {
            if (Cfg.EXTRA_APPS[i][0].equals(base)) {
                return true;
            }
        }
        // 变体包名（腾讯会议旧包等）跟主包一视同仁
        for (String[] v : Cfg.VARIANT_APPS) {
            if (v[0].equals(base)) {
                return true;
            }
        }
        return false;
    }
}
