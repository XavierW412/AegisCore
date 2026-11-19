package com.dsh.aegiscore;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;

public final class BtState {
    static final int T_BLE_HEADSET = 26;
    static final int T_BLE_SPEAKER = 27;
    static final int T_BT_A2DP = 8;
    static final int T_BT_SCO = 7;
    private static boolean sA2dp = false;
    private static AudioDeviceInfo[] sOuts;
    private static String sAll = "";
    private static boolean sBtAny = false;
    private static int sId = -1;
    private static String sName = "";
    private static boolean sOk;
    private static long sStamp;

    public static void setAudioManager(AudioManager audioManager) {
        AudioHooks.sAm = audioManager;
        sStamp = 0L;
        refresh(true);
    }

    private BtState() {
    }

    public static synchronized void refresh(boolean z) {
        synchronized (BtState.class) {
            Boolean bool = AudioHooks.IN_DEVICES.get();
            if (Boolean.TRUE.equals(bool)) {
                return;
            }
            AudioHooks.IN_DEVICES.set(Boolean.TRUE);
            try {
                doRefresh(z);
            } finally {
                if (bool == null) {
                    AudioHooks.IN_DEVICES.remove();
                } else {
                    AudioHooks.IN_DEVICES.set(bool);
                }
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
        String name = "";
        int id = -1;
        boolean a2dp = false;
        boolean btAny = false;
        boolean enumOk = false;
        try {
            AudioDeviceInfo[] devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            sOuts = devices;
            for (int i = 0; i < devices.length; i++) {
                AudioDeviceInfo d = devices[i];
                int type = d.getType();
                if (type == T_BT_A2DP) {
                    name = String.valueOf(d.getProductName());
                    id = d.getId();
                    a2dp = true;
                    btAny = true;
                } else if (type == T_BT_SCO || type == T_BLE_HEADSET || type == T_BLE_SPEAKER) {
                    btAny = true;
                }
                sb.append(type);
                sb.append(':');
                sb.append(d.getProductName());
                sb.append(' ');
            }
            enumOk = true;
        } catch (Throwable th) {
            sb.append("枚举失败 ");
            sb.append(th);
        }
        if (!a2dp) {
            try {
                if (am.isBluetoothA2dpOn()) {
                    if (name.isEmpty()) {
                        name = "(isBluetoothA2dpOn)";
                    }
                    a2dp = true;
                    btAny = true;
                }
            } catch (Throwable unused) {
            }
        }
        sOk = enumOk;
        sA2dp = a2dp;
        sBtAny = btAny;
        sName = name;
        sId = id;
        sAll = sb.toString();
        sStamp = now;
    }

    public static AudioDeviceInfo[] outs() {
        refresh(false);
        return sOuts;
    }

    public static AudioDeviceInfo pickA2dp() {
        AudioDeviceInfo[] arr = outs();
        if (arr == null) {
            return null;
        }
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] != null && arr[i].getType() == 8) {
                return arr[i];
            }
        }
        return null;
    }

    public static boolean a2dp() {
        refresh(false);
        return sA2dp;
    }

    public static boolean scoOn() {
        AudioManager am = AudioHooks.am();
        if (am == null) {
            return false;
        }
        try {
            return am.isBluetoothScoOn();
        } catch (Throwable unused) {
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
        String str;
        refresh(false);
        StringBuilder sb = new StringBuilder();
        if (sA2dp) {
            str = "A2DP已连接(" + sName + " #" + sId + ")";
        } else {
            str = "没有A2DP";
        }
        sb.append(str);
        sb.append(sBtAny ? " 有蓝牙设备" : " 无蓝牙设备");
        sb.append(scoOn() ? " SCO开" : " SCO关");
        return sb.toString();
    }

    public static String devices() {
        refresh(false);
        return sAll;
    }
}
