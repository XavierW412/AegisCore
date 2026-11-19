package com.dsh.aegiscore;

import java.util.ArrayDeque;

/* loaded from: classes.dex */
public final class HookState {
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final int MAX_EVENTS = 200;
    public static volatile boolean attached = false;
    public static volatile int blockedCommDev = 0;
    public static volatile int blockedSco = 0;
    public static volatile int blockedScoInfo = 0;
    public static volatile int deviceListRewrites = 0;
    public static volatile int hookErrors = 0;
    public static volatile String hookReport = "";
    public static volatile int hookTotal = 0;
    public static volatile int micRewrites = 0;
    public static volatile String processName = "";
    public static volatile int trackRewrites;
    static volatile long eventsVersion;
    public static volatile int uid;

    private HookState() {
    }

    public static void event(String str) {
        synchronized (HookState.class) {
            while (EVENTS.size() >= MAX_EVENTS) {
                EVENTS.pollFirst();
            }
            EVENTS.addLast(str);
            eventsVersion++;
        }
    }

    public static synchronized String[] events() {
        String[] strArr;
        synchronized (HookState.class) {
            strArr = (String[]) EVENTS.toArray(new String[0]);
        }
        return strArr;
    }

    static long sig() {
        return (eventsVersion * 31) + (blockedSco * 7) + (blockedCommDev * 11) + (micRewrites * 13) + (trackRewrites * 17) + (deviceListRewrites * 19) + (hookErrors * 23) + (hookTotal * 29) + (attached ? 1L : 0L);
    }

    public static synchronized void clearEvents() {
        synchronized (HookState.class) {
            EVENTS.clear();
            eventsVersion++;
        }
    }

}
