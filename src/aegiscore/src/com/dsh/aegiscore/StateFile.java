package com.dsh.aegiscore;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class StateFile {
    static final String MAGIC = "aegiscore_state=1";
    static final String PREFIX = "aegiscore_state_";

    /** 超过这个秒数没心跳的状态文件一律当作"过期"，不再计入"心跳停了"。 */
    public static final int STALE_SEC = 300;
    static long sLastWrite;
    static String sLastBody;
    static long sLastSig;

    private StateFile() {
    }

    static String fileName() {
        String str = PREFIX + safe(HookState.processName);
        int i = HookState.uid;
        if (i <= 0 || i < 100000) {
            return str;
        }
        return str + "_u" + (i / 100000);
    }

    static String safe(String str) {
        if (str == null || str.isEmpty()) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder(str.length());
        for (int i = 0; i < str.length(); i++) {
            char charAt = str.charAt(i);
            if ((charAt >= 'a' && charAt <= 'z') || ((charAt >= 'A' && charAt <= 'Z') || ((charAt >= '0' && charAt <= '9') || charAt == '.' || charAt == '-' || charAt == '_'))) {
                sb.append(charAt);
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    public static void persist(boolean z) {
        long currentTimeMillis = System.currentTimeMillis();
        if (!z && currentTimeMillis - sLastWrite < 400) {
            return;
        }
        // 先用一个 long 指纹判断有没有变化：没变就整段跳过，连字符串都不拼（心跳每 5 秒一次，绝大多数是空的）
        long sig = HookState.sig();
        if (sig == sLastSig && currentTimeMillis - sLastWrite < 10000) {
            return;
        }
        StringBuilder body = new StringBuilder(2048);
        body.append("injected=");
        body.append(HookState.attached ? 1 : 0);
        body.append("\nproc=");
        body.append(HookState.processName == null ? "" : HookState.processName);
        body.append("\nhooks=");
        body.append(HookState.hookTotal);
        body.append("\nreport=");
        body.append(HookState.hookReport != null ? HookState.hookReport : "");
        body.append("\nsco=");
        body.append(HookState.blockedSco);
        body.append("\ncomm=");
        body.append(HookState.blockedCommDev);
        body.append("\nmic=");
        body.append(HookState.micRewrites);
        body.append("\ntrack=");
        body.append(HookState.trackRewrites);
        body.append("\ndevs=");
        body.append(HookState.deviceListRewrites);
        body.append("\nerrs=");
        body.append(HookState.hookErrors);
        body.append("\n---events---\n");
        String[] events = HookState.events();
        for (int max = Math.max(0, events.length - 80); max < events.length; max++) {
            body.append('[');
            body.append(oneLine(events[max]));
            body.append("]\n");
        }
        String bodyStr = body.toString();
        // 心跳每 3 秒一次，但绝大多数时候计数和事件一个字都没变；
        // 内容没变就不写盘（10 秒兜底一次，保证 ageSeconds<=15 的活着判据仍成立）
        if (bodyStr.equals(sLastBody) && currentTimeMillis - sLastWrite < 10000) {
            return;
        }
        sLastWrite = currentTimeMillis;
        sLastSig = sig;
        sLastBody = bodyStr;
        StringBuilder sb = new StringBuilder(bodyStr.length() + 64);
        sb.append(MAGIC).append("\ntime=").append(currentTimeMillis).append('\n').append(bodyStr);
        Sink.write(fileName() + ".txt", sb.toString());
    }

    /**
     * 删掉过期状态文件（被系统杀掉、换版本后残留的进程名）。
     * 界面以前会一直显示「N 个心跳停了」，其实是几个月前留下的死文件。
     */
    public static int pruneStale() {
        int n = 0;
        String self = PREFIX + safe(HookState.processName) + ".txt";
        long now = System.currentTimeMillis();
        for (File f : files()) {
            try {
                if (f.getName().equals(self)) {
                    continue;
                }
                if (now - f.lastModified() > STALE_SEC * 1000L && f.delete()) {
                    n++;
                }
            } catch (Throwable unused) {
            }
        }
        return n;
    }

    /** 给自检用：本进程状态文件的内容（没有就返回空串） */
    public static String selfText() {
        try {
            persist(true);
            String want = fileName() + ".txt";
            for (File f : files()) {
                if (want.equals(f.getName())) {
                    StringBuilder sb = new StringBuilder();
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f));
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                    br.close();
                    return sb.toString();
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static List<File> files() {
        // 以前命中第一个目录就 break，导致 /sdcard 与 /storage/emulated/0 各有一份时只看到一半；
        // 现在合并所有目录，同名文件取 mtime 新的那份
        LinkedHashMap<String, File> linkedHashMap = new LinkedHashMap<>();
        Iterator<File> it = Sink.existingDirs().iterator();
        while (it.hasNext()) {
            File[] listFiles = it.next().listFiles();
            if (listFiles == null) {
                continue;
            }
            for (File file : listFiles) {
                String name = file.getName();
                if (!name.startsWith(PREFIX) || !name.endsWith(".txt") || !file.isFile()) {
                    continue;
                }
                File file2 = linkedHashMap.get(name);
                if (file2 == null || file.lastModified() > file2.lastModified()) {
                    linkedHashMap.put(name, file);
                }
            }
        }
        return new ArrayList<>(linkedHashMap.values());
    }

    public static Map<String, String> read(File file, List<String> list) {
        LinkedHashMap linkedHashMap = new LinkedHashMap();
        if (file != null && file.exists()) {
            try {
                String readFile = Sink.readFile(file);
                if (readFile == null) {
                    return linkedHashMap;
                }
                boolean z = false;
                for (String str : readFile.split("\n")) {
                    if (str.startsWith("---events---")) {
                        z = true;
                    } else if (z) {
                        String trim = str.trim();
                        if (trim.length() == 0) {
                            continue;
                        }
                        if (trim.startsWith("[") && trim.endsWith("]")) {
                            trim = trim.substring(1, trim.length() - 1);
                        }
                        if (list != null) {
                            list.add(trim);
                        }
                    } else {
                        int indexOf = str.indexOf(61);
                        if (indexOf > 0) {
                            linkedHashMap.put(str.substring(0, indexOf), str.substring(indexOf + 1));
                        }
                    }
                }
            } catch (Throwable unused) {
            }
        }
        return linkedHashMap;
    }

    /** 事件里有换行（异常堆栈）会把 [..] 拆碎，写盘前压成一行并截断。 */
    static String oneLine(String str) {
        if (str == null) {
            return "";
        }
        String replace = str.replace('\n', ' ').replace('\r', ' ');
        if (replace.length() > 500) {
            return replace.substring(0, 500) + "…";
        }
        return replace;
    }

    public static int num(Map<String, String> map, String str) {
        try {
            String str2 = map.get(str);
            if (str2 == null) {
                return 0;
            }
            return Integer.parseInt(str2.trim());
        } catch (Throwable unused) {
            return 0;
        }
    }

    public static int ageSeconds(Map<String, String> map) {
        try {
            String str = map.get("time");
            long parseLong = str == null ? 0L : Long.parseLong(str.trim());
            if (parseLong <= 0) {
                return 99999;
            }
            return (int) ((System.currentTimeMillis() - parseLong) / 1000);
        } catch (Throwable unused) {
            return 99999;
        }
    }

    public static boolean alive(Map<String, String> map) {
        return "1".equals(map.get("injected")) && ageSeconds(map) <= 15;
    }
}
