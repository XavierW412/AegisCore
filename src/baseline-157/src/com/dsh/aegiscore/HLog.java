package com.dsh.aegiscore;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import de.robv.android.xposed.XposedBridge;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/* loaded from: classes.dex */
public final class HLog {
    public static final String TAG = "[HDAudio] ";
    private static boolean sDirectDead;
    private static long sLastBridge;
    private static long sLastDirectTry;
    static final Uri SINK_URI = Uri.parse("content://" + LogSinkProvider.AUTHORITY);
    private static final SimpleDateFormat FMT = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static final Map<String, Long> THROTTLE = new ConcurrentHashMap<String, Long>();
    private static final StringBuilder BUF = new StringBuilder();

    private HLog() {
    }

    static boolean key(String str) {
        if (str == null) {
            return false;
        }
        if (!Cfg.verbose) {
            return str.contains("拦") || str.contains("attach") || str.contains("钩子") || str.contains("cfg") || str.contains("看门狗") || str.contains("系统钩子") || str.contains("异常") || str.contains("失败");
        }
        return true;
    }

    public static void d(String str) {
        if (!key(str)) {
            return;
        }
        // 先节流再格式化时间：被吃掉的行以前也会跑一遍 SimpleDateFormat（带锁，多线程还会抢）
        if (!throttle(str)) {
            return;
        }
        String str2 = now() + " " + str;
        try {
            XposedBridge.log(TAG + str);
        } catch (Throwable unused) {
        }
        HookState.event(str2);
        if (Cfg.logToFile) {
            StateFile.persist(false);
            route(str2);
        }
    }

    static void route(String str) {
        if (sDirectDead || !Sink.append(str)) {
            if (sDirectDead) {
                long currentTimeMillis = System.currentTimeMillis();
                if (currentTimeMillis - sLastDirectTry > 60000) {
                    sLastDirectTry = currentTimeMillis;
                    if (Sink.append(str)) {
                        sDirectDead = false;
                        return;
                    }
                }
            } else {
                sDirectDead = true;
                sLastDirectTry = System.currentTimeMillis();
            }
            bridge(str);
        }
    }

    private static void bridge(String str) {
        StringBuilder sb = BUF;
        synchronized (sb) {
            if (sb.length() < 60000) {
                sb.append(str);
                sb.append('\n');
            }
        }
        long currentTimeMillis = System.currentTimeMillis();
        if (currentTimeMillis - sLastBridge < 120) {
            return;
        }
        sLastBridge = currentTimeMillis;
        flushBridge();
    }

    static void flushBridge() {
        String chunk = "";
        StringBuilder sb = BUF;
        synchronized (sb) {
            if (sb.length() == 0) {
                return;
            }
            chunk = sb.toString();
            sb.setLength(0);
        }
        try {
            Object currentApplication = XposedHelpersCompat.currentApplication();
            if (!(currentApplication instanceof Context)) {
                retryBridge(chunk);
                return;
            }
            Bundle bundle = new Bundle();
            bundle.putString("lines", chunk);
            Bundle call = ((Context) currentApplication).getContentResolver().call(SINK_URI, "lines", (String) null, bundle);
            if (call == null || !call.getBoolean("ok", false)) {
                retryBridge(chunk);
            }
        } catch (Throwable unused) {
            retryBridge(chunk);
        }
    }

    private static void retryBridge(String str) {
        StringBuilder sb = BUF;
        synchronized (sb) {
            if (sb.length() + str.length() < 200000) {
                sb.append(str);
            }
        }
    }

    static String now() {
        try {
            synchronized (FMT) {
                return FMT.format(new Date());
            }
        } catch (Throwable unused) {
            return "?";
        }
    }

    static boolean throttle(String str) {
        long currentTimeMillis = System.currentTimeMillis();
        String key = norm(str);
        Map<String, Long> map = THROTTLE;
        Long l = map.get(key);
        if (l != null && currentTimeMillis - l.longValue() < 200) {
            return false;
        }
        if (map.size() > 200) {
            map.clear();
        }
        map.put(key, Long.valueOf(currentTimeMillis));
        return true;
    }

    /** 同一类日志里的数字每次都不同（设备号、计数、耗时），整条消息当 key 等于没节流。 */
    private static String norm(String str) {
        if (str == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < str.length() && sb.length() < 64; i++) {
            char c = str.charAt(i);
            sb.append(Character.isDigit(c) ? '#' : c);
        }
        return sb.toString();
    }
}
