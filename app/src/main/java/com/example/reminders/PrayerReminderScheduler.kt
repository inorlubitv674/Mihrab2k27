package com.example.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import com.example.data.Prayer
import com.example.data.UserPreferences
import com.example.domain.PrayerTimeCalculator
import com.example.domain.ReminderPlanner
import com.example.widget.MihrabWidgetUpdater
import java.time.Instant

object PrayerReminderScheduler {
    const val CHANNEL_ID = "mihrab_prayer_reminders"
    private const val CHANNEL_PREFIX = "mihrab_prayer_reminders"
    const val EXTRA_PRAYER_KEY = "extra_prayer_key"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
    const val EXTRA_FORMATTED_TIME = "extra_formatted_time"
    const val EXTRA_DATE_KEY = "extra_date_key"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    const val EXTRA_IS_SNOOZE = "extra_is_snooze"
    const val DEFAULT_SNOOZE_MINUTES = 15

    fun activeChannelId(context: Context): String {
        val version = LocalPreferencesCache.getChannelVersion(context)
        return if (version <= 0) CHANNEL_ID else "${CHANNEL_PREFIX}_v$version"
    }

    /** Returns `null` when Silent, else the chosen URI or the system default notification sound. */
    fun resolveSoundUri(context: Context): Uri? {
        val setting = LocalPreferencesCache.loadRingtone(context)
        return when {
            setting.isSilent -> null
            !setting.uriString.isNullOrBlank() -> runCatching { setting.uriString.toUri() }
                .getOrElse { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) }
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
    }

    fun resolveRingtoneDisplayName(context: Context): String {
        val setting = LocalPreferencesCache.loadRingtone(context)
        if (setting.isSilent) return "Silent"
        if (!setting.title.isNullOrBlank()) return setting.title
        val uri = resolveSoundUri(context) ?: return "Default notification sound"
        val resolved = runCatching {
            RingtoneManager.getRingtone(context, uri)?.getTitle(context)
        }.getOrNull()
        return resolved?.takeIf { it.isNotBlank() } ?: "Default notification sound"
    }

    /**
     * Persists a new notification sound and rotates the Android 8+ NotificationChannel
     * ID (since channel sounds are immutable once created).
     */
    fun updateNotificationRingtone(context: Context, pickedUri: Uri?) {
        val appContext = context.applicationContext
        val uriString: String?
        val title: String?
        if (pickedUri == null) {
            uriString = LocalPreferencesCache.RINGTONE_SILENT_URI
            title = "Silent"
        } else {
            uriString = pickedUri.toString()
            title = runCatching {
                RingtoneManager.getRingtone(appContext, pickedUri)?.getTitle(appContext)
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Custom tone"
        }
        LocalPreferencesCache.saveRingtone(appContext, uriString, title)
        ensureNotificationChannel(appContext)
    }

    fun resetNotificationRingtoneToDefault(context: Context) {
        val appContext = context.applicationContext
        LocalPreferencesCache.saveRingtone(appContext, uriString = null, title = null)
        ensureNotificationChannel(appContext)
    }

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val activeId = activeChannelId(context)

            // Clean up superseded reminder channels so system settings stay uncluttered.
            manager.notificationChannels
                .filter { it.id.startsWith(CHANNEL_PREFIX) && it.id != activeId }
                .forEach { old -> manager.deleteNotificationChannel(old.id) }

            if (manager.getNotificationChannel(activeId) == null) {
                val soundUri = resolveSoundUri(context)
                val channel = NotificationChannel(
                    activeId,
                    "Prayer Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts before or at daily Namaz times"
                    enableVibration(true)
                    if (soundUri != null) {
                        val attrs = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        setSound(soundUri, attrs)
                    } else {
                        setSound(null, null)
                    }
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
        runCatching { MihrabWidgetUpdater.updateAll(appContext) }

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
                alarmManager.cancel(buildSnoozePendingIntent(appContext, prayer, "", ""))
                return@forEach
            }

            val reminder = ReminderPlanner.nextTrigger(
                now = now,
                todayPrayerTime = todaySchedule.timeFor(prayer),
                tomorrowPrayerTime = tomorrowSchedule.timeFor(prayer),
                leadMinutes = prefs.leadTimeMinutes,
                zoneId = zoneId
            )
            val formattedTime = PrayerTimeCalculator.formatLocalTime(reminder.prayerTime, zoneId)
            val scheduledIntent = buildPendingIntent(
                context = appContext,
                prayer = prayer,
                leadMinutes = reminder.leadMinutes,
                formattedTime = formattedTime,
                dateKey = reminder.dateKey
            )

            scheduleExactOrFallback(alarmManager, reminder.triggerAt.toEpochMilli(), scheduledIntent, appContext)
        }
    }

    fun cancelAll(context: Context) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        Prayer.entries.forEach { prayer ->
            alarmManager.cancel(buildPendingIntent(appContext, prayer, 0, ""))
            alarmManager.cancel(buildSnoozePendingIntent(appContext, prayer, "", ""))
        }
    }

    /**
     * Schedules a one-off snooze alert without overwriting tomorrow's recurring prayer alarm.
     */
    fun scheduleSnooze(
        context: Context,
        prayer: Prayer,
        formattedTime: String,
        dateKey: String,
        minutes: Int = DEFAULT_SNOOZE_MINUTES
    ) {
        val appContext = context.applicationContext
        ensureNotificationChannel(appContext)
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val triggerAtMillis = System.currentTimeMillis() + minutes.coerceIn(1, 120) * 60_000L
        val pi = buildSnoozePendingIntent(appContext, prayer, formattedTime, dateKey)
        scheduleExactOrFallback(alarmManager, triggerAtMillis, pi, appContext)
    }

    private fun buildSnoozePendingIntent(
        context: Context,
        prayer: Prayer,
        formattedTime: String,
        dateKey: String
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.example.ACTION_PRAYER_SNOOZE_${prayer.name}"
            putExtra(EXTRA_PRAYER_KEY, prayer.key)
            putExtra(EXTRA_LEAD_MINUTES, 0)
            putExtra(EXTRA_FORMATTED_TIME, formattedTime)
            putExtra(EXTRA_DATE_KEY, dateKey)
            putExtra(EXTRA_IS_SNOOZE, true)
        }
        return PendingIntent.getBroadcast(
            context,
            prayer.ordinal + 4000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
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
        formattedTime: String,
        dateKey: String? = null
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.example.ACTION_PRAYER_REMINDER_${prayer.name}"
            putExtra(EXTRA_PRAYER_KEY, prayer.key)
            putExtra(EXTRA_LEAD_MINUTES, leadMinutes)
            putExtra(EXTRA_FORMATTED_TIME, formattedTime)
            if (dateKey != null) putExtra(EXTRA_DATE_KEY, dateKey)
        }
        return PendingIntent.getBroadcast(
            context,
            prayer.ordinal + 1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
