package com.dsh.aegiscore;

import java.util.Locale;

/** Pure routing decisions shared by app and system hooks; no Binder or device I/O. */
final class AudioPolicy {
    private AudioPolicy() {}

    static boolean isClassicSco(int type) {
        return type == 7;
    }

    static boolean shouldBlockCommunicationDevice(int type, boolean a2dp, boolean allowSpeaker) {
        if (isClassicSco(type)) {
            return true;
        }
        return a2dp && (type == 1 || (type == 2 && !allowSpeaker));
    }

    static boolean scoEnableRequest(String name, Object[] args) {
        String lower = name.toLowerCase(Locale.US);
        // Release operations must survive: otherwise a finished call can leave SCO active.
        if (lower.contains("stop") || lower.contains("disconnect") || lower.contains("clear")
                || lower.startsWith("is") || lower.startsWith("get") || lower.startsWith("has")
                || lower.startsWith("post")) {
            return false;
        }
        if (lower.contains("scoon") && !lower.contains("off")) {
            if (args != null) {
                for (Object arg : args) {
                    if (arg instanceof Boolean) {
                        return ((Boolean) arg).booleanValue();
                    }
                }
            }
            return true;
        }
        return lower.contains("start") || lower.contains("connect");
    }
}
