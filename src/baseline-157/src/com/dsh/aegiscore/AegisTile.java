package com.dsh.aegiscore;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/* loaded from: classes.dex */
public class AegisTile extends TileService {
    @Override // android.service.quicksettings.TileService
    public void onStartListening() {
        update();
    }

    @Override // android.service.quicksettings.TileService
    public void onClick() {
        String msg;
        try {
            Cfg.forceReload();
            msg = Toggle.setGame(!Cfg.gameMode);
        } catch (Throwable th) {
            msg = "开关失败：" + th.getClass().getSimpleName();
        }
        if (msg != null) {
            // 磁贴以前把结果丢掉：没给「所有文件访问」时点了像没反应，用户以为开了
            try {
                Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
            } catch (Throwable unused) {
            }
        }
        update();
    }

    private void update() {
        try {
            Cfg.forceReload();
            Tile qsTile = getQsTile();
            if (qsTile == null) {
                return;
            }
            boolean readGameMode = Cfg.gameMode;
            qsTile.setState(readGameMode ? 2 : 1);
            qsTile.setLabel(readGameMode ? "通话高清 开" : "通话高清 关");
            qsTile.updateTile();
        } catch (Throwable unused) {
        }
    }
}
