package com.dsh.hdaudio;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

/**
 * 蓝牙状态探测：只读 AudioManager，不用 BluetoothAdapter（它要权限，容易被拦）。
 * 结果缓存 2 秒，不缓存"拿不到 AudioManager"这种失败。
 */
public final class BtState {

    static final int T_BT_SCO = 7;
    static final int T_BT_A2DP = 8;
    static final int T_BLE_HEADSET = 26;
    static final int T_BLE_SPEAKER = 27;

    private static long sStamp;
    private static boolean sOk;
    private static boolean sA2dp;
    private static boolean sBtAny;
    private static String sName = "";
    private static int sId = -1;
    private static String sAll = "";

    private BtState() {
    }

    public static synchronized void refresh(boolean force) {
        // 防递归：钩子里的查询会再触发 getDevices 钩子，必须打上标记
        Boolean prev = AudioHooks.IN_DEVICES.get();
        if (Boolean.TRUE.equals(prev)) {
            return;
        }
        AudioHooks.IN_DEVICES.set(Boolean.TRUE);
        try {
            doRefresh(force);
        } finally {
            if (prev == null) {
                AudioHooks.IN_DEVICES.remove();
            } else {
                AudioHooks.IN_DEVICES.set(prev);
            }
        }
    }

    private static void doRefresh(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - sStamp < 2000 && sOk) {
            return;
        }
        AudioManager am = AudioHooks.am();
        if (am == null) {
            sOk = false;
            sA2dp = false;
            sBtAny = false;
            sName = "拿不到 AudioManager";
            return;
        }
        StringBuilder sb = new StringBuilder();
        boolean a2dp = false;
        boolean any = false;
        String name = "";
        int id = -1;
        try {
            AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            for (AudioDeviceInfo d : outs) {
                int t = d.getType();
                if (t == T_BT_A2DP) {
                    a2dp = true;
                    any = true;
                    name = String.valueOf(d.getProductName());
                    id = d.getId();
                } else if (t == T_BT_SCO || t == T_BLE_HEADSET || t == T_BLE_SPEAKER) {
                    any = true;
                }
                sb.append(t).append(':').append(d.getProductName()).append(' ');
            }
        } catch (Throwable t) {
            sb.append("枚举失败 ").append(t);
        }
        if (!a2dp) {
            // 有些系统在 getDevices 里不给 A2DP，但 isBluetoothA2dpOn 是准的
            try {
                if (am.isBluetoothA2dpOn()) {
                    a2dp = true;
                    any = true;
                    if (name.isEmpty()) {
                        name = "(isBluetoothA2dpOn)";
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        sOk = true;
        sA2dp = a2dp;
        sBtAny = any;
        sName = name;
        sId = id;
        sAll = sb.toString();
        sStamp = now;
    }

    public static boolean a2dp() {
        refresh(false);
        return sA2dp;
    }

    public static boolean anyBt() {
        refresh(false);
        return sBtAny;
    }

    public static boolean scoOn() {
        AudioManager am = AudioHooks.am();
        if (am == null) {
            return false;
        }
        try {
            return am.isBluetoothScoOn();
        } catch (Throwable t) {
            return false;
        }
    }

    public static String name() {
        refresh(false);
        return sName;
    }

    public static int id() {
        refresh(false);
        return sId;
    }

    public static String describe() {
        refresh(false);
        return (sA2dp ? "A2DP已连接(" + sName + " #" + sId + ")" : "没有A2DP")
                + (sBtAny ? " 有蓝牙设备" : " 无蓝牙设备")
                + (scoOn() ? " SCO开" : " SCO关");
    }

    public static String devices() {
        refresh(false);
        return sAll;
    }
}
