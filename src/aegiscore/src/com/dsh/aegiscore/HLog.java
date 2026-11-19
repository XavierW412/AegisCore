package com.dsh.aegiscore;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import de.robv.android.xposed.XposedBridge;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
            // 「音量」也要留：以前关掉详细日志后，音量被谁改的完全查不到
            return str.contains("拦") || str.contains("attach") || str.contains("钩子") || str.contains("cfg") || str.contains("看门狗") || str.contains("系统钩子") || str.contains("异常") || str.contains("失败") || str.contains("音量");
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

    /** 待写盘的日志行：以前每打一行就 open/write/close 一次文件，
     *  在 system_server 热路径上（每次 SCO 请求、每次音量键）都是实打实的卡顿来源。
     *  现在先进内存队列，由后台线程每 250ms 批量落盘一次。 */
    private static final java.util.ArrayDeque<String> QUEUE = new java.util.ArrayDeque<String>();
    private static final int QUEUE_MAX = 400;
    private static volatile boolean sFlusherAlive;

    static void route(String str) {
        synchronized (QUEUE) {
            if (QUEUE.size() >= QUEUE_MAX) {
                QUEUE.pollFirst();
            }
            QUEUE.addLast(str);
        }
        if (!sFlusherAlive && !startFlusher()) {
            // 线程起不来就同步写掉，别把日志憋在内存里
            flushQueue();
        }
    }

    private static boolean startFlusher() {
        synchronized (QUEUE) {
            if (sFlusherAlive) {
                return true;
            }
            sFlusherAlive = true;
        }
        try {
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            Thread.sleep(250L);
                        } catch (Throwable unused) {
                        }
                        flushQueue();
                    }
                }
            }, "aegis-log");
            t.setDaemon(true);
            t.start();
        } catch (Throwable th) {
            sFlusherAlive = false;
            return false;
        }
        return true;
    }

    static void flushQueue() {
        StringBuilder sb = new StringBuilder(4096);
        synchronized (QUEUE) {
            int n = 0;
            while (!QUEUE.isEmpty() && n < 200) {
                String line = QUEUE.pollFirst();
                if (line != null) {
                    sb.append(line).append('\n');
                }
                n++;
            }
        }
        if (sb.length() == 0) {
            return;
        }
        String all = sb.toString();
        if (Sink.appendBatch(all)) {
            sDirectDead = false;
        } else {
            sDirectDead = true;
            bridge(all);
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
