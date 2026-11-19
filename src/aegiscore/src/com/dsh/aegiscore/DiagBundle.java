package com.dsh.aegiscore;

import android.content.Context;
import android.os.Build;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class DiagBundle {
    private DiagBundle() {
    }

    static String make(Context context, String str) {
        ZipOutputStream zipOutputStream;
        String dir = Sink.dir();
        if (dir == null) {
            return null;
        }
        File file = new File(dir, "aegiscore_diag_" + tag() + "_" + new SimpleDateFormat("MMdd_HHmm", Locale.US).format(new Date()) + ".zip");
        try {
            zipOutputStream = new ZipOutputStream(new FileOutputStream(file));
        } catch (Throwable unused) {
            zipOutputStream = null;
        }
        if (zipOutputStream == null) {
            return null;
        }
        try {
            entry(zipOutputStream, "report.txt", str);
            entry(zipOutputStream, "conf.txt", Cfg.readConfForApp());
            tail(zipOutputStream, Sink.LOG_NAME, 307200, "aegiscore.log.tail");
            tail(zipOutputStream, "aegiscore_system.txt", 409600, "aegiscore_system.txt");
            try {
                String sysLog = SetupRunner.exec(new String[]{"su", "-c", "tail -c 100000 /data/misc/aegiscore/aegiscore_sys.log"}, 5000);
                if (sysLog != null && sysLog.trim().length() > 0 && !sysLog.contains("No such file")) {
                    entry(zipOutputStream, "aegiscore_sys.log", sysLog);
                }
            } catch (Throwable unused) {
            }
            try {
            } catch (Throwable unused) {
            }
            try {
                String stats = SetupRunner.exec(new String[]{"su", "-c", "cat /data/misc/aegiscore/aegiscore_stats.txt"}, 4000);
                if (stats != null && stats.trim().length() > 0 && !stats.contains("No such file")) {
                    entry(zipOutputStream, "aegiscore_stats.txt", stats);
                }
            } catch (Throwable unused) {
            }
            for (File file2 : StateFile.files()) {
                String readFile = Sink.readFile(file2);
                if (readFile != null) {
                    entry(zipOutputStream, "state/" + file2.getName(), readFile);
                }
            }
            try {
                zipOutputStream.close();
            } catch (IOException unused2) {
            }
            return file.getAbsolutePath();
        } catch (Throwable unused3) {
            if (zipOutputStream != null) {
                try {
                    zipOutputStream.close();
                } catch (IOException unused4) {
                }
            }
            return null;
        }
    }

    private static String tag() {
        try {
            String str = Build.MODEL;
            if (str != null) {
                String replaceAll = str.replaceAll("[^A-Za-z0-9_.-]", "");
                if (replaceAll.length() > 16) {
                    replaceAll = replaceAll.substring(0, 16);
                }
                if (replaceAll.length() > 0) {
                    return replaceAll;
                }
            }
        } catch (Throwable unused) {
        }
        return "dev";
    }

    private static void entry(ZipOutputStream zipOutputStream, String str, String str2) throws IOException {
        if (str2 == null) {
            return;
        }
        zipOutputStream.putNextEntry(new ZipEntry(str));
        byte[] bytes = str2.getBytes("UTF-8");
        zipOutputStream.write(bytes, 0, bytes.length);
        zipOutputStream.closeEntry();
    }

    private static void tail(ZipOutputStream zipOutputStream, String str, int i, String str2) throws IOException {
        String dir = Sink.dir();
        if (dir == null) {
            return;
        }
        File file = new File(dir, str);
        if (!file.exists() || file.length() == 0) {
            return;
        }
        long max = Math.max(0L, file.length() - i);
        FileInputStream fileInputStream2 = new FileInputStream(file);
        try {
            long j = 0;
            while (j < max) {
                long skip = fileInputStream2.skip(max - j);
                if (skip <= 0) {
                    break;
                }
                j += skip;
            }
            BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(fileInputStream2, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String readLine;
            while ((readLine = bufferedReader.readLine()) != null) {
                sb.append(readLine);
                sb.append('\n');
            }
            entry(zipOutputStream, str2, sb.toString());
        } finally {
            try {
                fileInputStream2.close();
            } catch (IOException unused) {
            }
        }
    }
}
