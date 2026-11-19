package com.dsh.aegiscore;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;

/**
 * 真正往手机存储写日志的地方。
 * 微信进程和自检 App 进程都会用；哪个目录能写就固定在哪个。
 */
public final class Sink {

    public static final String LOG_NAME = "aegiscore.log";
    public static final String REPORT_NAME = "aegiscore_report.txt";
    public static final String CONF_NAME = "aegiscore.conf";
    public static final String STATE_NAME = "aegiscore_state.txt";

    static final String[] DIRS = {
            "/sdcard/Download/DSH-Go",
            "/storage/emulated/0/Download/DSH-Go",
            "/sdcard/Download"
    };

    static final long MAX_BYTES = 512 * 1024;

    private static String sPath;
    private static long sLastTry;

    private Sink() {
    }

    public static synchronized boolean append(String line) {
        long now = System.currentTimeMillis();
        if (sPath != null) {
            if (appendTo(sPath, line)) {
                return true;
            }
            sPath = null;
        }
        if (sPath == null && now - sLastTry < 15000) {
            return false;
        }
        sLastTry = now;
        for (String dir : DIRS) {
            String path = dir + "/" + LOG_NAME;
            if (appendTo(path, line)) {
                sPath = path;
                return true;
            }
        }
        return false;
    }

    public static boolean appendTo(String path, String line) {
        try {
            File f = new File(path);
            File dir = f.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) {
                return false;
            }
            if (f.exists() && f.length() > MAX_BYTES) {
                File old = new File(path + ".old");
                if (old.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    old.delete();
                }
                //noinspection ResultOfMethodCallIgnored
                f.renameTo(old);
            }
            FileWriter w = new FileWriter(f, true);
            try {
                w.write(line);
                w.write('\n');
            } finally {
                w.close();
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 覆盖写一份报告，返回写到了哪；全失败返回 null */
    public static synchronized String writeReport(String text) {
        return write(REPORT_NAME, text);
    }

    /** 覆盖写一个具名文件，返回写到了哪；全失败返回 null */
    public static synchronized String write(String name, String text) {
        for (String dir : DIRS) {
            try {
                File d = new File(dir);
                if (!d.exists() && !d.mkdirs()) {
                    continue;
                }
                File f = new File(d, name);
                FileWriter w = new FileWriter(f, false);
                try {
                    w.write(text);
                } finally {
                    w.close();
                }
                return f.getAbsolutePath();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 读一个文本文件 */
    public static String readFile(File f) {
        try {
            FileReader r = new FileReader(f);
            try {
                StringBuilder sb = new StringBuilder((int) Math.min(f.length(), 65536));
                char[] buf = new char[4096];
                int n;
                while ((n = r.read(buf)) > 0) {
                    sb.append(buf, 0, n);
                }
                return sb.toString();
            } finally {
                r.close();
            }
        } catch (Throwable t) {
            return null;
        }
    }

    /** 只读文件尾巴（自检核对日志用） */
    public static String readTail(String name, int maxBytes) {
        for (String dir : DIRS) {
            File f = new File(dir, name);
            if (!f.exists()) {
                continue;
            }
            try {
                long len = f.length();
                long from = Math.max(0, len - maxBytes);
                java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r");
                try {
                    raf.seek(from);
                    byte[] buf = new byte[(int) (len - from)];
                    raf.readFully(buf);
                    return new String(buf, "UTF-8");
                } finally {
                    raf.close();
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 读配置文件内容（本 App 有权限，别的进程可能没有） */
    public static String readConf() {
        for (String dir : DIRS) {
            File f = new File(dir, CONF_NAME);
            if (f.exists()) {
                String t = readFile(f);
                if (t != null) {
                    return t;
                }
            }
        }
        return null;
    }

    /** 已经存在的日志目录（自检界面读状态文件用） */
    public static java.util.List<File> existingDirs() {
        java.util.List<File> out = new java.util.ArrayList<File>();
        for (String dir : DIRS) {
            File d = new File(dir);
            if (d.isDirectory()) {
                out.add(d);
            }
        }
        return out;
    }

    public static String dir() {
        String p = sPath;
        if (p != null) {
            int i = p.lastIndexOf('/');
            return i > 0 ? p.substring(0, i) : p;
        }
        return DIRS[0];
    }
}
