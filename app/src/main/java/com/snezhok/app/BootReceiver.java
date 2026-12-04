package com.snezhok.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/** Brings the snow back after a reboot or an app update if it was on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (Prefs.bool(Prefs.get(c), Prefs.SNOW_ON) && Settings.canDrawOverlays(c)) {
            try {
                c.startForegroundService(new Intent(c, OverlayService.class));
            } catch (Exception ignored) {
                // Some systems refuse background starts; the user can turn it on from the app.
            }
        }
    }
}
