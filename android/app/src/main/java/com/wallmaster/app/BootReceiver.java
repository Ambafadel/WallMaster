package com.wallmaster.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-registers both per-screen rotation alarms after the device reboots. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        boolean anyActive = false;
        int[] targets = {WallpaperApplier.TARGET_HOME, WallpaperApplier.TARGET_LOCK};
        for (int target : targets) {
            long intervalMs = WallpaperApplier.intervalFor(context, target);
            if (intervalMs > 0 && WallpaperApplier.rotateEnabled(context, target)) {
                RotationScheduler.schedule(context, target, intervalMs);
                anyActive = true;
            }
        }
        if (anyActive) {
            NotificationHelper.show(context);
            WallpaperWidgetProvider.updateAll(context);
        }
    }
}
