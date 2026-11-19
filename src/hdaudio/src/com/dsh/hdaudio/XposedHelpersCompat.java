package com.dsh.hdaudio;

import android.app.AndroidAppHelper;
import de.robv.android.xposed.XposedHelpers;

/** 把会抛异常的反射调用包一层，省得主流程被 try/catch 淹没。 */
final class XposedHelpersCompat {

    private XposedHelpersCompat() {
    }

    static Object currentApplication() {
        try {
            return AndroidAppHelper.currentApplication();
        } catch (Throwable t) {
            return null;
        }
    }

    static Object callMethod(Object obj, String name, Object... args) {
        return XposedHelpers.callMethod(obj, name, args);
    }

    static Object callStatic(String cls, String name, Object... args) {
        return XposedHelpers.callStaticMethod(XposedHelpers.findClass(cls, null), name, args);
    }

    static int getIntField(Object obj, String name, int def) {
        try {
            return XposedHelpers.getIntField(obj, name);
        } catch (Throwable t) {
            return def;
        }
    }
}
