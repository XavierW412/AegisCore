package com.dsh.aegiscore;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 日志三路兜底：
 *  ① XposedBridge.log（LSPosed 日志里一定看得到）
 *  ② 直接写 /sdcard/Download/DSH-Go/aegiscore.log（微信自己有文件权限时）
 *  ③ 微信写不了就通过 ContentProvider 转交给本模块自己的 App 去写
 */
public final class HLog {

    public static final String TAG = "[HDAudio] ";
    static final Uri SINK_URI = Uri.parse("content://com.dsh.aegiscore.logsink");

    private static final SimpleDateFormat FMT = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static final Map<String, Long> THROTTLE = new HashMap<String, Long>();
    private static long sLastBridge;
    private static long sLastDirectTry;
    private static final StringBuilder BUF = new StringBuilder();
    private static boolean sDirectDead;

    private HLog() {
    }

    public static void d(String msg) {
        String line = now() + " " + msg;
        try {
            de.robv.android.xposed.XposedBridge.log(TAG + msg);
        } catch (Throwable ignored) {
            // 自检 App 进程（未被注入时）没有 Xposed API
        }
        String key = msg.length() > 48 ? msg.substring(0, 48) : msg;
        if (!throttle(key)) {
            return; // 被节流
        }
        HookState.event(line);
        if (Cfg.logToFile) {
            StateFile.persist(false);
        }
        if (Cfg.logToFile) {
            route(line);
        }
    }

    static void route(String line) {
        if (!sDirectDead && Sink.append(line)) {
            return;
        }
        if (sDirectDead) {
            long now = System.currentTimeMillis();
            if (now - sLastDirectTry > 60000) {
                sLastDirectTry = now;
                if (Sink.append(line)) {
                    sDirectDead = false;
                    return;
                }
            }
        } else {
            sDirectDead = true;
            sLastDirectTry = System.currentTimeMillis();
        }
        bridge(line);
    }

    /** 直写失败时先攒着，每 120ms 一次性交给本 App 落盘（不再一秒丢一条） */
    private static void bridge(String line) {
        synchronized (BUF) {
            if (BUF.length() < 60000) {
                BUF.append(line).append('\n');
            }
        }
        long now = System.currentTimeMillis();
        if (now - sLastBridge < 120) {
            return;
        }
        sLastBridge = now;
        flushBridge();
    }

    static void flushBridge() {
        String chunk;
        synchronized (BUF) {
            if (BUF.length() == 0) {
                return;
            }
            chunk = BUF.toString();
            BUF.setLength(0);
        }
        try {
            Object app = XposedHelpersCompat.currentApplication();
            if (!(app instanceof Context)) {
                retryBridge(chunk);
                return;
            }
            Bundle b = new Bundle();
            b.putString("lines", chunk);
            Bundle r = ((Context) app).getContentResolver().call(SINK_URI, "lines", null, b);
            if (r == null || !r.getBoolean("ok", false)) {
                retryBridge(chunk);
            }
        } catch (Throwable t) {
            retryBridge(chunk);
        }
    }

    private static void retryBridge(String chunk) {
        synchronized (BUF) {
            if (BUF.length() + chunk.length() < 200000) {
                BUF.append(chunk);
            }
        }
    }

    static String now() {
        try {
            return FMT.format(new Date());
        } catch (Throwable t) {
            return "?";
        }
    }

    /** 同一条日志 200ms 内只留一次，防止通话时刷屏 */
    static boolean throttle(String key) {
        long now = System.currentTimeMillis();
        Long last = THROTTLE.get(key);
        if (last != null && now - last < 200) {
            return false;
        }
        if (THROTTLE.size() > 200) {
            THROTTLE.clear();
        }
        THROTTLE.put(key, now);
        return true;
    }
}
