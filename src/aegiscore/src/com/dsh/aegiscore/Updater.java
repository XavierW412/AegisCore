package com.dsh.aegiscore;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;

/**
 * 版本检查：向固定地址要一份 version.json，跟自己的 versionCode 比。
 * <p>
 * version.json 格式：
 * {"versionCode":590,"versionName":"5.9","url":"https://...","notes":"改了什么"}
 * <p>
 * 只在 Wi-Fi/移动网都试一次，4 秒超时，失败就当没有新版本（不打扰用户）。
 */
public final class Updater {

    /** 默认检查地址；配置里的 update_url 可以覆盖它 */
    public static final String URL_DEFAULT = "http://121.40.161.18:3389/aegiscore/version.json";
    private static final String KEY_URL = "update_url";
    private static final String KEY_LAST = "update_check";
    private static final long GAP_MS = 60L * 1000L;

    private static volatile boolean sRunning = false;
    private static volatile boolean sMigrated = false;

    public interface Cb {
        void onResult(JSONObject info, String error, boolean forced);
    }

    public static int ownVersionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) {
                return (int) pi.getLongVersionCode();
            }
            return pi.versionCode;
        } catch (Throwable th) {
            return 0;
        }
    }

    public static String checkUrl() {
        try {
            String u = Cfg.current().get(KEY_URL);
            if (u != null) {
                u = u.trim();
                // 老版本把 8266 写进了配置文件，那个端口没开，直接迁到新地址并改回去
                if (u.length() > 0 && !u.contains(":8266/")) {
                    return u;
                }
                if (u.length() > 0 && !sMigrated) {
                    sMigrated = true;
                    try {
                        java.util.HashMap<String, String> m = new java.util.HashMap<>();
                        m.put(KEY_URL, URL_DEFAULT);
                        Cfg.save(m);
                    } catch (Throwable unused2) {
                    }
                }
            }
        } catch (Throwable unused) {
        }
        return URL_DEFAULT;
    }

    @SuppressWarnings("unused")
    public static void check(final Context ctx, final boolean force, final Cb cb) {
        if (sRunning) {
            return;
        }
        if (!force) {
            long last = 0L;
            try {
                String v = Cfg.current().get(KEY_LAST);
                last = v == null ? 0L : Long.parseLong(v.trim());
            } catch (Throwable unused) {
            }
            if (System.currentTimeMillis() - last < GAP_MS) {
                return;
            }
        }
        sRunning = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    doCheck(force, cb);
                } finally {
                    sRunning = false;
                }
            }
        }, "aegis-update").start();
    }

    private static void doCheck(final boolean force, final Cb cb) {
        JSONObject info = null;
        String err = null;
        HttpURLConnection conn = null;
        try {
            URL url = new URL(checkUrl());
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "AegisCore/" + DiagReport.VERSION);
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            InputStream in = conn.getInputStream();
            try {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 262144) {
                        throw new IllegalStateException("version.json 太大");
                    }
                }
                info = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            } finally {
                try {
                    in.close();
                } catch (Throwable unused) {
                }
            }
        } catch (Throwable th) {
            err = th.toString();
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable unused) {
                }
            }
        }
        if (info != null) {
            try {
                HashMap<String, String> map = new HashMap<>();
                map.put(KEY_LAST, String.valueOf(System.currentTimeMillis()));
                Cfg.save(map);
            } catch (Throwable unused) {
            }
        }
        final JSONObject fi = info;
        final String fe = err;
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                if (cb != null) {
                    cb.onResult(fi, fe, force);
                }
            }
        });
    }

    private Updater() {
    }
}
