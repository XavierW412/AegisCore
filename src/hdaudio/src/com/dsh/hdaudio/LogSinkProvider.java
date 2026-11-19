package com.dsh.hdaudio;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * 微信/QQ 进程写不了手机存储时，把日志通过 binder 转交给本 App 来落盘。
 * 只做"追加一行日志"这一件事。
 */
public class LogSinkProvider extends ContentProvider {

    public static final String AUTHORITY = "com.dsh.hdaudio.logsink";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        if ("append".equals(method) && extras != null) {
            String line = extras.getString("line");
            if (line != null) {
                boolean ok = Sink.append(line);
                result.putBoolean("ok", ok);
                return result;
            }
        }
        if ("lines".equals(method) && extras != null) {
            String lines = extras.getString("lines");
            if (lines != null) {
                boolean ok = true;
                for (String one : lines.split("\n")) {
                    if (one.length() > 0 && !Sink.append(one)) {
                        ok = false;
                    }
                }
                result.putBoolean("ok", ok);
                return result;
            }
        }
        if ("sysmark".equals(method) && extras != null) {
            String line = extras.getString("line");
            if (line != null) {
                String dir = Sink.dir();
                boolean ok = dir != null && Sink.appendTo(dir + "/hdaudio_system_hook.txt",
                        line + "\n");
                result.putBoolean("ok", ok);
                return result;
            }
        }
        if ("conf".equals(method)) {
            String text = Sink.readConf();
            result.putString("text", text);
            result.putBoolean("ok", text != null);
            return result;
        }
        result.putBoolean("ok", false);
        return result;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
