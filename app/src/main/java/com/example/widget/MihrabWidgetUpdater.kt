package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.Prayer
import com.example.data.PrayerStatus
import com.example.data.UserPreferences
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import com.example.reminders.LocalPreferencesCache
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Shared renderer for Mihrab's two home screen widgets so any update source
 * (AppWidgetProvider periodic update, manual refresh tap, ViewModel prayer log
 * change, settings change, reboot, or reminder trigger) stays in sync.
 */
object MihrabWidgetUpdater {
    const val ACTION_REFRESH = "com.example.ACTION_REFRESH_WIDGETS"

    private val COMPACT_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

    fun updateAll(context: Context, now: Instant = Instant.now()) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext) ?: return

        val nextIds = manager.getAppWidgetIds(
            ComponentName(appContext, MihrabNextPrayerWidget::class.java)
        )
        val schedIds = manager.getAppWidgetIds(
            ComponentName(appContext, MihrabScheduleWidget::class.java)
        )
        if (nextIds.isEmpty() && schedIds.isEmpty()) return

        val prefs = LocalPreferencesCache.load(appContext) ?: UserPreferences()
        val zoneId = PrayerTimeCalculator.resolveZoneId(prefs.timezoneId)
        val today = now.atZone(zoneId).toLocalDate()
        val todayKey = StreakCalculator.formatDateKey(today)
        val schedule = PrayerTimeCalculator.calculate(today, prefs)
        val nextPrayer = PrayerTimeCalculator.nextPrayer(now, prefs)
        val statuses = LocalPreferencesCache.loadTodayStatuses(appContext, todayKey)
        val completedCount = statuses.values.count { it.countsAsDone }

        val openAppIntent = buildOpenAppPendingIntent(appContext)
        val refreshNextIntent = buildRefreshPendingIntent(appContext, MihrabNextPrayerWidget::class.java, 4101)
        val refreshSchedIntent = buildRefreshPendingIntent(appContext, MihrabScheduleWidget::class.java, 4102)

        if (nextIds.isNotEmpty()) {
            val cityShort = prefs.cityLabel.substringBefore(",").trim().ifBlank { "Mihrab" }
            val nextTimeText = PrayerTimeCalculator.formatLocalTime(nextPrayer.triggerAt, zoneId)
            val countdown = PrayerTimeCalculator.formatCountdown(now, nextPrayer.triggerAt)
            val nextLabel = if (nextPrayer.isTomorrow) "NEXT PRAYER · TOMORROW" else "NEXT PRAYER"

            val views = RemoteViews(appContext.packageName, R.layout.widget_next_prayer).apply {
                setTextViewText(R.id.widget_subtitle, "$cityShort · ${schedule.hijri.formatted()}")
                setTextViewText(R.id.widget_progress_pill, "$completedCount/5")
                setTextViewText(R.id.widget_next_label, nextLabel)
                setTextViewText(R.id.widget_prayer_name, nextPrayer.prayer.displayName)
                setTextViewText(R.id.widget_prayer_arabic, nextPrayer.prayer.arabicName)
                setTextViewText(R.id.widget_prayer_time, nextTimeText)
                setTextViewText(R.id.widget_countdown, "in $countdown")
                setProgressBar(R.id.widget_progress_bar, 5, completedCount.coerceIn(0, 5), false)
                setOnClickPendingIntent(R.id.widget_root, openAppIntent)
                setOnClickPendingIntent(R.id.widget_refresh_btn, refreshNextIntent)
            }
            nextIds.forEach { id -> manager.updateAppWidget(id, views) }
        }

        if (schedIds.isNotEmpty()) {
            val cityShort = prefs.cityLabel.substringBefore(",").trim().ifBlank { "Mihrab" }
            val views = RemoteViews(appContext.packageName, R.layout.widget_schedule).apply {
                setTextViewText(R.id.widget_sched_title, "Mihrab · ${schedule.hijri.formatted()}")
                setTextViewText(
                    R.id.widget_sched_subtitle,
                    "$cityShort · ${prefs.calculationMethod.shortLabel}"
                )
                setTextViewText(R.id.widget_sched_progress, "$completedCount/5")
                setOnClickPendingIntent(R.id.widget_schedule_root, openAppIntent)
                setOnClickPendingIntent(R.id.widget_sched_refresh, refreshSchedIntent)

                Prayer.entries.forEach { prayer ->
                    val cellId = cellIdFor(prayer)
                    val labelId = labelIdFor(prayer)
                    val timeId = timeIdFor(prayer)
                    val markId = markIdFor(prayer)

                    val status = statuses[prayer] ?: PrayerStatus.UNLOGGED
                    val isNextUpcoming = nextPrayer.prayer == prayer && !nextPrayer.isTomorrow
                    val timeStr = schedule.timeFor(prayer).atZone(zoneId).format(COMPACT_TIME_FORMAT)

                    val bgRes = when {
                        isNextUpcoming -> R.drawable.bg_widget_chip_active
                        status.countsAsDone -> R.drawable.bg_widget_chip_done
                        else -> R.drawable.bg_widget_chip_default
                    }
                    val markText = when (status) {
                        PrayerStatus.ON_TIME -> "✓"
                        PrayerStatus.LATE -> "◷"
                        PrayerStatus.MISSED -> "✕"
                        PrayerStatus.UNLOGGED -> if (isNextUpcoming) "●" else "·"
                    }
                    val markColor = when (status) {
                        PrayerStatus.ON_TIME -> Color.parseColor("#6EC4A7")
                        PrayerStatus.LATE -> Color.parseColor("#EDB86A")
                        PrayerStatus.MISSED -> Color.parseColor("#E78D86")
                        PrayerStatus.UNLOGGED -> if (isNextUpcoming) {
                            Color.parseColor("#FFD6AE5A")
                        } else {
                            Color.parseColor("#80FAF6EF")
                        }
                    }

                    setInt(cellId, "setBackgroundResource", bgRes)
                    setTextColor(
                        labelId,
                        if (isNextUpcoming) Color.parseColor("#FFD6AE5A") else Color.parseColor("#CCF4EFE6")
                    )
                    setTextViewText(timeId, timeStr)
                    setTextViewText(markId, markText)
                    setTextColor(markId, markColor)
                }
            }
            schedIds.forEach { id -> manager.updateAppWidget(id, views) }
        }
    }

    private fun buildOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            4001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildRefreshPendingIntent(
        context: Context,
        receiverClass: Class<*>,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, receiverClass).apply {
            action = ACTION_REFRESH
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cellIdFor(prayer: Prayer): Int = when (prayer) {
        Prayer.FAJR -> R.id.cell_fajr
        Prayer.DHUHR -> R.id.cell_dhuhr
        Prayer.ASR -> R.id.cell_asr
        Prayer.MAGHRIB -> R.id.cell_maghrib
        Prayer.ISHA -> R.id.cell_isha
    }

    private fun labelIdFor(prayer: Prayer): Int = when (prayer) {
        Prayer.FAJR -> R.id.label_fajr
        Prayer.DHUHR -> R.id.label_dhuhr
        Prayer.ASR -> R.id.label_asr
        Prayer.MAGHRIB -> R.id.label_maghrib
        Prayer.ISHA -> R.id.label_isha
    }

    private fun timeIdFor(prayer: Prayer): Int = when (prayer) {
        Prayer.FAJR -> R.id.time_fajr
        Prayer.DHUHR -> R.id.time_dhuhr
        Prayer.ASR -> R.id.time_asr
        Prayer.MAGHRIB -> R.id.time_maghrib
        Prayer.ISHA -> R.id.time_isha
    }

    private fun markIdFor(prayer: Prayer): Int = when (prayer) {
        Prayer.FAJR -> R.id.mark_fajr
        Prayer.DHUHR -> R.id.mark_dhuhr
        Prayer.ASR -> R.id.mark_asr
        Prayer.MAGHRIB -> R.id.mark_maghrib
        Prayer.ISHA -> R.id.mark_isha
    }
}
