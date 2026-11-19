package com.dsh.aegiscore;

import de.robv.android.xposed.AndroidAppHelper;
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
}
