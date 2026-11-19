package com.dsh.aegiscore;

import android.app.Application;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.Thread;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/* loaded from: classes.dex */
public class HdApp extends Application {
    public static final String MARK = "hdaudio_app_mark.txt";

    @Override // android.app.Application
    public void onCreate() {
        super.onCreate();
        mark("Application.onCreate");
        // 加固自检：签名指纹 + classes.dex 摘要（fail-open，只记录，不拦宿主）
        try {
            Integrity.check(this);
        } catch (Throwable unused) {
        }
        // 系统层（system_server，uid 1000）读不到 /sdcard，只能读 /data/misc 的镜像；
        // App 每次起来补一次，免得上一次改的配置系统层看不到
        try {
            new Thread(new Runnable() { // from class: com.dsh.aegiscore.HdApp.9
                @Override // java.lang.Runnable
                public void run() {
                    try {
                        SetupRunner.mirrorConf();
                    } catch (Throwable unused) {
                    }
                }
            }, "aegiscore-mirror").start();
        } catch (Throwable unused) {
        }
        final Thread.UncaughtExceptionHandler defaultUncaughtExceptionHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() { // from class: com.dsh.aegiscore.HdApp.1
            @Override // java.lang.Thread.UncaughtExceptionHandler
            public void uncaughtException(Thread thread, Throwable th) {
                try {
                    StringBuilder sb = new StringBuilder("time=");
                    sb.append(HdApp.now());
                    sb.append("\nthread=");
                    sb.append(thread.getName());
                    sb.append('\n');
                    StringWriter stringWriter = new StringWriter();
                    PrintWriter printWriter = new PrintWriter(stringWriter);
                    th.printStackTrace(printWriter);
                    printWriter.flush();
                    sb.append(stringWriter.toString());
                    Sink.write("aegiscore_crash.txt", sb.toString());
                    HdApp.mark("CRASH: " + th);
                } catch (Throwable unused) {
                }
                Thread.UncaughtExceptionHandler uncaughtExceptionHandler = defaultUncaughtExceptionHandler;
                if (uncaughtExceptionHandler != null) {
                    uncaughtExceptionHandler.uncaughtException(thread, th);
                }
            }
        });
    }

    public static String now() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
    }

    public static void mark(String str) {
        try {
            String dir = Sink.dir();
            if (dir == null) {
                return;
            }
            Sink.appendTo(dir + "/" + MARK, now() + " " + str);
        } catch (Throwable unused) {
        }
    }

}
