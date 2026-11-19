package com.dsh.aegiscore;

import android.app.Application;

/**
 * 应用入口：一进来就写一条“我开始跑了”的记号，并把崩溃抓到文件里。
 * 这样就算界面崩了，也能知道是死在哪一步。
 */
public class HdApp extends Application {

    public static final String MARK = "hdaudio_app_mark.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        mark("Application.onCreate");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread thread, Throwable e) {
                try {
                    StringBuilder sb = new StringBuilder();
                    sb.append("time=").append(now()).append('\n');
                    sb.append("thread=").append(thread.getName()).append('\n');
                    java.io.StringWriter sw = new java.io.StringWriter();
                    java.io.PrintWriter pw = new java.io.PrintWriter(sw);
                    e.printStackTrace(pw);
                    pw.flush();
                    sb.append(sw.toString());
                    Sink.write("aegiscore_crash.txt", sb.toString());
                    mark("CRASH: " + e);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(thread, e);
                }
            }
        });
    }

    public static String now() {
        return new java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
                .format(new java.util.Date());
    }

    /** 往记号文件里追加一行（出错也不管） */
    public static void mark(String what) {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                return;
            }
            Sink.appendTo(dir + "/" + MARK, now() + " " + what);
        } catch (Throwable ignored) {
        }
    }

    static String markPath() {
        return Sink.dir() + "/" + MARK;
    }
}
