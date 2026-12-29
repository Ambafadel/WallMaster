package com.wallmaster.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Invoked by {@link RotationScheduler} on every rotation tick.
 *
 * <p>Each alarm carries its target screen extra, so home and lock rotate
 * independently on their own intervals, each from its own image set. A
 * screen whose set is empty is skipped silently.
 */
public class RotationReceiver extends BroadcastReceiver {

    public static final String EXTRA_TARGET = "target";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_TARGET)) {
            return;
        }
        int target = intent.getIntExtra(EXTRA_TARGET, WallpaperApplier.TARGET_HOME);
        if (target != WallpaperApplier.TARGET_HOME && target != WallpaperApplier.TARGET_LOCK) {
            return;
        }
        if (WallpaperApplier.intervalFor(context, target) <= 0
                || !WallpaperApplier.rotateEnabled(context, target)) {
            return;
        }
        WallpaperApplier.applyNext(context, target);
        NotificationHelper.show(context);
        WallpaperWidgetProvider.updateAll(context);
    }
}
