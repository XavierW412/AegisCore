package com.dsh.aegiscore;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;

public final class Sink {
    public static final String CONF_NAME = "aegiscore.conf";
    /** 存放目录名：内部存储 Download/AegisCore */
    public static final String APP_DIR = "AegisCore";
    // 写入按顺序取第一个能写的（新的在最前，会自动建目录）；
    // 读的时候会把所有目录都扫一遍，所以升级后旧的 DSH-Go 日志/配置照样能读到
    static final String[] DIRS = {"/sdcard/Download/AegisCore", "/storage/emulated/0/Download/AegisCore", "/sdcard/Download/DSH-Go", "/storage/emulated/0/Download/DSH-Go", "/sdcard/Download"};
    public static final String LOG_NAME = "aegiscore.log";
    static final long MAX_BYTES = 524288;
    private static long sLastTry;
    private static String sPath;

    private Sink() {
    }

    public static synchronized boolean append(String str) {
        synchronized (Sink.class) {
            long currentTimeMillis = System.currentTimeMillis();
            String str2 = sPath;
            if (str2 != null) {
                if (appendTo(str2, str)) {
                    return true;
                }
                sPath = null;
            }
            if (sPath == null && currentTimeMillis - sLastTry < 15000) {
                return false;
            }
            sLastTry = currentTimeMillis;
            for (String str3 : DIRS) {
                String str4 = str3 + "/" + LOG_NAME;
                if (appendTo(str4, str)) {
                    sPath = str4;
                    return true;
                }
            }
            return false;
        }
    }

    /** 一批日志一次性写进去（行已用 \n 连好，末尾自带换行）。 */
    public static synchronized boolean appendBatch(String str) {
        if (str == null || str.length() == 0) {
            return true;
        }
        String p = sPath;
        if (p != null && appendTo(p, str)) {
            return true;
        }
        sPath = null;
        long now = System.currentTimeMillis();
        if (now - sLastTry < 15000 && p == null) {
            return false;
        }
        sLastTry = now;
        for (String dir : DIRS) {
            String path = dir + "/" + LOG_NAME;
            if (appendTo(path, str)) {
                sPath = path;
                return true;
            }
        }
        return false;
    }

    public static boolean appendTo(String str, String str2) {
        try {
            File file = new File(str);
            File parentFile = file.getParentFile();
            if (parentFile != null && !parentFile.exists() && !parentFile.mkdirs()) {
                return false;
            }
            if (file.exists() && file.length() > MAX_BYTES) {
                File file2 = new File(str + ".old");
                if (file2.exists()) {
                    file2.delete();
                }
                file.renameTo(file2);
            }
            FileWriter fileWriter = new FileWriter(file, true);
            try {
                fileWriter.write(str2);
                fileWriter.write(10);
                return true;
            } finally {
                fileWriter.close();
            }
        } catch (Throwable unused) {
            return false;
        }
    }

    static volatile String sWriteDir;
    static volatile long sWriteFailUntil;

    public static synchronized String write(String str, String str2) {
        long currentTimeMillis = System.currentTimeMillis();
        String str3 = sWriteDir;
        if (str3 != null) {
            String tryWrite = tryWrite(str3, str, str2);
            if (tryWrite != null) {
                return tryWrite;
            }
            // 一直好用的目录这次失败，可能只是偶发（存储忙），清掉缓存后照旧按顺序再试一遍
            sWriteDir = null;
        }
        // 微信/QQ 子进程写不进 /sdcard，每次心跳都去三个目录各撞一次是纯浪费
        if (currentTimeMillis < sWriteFailUntil) {
            return null;
        }
        for (String str4 : DIRS) {
            String tryWrite2 = tryWrite(str4, str, str2);
            if (tryWrite2 != null) {
                sWriteDir = str4;
                return tryWrite2;
            }
        }
        sWriteFailUntil = currentTimeMillis + 15000;
        return null;
    }

    private static String tryWrite(String str, String str2, String str3) {
        try {
            File file = new File(str);
            if (!file.exists() && !file.mkdirs()) {
                return null;
            }
            File file2 = new File(file, str2);
            FileWriter fileWriter = new FileWriter(file2, false);
            try {
                fileWriter.write(str3);
                return file2.getAbsolutePath();
            } finally {
                try {
                    fileWriter.close();
                } catch (Throwable unused) {
                }
            }
        } catch (Throwable unused2) {
            return null;
        }
    }

    public static String readFile(File file) {
        try {
            FileReader fileReader = new FileReader(file);
            try {
                StringBuilder sb = new StringBuilder((int) Math.min(file.length(), 65536L));
                char[] cArr = new char[4096];
                while (true) {
                    int read = fileReader.read(cArr);
                    if (read > 0) {
                        sb.append(cArr, 0, read);
                    } else {
                        return sb.toString();
                    }
                }
            } finally {
                fileReader.close();
            }
        } catch (Throwable unused) {
            return null;
        }
    }

    public static String readTail(String str, int i) {
        for (String str2 : DIRS) {
            File file = new File(str2, str);
            if (file.exists()) {
                try {
                    long length = file.length();
                    long max = Math.max(0L, length - i);
                    RandomAccessFile randomAccessFile = new RandomAccessFile(file, "r");
                    try {
                        randomAccessFile.seek(max);
                        byte[] bArr = new byte[(int) (length - max)];
                        randomAccessFile.readFully(bArr);
                        return new String(bArr, "UTF-8");
                    } finally {
                        randomAccessFile.close();
                    }
                } catch (Throwable unused) {
                    continue;
                }
            }
        }
        return null;
    }

    public static String readConf() {
        String readFile;
        for (String str : DIRS) {
            File file = new File(str, CONF_NAME);
            if (file.exists() && (readFile = readFile(file)) != null) {
                return readFile;
            }
        }
        return null;
    }

    public static List<File> existingDirs() {
        ArrayList arrayList = new ArrayList();
        for (String str : DIRS) {
            File file = new File(str);
            if (file.isDirectory()) {
                arrayList.add(file);
            }
        }
        return arrayList;
    }

    public static String dir() {
        String str = sPath;
        if (str != null) {
            int lastIndexOf = str.lastIndexOf(47);
            return lastIndexOf > 0 ? str.substring(0, lastIndexOf) : str;
        }
        return DIRS[0];
    }
}
