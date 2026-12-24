package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.Prayer
import com.example.data.UserPreferences
import com.example.domain.PrayerTimeCalculator
import java.time.Instant

object PrayerReminderScheduler {
    const val CHANNEL_ID = "mihrab_prayer_reminders"
    const val EXTRA_PRAYER_KEY = "extra_prayer_key"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
    const val EXTRA_FORMATTED_TIME = "extra_formatted_time"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Prayer Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts before or at daily Namaz times"
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun scheduleAll(
        context: Context,
        prefs: UserPreferences,
        now: Instant = Instant.now()
    ) {
        val appContext = context.applicationContext
        LocalPreferencesCache.save(appContext, prefs)
        ensureNotificationChannel(appContext)

        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val zoneId = PrayerTimeCalculator.resolveZoneId(prefs.timezoneId)
        val today = now.atZone(zoneId).toLocalDate()
        val todaySchedule = PrayerTimeCalculator.calculate(today, prefs)
        val tomorrowSchedule = PrayerTimeCalculator.calculate(today.plusDays(1), prefs)

        Prayer.entries.forEach { prayer ->
            val pendingIntent = buildPendingIntent(
                context = appContext,
                prayer = prayer,
                leadMinutes = prefs.leadTimeMinutes,
                formattedTime = ""
            )
            if (!prefs.remindersEnabled || !prefs.isReminderOn(prayer)) {
                alarmManager.cancel(pendingIntent)
                return@forEach
            }

            val leadSeconds = prefs.leadTimeMinutes * 60L
            val todayTrigger = todaySchedule.timeFor(prayer).minusSeconds(leadSeconds)
            val chosenPrayerTime = if (todayTrigger.isAfter(now)) {
                todaySchedule.timeFor(prayer)
            } else {
                tomorrowSchedule.timeFor(prayer)
            }
            val triggerAt = chosenPrayerTime.minusSeconds(leadSeconds)
            val formattedTime = PrayerTimeCalculator.formatLocalTime(chosenPrayerTime, zoneId)
            val scheduledIntent = buildPendingIntent(
                context = appContext,
                prayer = prayer,
                leadMinutes = prefs.leadTimeMinutes,
                formattedTime = formattedTime
            )

            scheduleExactOrFallback(alarmManager, triggerAt.toEpochMilli(), scheduledIntent, appContext)
        }
    }

    fun cancelAll(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        Prayer.entries.forEach { prayer ->
            alarmManager.cancel(buildPendingIntent(appContext, prayer, 0, ""))
        }
    }

    private fun scheduleExactOrFallback(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent,
        context: Context
    ) {
        try {
            if (canScheduleExactAlarms(context)) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent
            )
        }
    }

    private fun buildPendingIntent(
        context: Context,
        prayer: Prayer,
        leadMinutes: Int,
        formattedTime: String
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.example.ACTION_PRAYER_REMINDER_${prayer.name}"
            putExtra(EXTRA_PRAYER_KEY, prayer.key)
            putExtra(EXTRA_LEAD_MINUTES, leadMinutes)
            putExtra(EXTRA_FORMATTED_TIME, formattedTime)
        }
        return PendingIntent.getBroadcast(
            context,
            prayer.ordinal + 1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
