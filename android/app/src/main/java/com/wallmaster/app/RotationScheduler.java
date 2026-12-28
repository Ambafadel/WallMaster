package com.wallmaster.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * Schedules periodic wallpaper rotation with a repeating inexact alarm.
 *
 * <p>Inexact alarms need no exact-alarm permission and survive Doze-friendly
 * batching, which is the right trade-off for wallpaper changes. Alarms are
 * cleared on reboot — {@link BootReceiver} re-registers this schedule.
 */
final class RotationScheduler {

    private static final int REQUEST_CODE = 1001;

    private RotationScheduler() {
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, RotationReceiver.class);
        return PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context context, long intervalMs) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null || intervalMs <= 0) {
            return;
        }
        long firstTrigger = System.currentTimeMillis() + intervalMs;
        alarmManager.setRepeating(
                AlarmManager.RTC_WAKEUP, firstTrigger, intervalMs, pendingIntent(context));
    }

    static void cancel(Context context) {
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            alarmManager.cancel(pendingIntent(context));
        }
    }
}
