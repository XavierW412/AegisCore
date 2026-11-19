package com.dsh.aegiscore;

import android.app.AndroidAppHelper;
import de.robv.android.xposed.XposedHelpers;

/* loaded from: classes.dex */
final class XposedHelpersCompat {
    private XposedHelpersCompat() {
    }

    static Object currentApplication() {
        try {
            return AndroidAppHelper.currentApplication();
        } catch (Throwable unused) {
            return null;
        }
    }

    static Object callMethod(Object obj, String str, Object... objArr) {
        return XposedHelpers.callMethod(obj, str, objArr);
    }

    static Object callStatic(String str, String str2, Object... objArr) {
        return XposedHelpers.callStaticMethod(XposedHelpers.findClass(str, (ClassLoader) null), str2, objArr);
    }

    static int getIntField(Object obj, String str, int i) {
        try {
            return XposedHelpers.getIntField(obj, str);
        } catch (Throwable unused) {
            return i;
        }
    }
}
