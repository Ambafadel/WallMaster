package com.wallmaster.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * Home-screen widget: shows both set sizes and offers one-tap "next" /
 * "open app" actions. Refreshed by {@link #updateAll} after every apply.
 */
public class WallpaperWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        for (int id : widgetIds) {
            updateWidget(context, manager, id);
        }
    }

    /** Re-renders every placed instance of this widget. Safe to call anytime. */
    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName component = new ComponentName(context, WallpaperWidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(component);
        for (int id : ids) {
            updateWidget(context, manager, id);
        }
    }

    private static void updateWidget(Context context, AppWidgetManager manager, int widgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_wallmaster);
        views.setTextViewText(R.id.widget_status, NotificationHelper.summaryShort(context));

        Intent next = new Intent(context, QuickActionReceiver.class)
                .setAction(QuickActionReceiver.ACTION_NEXT);
        PendingIntent nextIntent = PendingIntent.getBroadcast(
                context, 3100 + widgetId, next,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_next, nextIntent);

        Intent open = new Intent(context, MainActivity.class);
        PendingIntent openIntent = PendingIntent.getActivity(
                context, 3200 + widgetId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_open, openIntent);

        manager.updateAppWidget(widgetId, views);
    }
}
