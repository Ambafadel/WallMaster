package com.wallmaster.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Handles the quick actions fired from the persistent notification and the
 * home-screen widget: "next wallpaper" and "undo" for every enabled screen.
 */
public class QuickActionReceiver extends BroadcastReceiver {

    public static final String ACTION_NEXT = "com.wallmaster.app.ACTION_NEXT";
    public static final String ACTION_UNDO = "com.wallmaster.app.ACTION_UNDO";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        boolean undo = ACTION_UNDO.equals(intent.getAction());
        if (!undo && !ACTION_NEXT.equals(intent.getAction())) {
            return;
        }
        int[] targets = {WallpaperApplier.TARGET_HOME, WallpaperApplier.TARGET_LOCK};
        for (int target : targets) {
            if (!WallpaperApplier.rotateEnabled(context, target)) {
                continue;
            }
            // A screen whose rotation was never started still gets the manual
            // action if the user enabled its switch — matches the in-app
            // "apply next to enabled screens" button.
            if (undo) {
                WallpaperApplier.applyPrevious(context, target);
            } else {
                WallpaperApplier.applyNext(context, target);
            }
        }
        NotificationHelper.show(context);
        WallpaperWidgetProvider.updateAll(context);
    }
}
