package com.dsh.aegiscore;

public final class Toggle {
    static final String[] KEYS = {"block_sco", "block_comm_device", "hide_sco_devices", "force_mic", "voice_to_media", "keep_mode_normal", "only_a2dp"};

    private Toggle() {
    }

    public static String setGame(boolean z) {
        try {
            java.util.Map<String, String> hashMap = new java.util.HashMap<>();
            hashMap.put("game_mode", z ? "1" : "0");
            for (String str : KEYS) {
                hashMap.put(str, z ? "1" : "0");
            }
            if (z) {
                hashMap.put("src_target", "1");
            }
            String saved = Cfg.save(hashMap);
            if (saved == null) {
                // 文件没写成：以前照样回「已开启」，用户以为开了其实什么都没落地
                return "没写成配置文件：先去「说明 → 授予所有文件访问」，再来一次";
            }
            boolean mirrored = SetupRunner.mirrorConf();
            Cfg.forceReload();
            if (!mirrored) {
                return (z ? "已开启" : "已关闭") + "，但镜像没同步（root 没授权？），系统层可能还用旧配置";
            }
            return z ? "已开启（4 秒内生效）" : "已关闭（4 秒内恢复系统默认）";
        } catch (Throwable th) {
            return "写配置失败：" + th.getClass().getSimpleName();
        }
    }
}
