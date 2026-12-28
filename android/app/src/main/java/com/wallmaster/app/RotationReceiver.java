package com.wallmaster.app;

import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Invoked by {@link RotationScheduler} on every rotation tick. */
public class RotationReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = WallpaperApplier.prefs(context);
        if (prefs.getLong(WallpaperApplier.KEY_INTERVAL_MS, -1L) < 0) {
            return; // rotation stopped (alarm may have been left over)
        }
        int which = prefs.getInt(
                WallpaperApplier.KEY_TARGETS_FLAG,
                WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
        WallpaperApplier.applyNext(context, which);
    }
}
