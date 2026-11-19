package com.dsh.aegiscore;

import java.util.ArrayDeque;

/**
 * 运行状态：给自检界面和日志共用。
 * 注意：在微信/QQ 进程里是"钩子被调用"的计数；在我们自己的自检 App 里是"测试调用"的结果。
 */
public final class HookState {

    public static volatile int uid;
    public static volatile boolean attached = false;
    public static volatile String processName = "";
    public static volatile int hookTotal = 0;
    public static volatile String hookReport = "";

    public static volatile int blockedSco = 0;
    public static volatile int blockedScoInfo = 0;
    public static volatile int blockedCommDev = 0;
    public static volatile int micRewrites = 0;
    public static volatile int trackRewrites = 0;
    public static volatile int deviceListRewrites = 0;
    public static volatile int hookErrors = 0;

    private static final int MAX_EVENTS = 200;
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<String>();

    private HookState() {
    }

    public static synchronized void event(String line) {
        while (EVENTS.size() >= MAX_EVENTS) {
            EVENTS.pollFirst();
        }
        EVENTS.addLast(line);
    }

    public static synchronized String[] events() {
        return EVENTS.toArray(new String[0]);
    }

    public static synchronized void clearEvents() {
        EVENTS.clear();
    }

    public static String summary() {
        return "注入=" + (attached ? "是" : "否")
                + " 进程=" + (processName == null || processName.isEmpty() ? "-" : processName)
                + " 钩子=" + hookTotal
                + " | 拦SCO=" + blockedSco
                + " 拦通信设备=" + blockedCommDev
                + " 麦克风改写=" + micRewrites
                + " 音轨改写=" + trackRewrites
                + " 设备表改写=" + deviceListRewrites
                + " 钩子异常=" + hookErrors;
    }
}
