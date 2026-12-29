package com.wallmaster.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * The persistent "WallMaster is running" notification, shown while automatic
 * rotation is active for at least one screen. Its action buttons change the
 * wallpaper (next / undo) without opening the app. On Android 13+ the
 * notification permission is requested by the UI before this is shown.
 */
final class NotificationHelper {

    private static final String CHANNEL_ID = "wallmaster_rotation";
    private static final int NOTIFICATION_ID = 2001;

    private NotificationHelper() {
    }

    static boolean rotationActive(Context context) {
        int[] targets = {WallpaperApplier.TARGET_HOME, WallpaperApplier.TARGET_LOCK};
        for (int target : targets) {
            if (WallpaperApplier.intervalFor(context, target) > 0
                    && WallpaperApplier.rotateEnabled(context, target)) {
                return true;
            }
        }
        return false;
    }

    /** One-line summary used by the notification and the home-screen widget. */
    static String summaryShort(Context context) {
        int home = WallpaperApplier.imagesFor(context, WallpaperApplier.TARGET_HOME).size();
        int lock = WallpaperApplier.imagesFor(context, WallpaperApplier.TARGET_LOCK).size();
        return "🏠 " + home + " صورة • 🔒 " + lock + " صورة";
    }

    static String summaryLong(Context context) {
        String lastHome = WallpaperApplier.lastFor(context, WallpaperApplier.TARGET_HOME);
        String lastLock = WallpaperApplier.lastFor(context, WallpaperApplier.TARGET_LOCK);
        StringBuilder sb = new StringBuilder();
        sb.append(summaryShort(context));
        if (lastHome != null) {
            sb.append("\n🏠 الحالية: ").append(shortName(lastHome));
        }
        if (lastLock != null) {
            sb.append("\n🔒 الحالية: ").append(shortName(lastLock));
        }
        return sb.toString();
    }

    static void show(Context context) {
        if (!rotationActive(context)) {
            cancel(context);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return; // UI asks for the permission when rotation starts
        }
        ensureChannel(context);
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }

        Intent openIntent = new Intent(context, MainActivity.class);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context, 3001, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_gallery)
                .setContentTitle("WallMaster — التدوير التلقائي يعمل")
                .setContentText(summaryShort(context))
                .setStyle(new Notification.BigTextStyle().bigText(summaryLong(context)))
                .setOngoing(true)
                .setContentIntent(contentIntent)
                .addAction(android.R.drawable.ic_media_next, "الخلفية التالية",
                        actionIntent(context, QuickActionReceiver.ACTION_NEXT, 3002))
                .addAction(android.R.drawable.ic_media_previous, "تراجع",
                        actionIntent(context, QuickActionReceiver.ACTION_UNDO, 3003));

        try {
            manager.notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException ignored) {
            // Permission revoked between check and notify — stay quiet.
        }
    }

    static void cancel(Context context) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.cancel(NOTIFICATION_ID);
        }
    }

    private static PendingIntent actionIntent(Context context, String action, int requestCode) {
        Intent intent = new Intent(context, QuickActionReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(
                context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "التدوير التلقائي", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("إشعار دائم أثناء عمل تدوير الخلفيات التلقائي");
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private static String shortName(String name) {
        return name.length() <= 28 ? name : name.substring(0, 28) + "…";
    }
}
