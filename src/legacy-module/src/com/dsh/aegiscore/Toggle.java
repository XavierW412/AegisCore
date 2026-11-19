package com.dsh.aegiscore;

/** 总开关的开关逻辑：界面和快捷磁贴共用一份，免得两边写法不一样 */
public final class Toggle {

    private Toggle() {
    }

    static final String[] KEYS = {"block_sco", "block_comm_device", "hide_sco_devices",
            "force_mic", "voice_to_media", "keep_mode_normal", "only_a2dp"};

    /** 一次把 7 个开关位写清楚，别让旧的残留值把总开关顶回去 */
    public static String setGame(boolean on) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("game_mode=0\n");
            for (String k : KEYS) {
                sb.append(k).append('=').append(on ? 1 : 0).append('\n');
            }
            sb.append("src_target=1\nlog_file=1\nverbose=1\n");
            Sink.write(Sink.CONF_NAME, sb.toString());
            SetupRunner.mirrorConf();
            return on ? "已开启（4 秒内生效）" : "已关闭（4 秒内恢复系统默认）";
        } catch (Throwable t) {
            return "写配置失败：" + t.getClass().getSimpleName();
        }
    }
}
