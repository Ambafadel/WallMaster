package com.wallmaster.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Invoked by {@link RotationScheduler} on every rotation tick.
 *
 * <p>Home and lock rotate <strong>independently</strong>: each enabled screen
 * gets the next image from its own set (see {@link WallpaperApplier}); a
 * screen whose set is empty is skipped silently.
 */
public class RotationReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = WallpaperApplier.prefs(context);
        if (prefs.getLong(WallpaperApplier.KEY_INTERVAL_MS, -1L) < 0) {
            return; // rotation stopped (alarm may have been left over)
        }
        if (prefs.getBoolean(WallpaperApplier.KEY_ROTATE_HOME, true)) {
            WallpaperApplier.applyNext(context, WallpaperApplier.TARGET_HOME);
        }
        if (prefs.getBoolean(WallpaperApplier.KEY_ROTATE_LOCK, true)) {
            WallpaperApplier.applyNext(context, WallpaperApplier.TARGET_LOCK);
        }
    }
}
