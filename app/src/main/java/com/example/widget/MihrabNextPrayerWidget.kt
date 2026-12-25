package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/**
 * Compact home screen widget showing the next prayer, countdown, Hijri date,
 * and today's X/5 completion progress.
 */
class MihrabNextPrayerWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        MihrabWidgetUpdater.updateAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == MihrabWidgetUpdater.ACTION_REFRESH) {
            MihrabWidgetUpdater.updateAll(context)
        }
    }
}
