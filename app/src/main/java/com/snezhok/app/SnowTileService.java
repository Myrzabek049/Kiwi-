package com.snezhok.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick Settings tile: turn the snow on and off from the notification shade. */
public class SnowTileService extends TileService {

    @Override
    public void onStartListening() {
        refresh();
    }

    private void refresh() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = OverlayService.isRunning();
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(on ? "Идёт" : "Выкл");
        t.updateTile();
    }

    @Override
    public void onClick() {
        if (OverlayService.isRunning()) {
            OverlayService.stop(this);
        } else if (Settings.canDrawOverlays(this)) {
            try {
                OverlayService.start(this);
            } catch (Exception e) {
                openApp();
            }
        } else {
            openApp();
        }
        refresh();
    }

    @SuppressWarnings("deprecation")
    private void openApp() {
        Intent i = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_START_SNOW, true);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(i);
        }
    }
}
