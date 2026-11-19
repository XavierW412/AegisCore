package com.dsh.aegiscore;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模块注入后的运行状态：每个进程写自己的一份 aegiscore_state_<进程名>.txt。
 *
 * 为什么要落文件：模块的类可能被装在另一个 ClassLoader 里（尤其是给本 App 自己注入时），
 * 界面上的 HookState 和钩子里的 HookState 不是同一份。落成文件两边都能看。
 */
public final class StateFile {

    static final String MAGIC = "aegiscore_state=1";
    static final String PREFIX = "aegiscore_state_";
    static long sLastWrite;

    private StateFile() {
    }

    /** 文件名：进程名 + 用户（QQ 分身是 u999，和主号同名不同用户，不加会互相覆盖） */
    static String fileName() {
        String base = PREFIX + safe(HookState.processName);
        int uid = HookState.uid;
        if (uid > 0 && uid >= 100000) {
            base += "_u" + (uid / 100000);
        }
        return base;
    }

    static String safe(String proc) {
        if (proc == null || proc.isEmpty()) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder(proc.length());
        for (int i = 0; i < proc.length(); i++) {
            char c = proc.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    public static void persist(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - sLastWrite < 400) {
            return;
        }
        sLastWrite = now;
        StringBuilder sb = new StringBuilder(2048);
        sb.append(MAGIC).append('\n');
        sb.append("time=").append(now).append('\n');
        sb.append("injected=").append(HookState.attached ? 1 : 0).append('\n');
        sb.append("proc=").append(HookState.processName == null ? "" : HookState.processName).append('\n');
        sb.append("hooks=").append(HookState.hookTotal).append('\n');
        sb.append("report=").append(HookState.hookReport == null ? "" : HookState.hookReport).append('\n');
        sb.append("sco=").append(HookState.blockedSco).append('\n');
        sb.append("comm=").append(HookState.blockedCommDev).append('\n');
        sb.append("mic=").append(HookState.micRewrites).append('\n');
        sb.append("track=").append(HookState.trackRewrites).append('\n');
        sb.append("devs=").append(HookState.deviceListRewrites).append('\n');
        sb.append("errs=").append(HookState.hookErrors).append('\n');
        sb.append("---events---\n");
        String[] ev = HookState.events();
        int from = Math.max(0, ev.length - 80);
        for (int i = from; i < ev.length; i++) {
            sb.append('[').append(ev[i]).append("]\n");
        }
        Sink.write(fileName() + ".txt", sb.toString());
    }

    /** 所有进程的状态文件 */
    public static List<File> files() {
        List<File> out = new ArrayList<File>();
        for (File dir : Sink.existingDirs()) {
            File[] list = dir.listFiles();
            if (list == null) {
                continue;
            }
            for (File f : list) {
                String n = f.getName();
                if (n.startsWith(PREFIX) && n.endsWith(".txt") && f.isFile()) {
                    out.add(f);
                }
            }
            if (!out.isEmpty()) {
                break;
            }
        }
        return out;
    }

    /** 解析一份状态文件 */
    public static Map<String, String> read(File f, List<String> events) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        if (f == null || !f.exists()) {
            return m;
        }
        String text;
        try {
            text = Sink.readFile(f);
        } catch (Throwable t) {
            return m;
        }
        if (text == null) {
            return m;
        }
        boolean inEvents = false;
        for (String ln : text.split("\n")) {
            if (ln.startsWith("---events---")) {
                inEvents = true;
                continue;
            }
            if (inEvents) {
                if (ln.startsWith("[") && ln.endsWith("]")) {
                    String e = ln.substring(1, ln.length() - 1);
                    if (events != null) {
                        events.add(e);
                    }
                }
                continue;
            }
            int i = ln.indexOf('=');
            if (i > 0) {
                m.put(ln.substring(0, i), ln.substring(i + 1));
            }
        }
        return m;
    }

    public static int num(Map<String, String> m, String key) {
        try {
            String v = m.get(key);
            return v == null ? 0 : Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int ageSeconds(Map<String, String> m) {
        try {
            String v = m.get("time");
            long t = v == null ? 0 : Long.parseLong(v.trim());
            if (t <= 0) {
                return 99999;
            }
            return (int) ((System.currentTimeMillis() - t) / 1000);
        } catch (Throwable t) {
            return 99999;
        }
    }

    public static boolean alive(Map<String, String> m) {
        return "1".equals(m.get("injected")) && ageSeconds(m) <= 15;
    }
}
