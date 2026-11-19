package com.dsh.aegiscore;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** 控制中心那个小方块：点一下就能开/关，不用每次进 App */
public class AegisTile extends TileService {

    @Override
    public void onStartListening() {
        update();
    }

    @Override
    public void onClick() {
        try {
            boolean now = Cfg.readGameMode();
            Toggle.setGame(!now);
        } catch (Throwable ignored) {
        }
        update();
    }

    private void update() {
        try {
            Tile t = getQsTile();
            if (t == null) {
                return;
            }
            boolean on = Cfg.readGameMode();
            t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            t.setLabel(on ? "通话高清 开" : "通话高清 关");
            t.updateTile();
        } catch (Throwable ignored) {
        }
    }
}
