package com.wallmaster.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** Re-registers the repeating rotation alarm after the device reboots. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        SharedPreferences prefs = WallpaperApplier.prefs(context);
        long intervalMs = prefs.getLong(WallpaperApplier.KEY_INTERVAL_MS, -1L);
        if (intervalMs > 0) {
            RotationScheduler.schedule(context, intervalMs);
        }
    }
}
