package com.dsh.hdaudio;

import android.content.Context;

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

/** 一键诊断包：报告 + dumpsys + 配置 + 日志 + 各进程状态，打成一个 zip */
final class DiagBundle {

    private DiagBundle() {
    }

    static String make(Context ctx, String report) {
        String dir = Sink.dir();
        if (dir == null) {
            return null;
        }
        String ts = new SimpleDateFormat("MMdd_HHmm", Locale.US).format(new Date());
        File out = new File(dir, "hdaudio_diag_" + ts + ".zip");
        ZipOutputStream zos = null;
        try {
            zos = new ZipOutputStream(new FileOutputStream(out));
            entry(zos, "report.txt", report);
            entry(zos, "conf.txt", Cfg.readConfForApp());
            tail(zos, Sink.LOG_NAME, 300 * 1024, "hdaudio.log.tail");
            tail(zos, "hdaudio_system.txt", 400 * 1024, "hdaudio_system.txt");
            for (File f : StateFile.files()) {
                String t = Sink.readFile(f);
                if (t != null) {
                    entry(zos, "state/" + f.getName(), t);
                }
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (zos != null) {
                try {
                    zos.close();
                } catch (IOException ignored) {
                }
            }
        }
        return out.getAbsolutePath();
    }

    private static void entry(ZipOutputStream zos, String name, String text) throws IOException {
        if (text == null) {
            return;
        }
        zos.putNextEntry(new ZipEntry(name));
        byte[] b = text.getBytes("UTF-8");
        zos.write(b, 0, b.length);
        zos.closeEntry();
    }

    private static void tail(ZipOutputStream zos, String fileName, int max, String entryName)
            throws IOException {
        String dir = Sink.dir();
        if (dir == null) {
            return;
        }
        File f = new File(dir, fileName);
        if (!f.exists() || f.length() == 0) {
            return;
        }
        long start = Math.max(0, f.length() - max);
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            long skipped = 0;
            while (skipped < start) {
                long n = in.skip(start - skipped);
                if (n <= 0) {
                    break;
                }
                skipped += n;
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
            }
            entry(zos, entryName, sb.toString());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }
}
