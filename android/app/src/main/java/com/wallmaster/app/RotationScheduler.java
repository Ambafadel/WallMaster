package com.wallmaster.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * Schedules periodic wallpaper rotation with repeating inexact alarms —
 * <strong>one independent alarm per screen</strong>, so home and lock can
 * rotate on completely different intervals.
 *
 * <p>Inexact alarms need no exact-alarm permission and survive Doze-friendly
 * batching, which is the right trade-off for wallpaper changes. Alarms are
 * cleared on reboot — {@link BootReceiver} re-registers both schedules.
 */
final class RotationScheduler {

    private RotationScheduler() {
    }

    private static PendingIntent pendingIntent(Context context, int target) {
        Intent intent = new Intent(context, RotationReceiver.class);
        intent.putExtra(RotationReceiver.EXTRA_TARGET, target);
        // Distinct request codes keep the two screens' alarms independent.
        return PendingIntent.getBroadcast(
                context,
                1001 + target,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context context, int target, long intervalMs) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null || intervalMs <= 0) {
            return;
        }
        long firstTrigger = System.currentTimeMillis() + intervalMs;
        alarmManager.setRepeating(
                AlarmManager.RTC_WAKEUP, firstTrigger, intervalMs, pendingIntent(context, target));
    }

    static void cancel(Context context, int target) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            alarmManager.cancel(pendingIntent(context, target));
        }
    }

    static void cancelAll(Context context) {
        cancel(context, WallpaperApplier.TARGET_HOME);
        cancel(context, WallpaperApplier.TARGET_LOCK);
    }
}
