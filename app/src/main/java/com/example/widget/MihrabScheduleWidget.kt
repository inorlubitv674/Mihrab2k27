package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

/**
 * Home screen widget displaying all five daily prayer times with next-prayer
 * highlight and logged status indicators.
 */
class MihrabScheduleWidget : AppWidgetProvider() {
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
