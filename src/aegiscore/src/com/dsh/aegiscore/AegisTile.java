package com.dsh.aegiscore;

import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public class AegisTile extends TileService {
    @Override // android.service.quicksettings.TileService
    public void onStartListening() {
        update();
    }

    @Override // android.service.quicksettings.TileService
    public void onClick() {
        // 写配置 + su 同步镜像要几百毫秒到几秒，放在主线程会卡住磁贴甚至被判无响应。
        new Thread(new Runnable() {
            @Override // java.lang.Runnable
            public void run() {
                String msg;
                try {
                    Cfg.forceReload();
                    msg = Toggle.setGame(!Cfg.gameMode);
                } catch (Throwable th) {
                    msg = "开关失败：" + th.getClass().getSimpleName();
                }
                final String finalMsg = msg;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override // java.lang.Runnable
                    public void run() {
                        if (finalMsg != null) {
                            try {
                                Toast.makeText(getApplicationContext(), finalMsg, Toast.LENGTH_SHORT).show();
                            } catch (Throwable unused) {
                            }
                        }
                        update();
                    }
                });
            }
        }).start();
    }

    private void update() {
        try {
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
