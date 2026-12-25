package com.example.reminders

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.Prayer
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import java.time.LocalDate

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PrayerReminderScheduler.ensureNotificationChannel(context)

        val prayerKey = intent.getStringExtra(PrayerReminderScheduler.EXTRA_PRAYER_KEY)
        val prayer = prayerKey?.let { Prayer.fromKey(it) } ?: return
        val leadMinutes = intent.getIntExtra(PrayerReminderScheduler.EXTRA_LEAD_MINUTES, 0)
        val formattedTime = intent.getStringExtra(PrayerReminderScheduler.EXTRA_FORMATTED_TIME).orEmpty()
        val isSnooze = intent.getBooleanExtra(PrayerReminderScheduler.EXTRA_IS_SNOOZE, false)
        val cachedPrefs = LocalPreferencesCache.load(context)
        val zoneId = PrayerTimeCalculator.resolveZoneId(cachedPrefs?.timezoneId ?: "Asia/Riyadh")
        val dateKey = intent.getStringExtra(PrayerReminderScheduler.EXTRA_DATE_KEY)
            ?.let { StreakCalculator.parseDateKey(it) }
            ?.let { StreakCalculator.formatDateKey(it) }
            ?: StreakCalculator.formatDateKey(LocalDate.now(zoneId))
        val notificationId = prayer.ordinal + 3000

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (canNotify) {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val contentIntent = PendingIntent.getActivity(
                context,
                prayer.ordinal + 2000,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val onTimeIntent = buildActionIntent(
                context = context,
                action = NotificationActionReceiver.ACTION_MARK_ON_TIME,
                requestCode = prayer.ordinal + 5000,
                prayer = prayer,
                dateKey = dateKey,
                formattedTime = formattedTime,
                notificationId = notificationId
            )
            val lateIntent = buildActionIntent(
                context = context,
                action = NotificationActionReceiver.ACTION_MARK_LATE,
                requestCode = prayer.ordinal + 6000,
                prayer = prayer,
                dateKey = dateKey,
                formattedTime = formattedTime,
                notificationId = notificationId
            )
            val snoozeIntent = buildActionIntent(
                context = context,
                action = NotificationActionReceiver.ACTION_SNOOZE_15M,
                requestCode = prayer.ordinal + 7000,
                prayer = prayer,
                dateKey = dateKey,
                formattedTime = formattedTime,
                notificationId = notificationId
            )

            val title = when {
                isSnooze -> "${prayer.displayName} reminder"
                leadMinutes > 0 -> "${prayer.displayName} in $leadMinutes min"
                else -> "Time for ${prayer.displayName}"
            }
            val body = if (formattedTime.isNotBlank()) {
                "${prayer.arabicName} · $formattedTime — take a calm moment to pray."
            } else {
                "${prayer.arabicName} — take a calm moment to pray."
            }

            val channelId = PrayerReminderScheduler.activeChannelId(context)
            val soundUri = PrayerReminderScheduler.resolveSoundUri(context)
            val notificationBuilder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .addAction(0, "On Time", onTimeIntent)
                .addAction(0, "Late", lateIntent)
                .addAction(0, "Snooze 15m", snoozeIntent)

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                if (soundUri != null) {
                    notificationBuilder.setSound(soundUri)
                } else {
                    notificationBuilder.setSilent(true)
                }
            }
            val notification = notificationBuilder.build()

            try {
                NotificationManagerCompat.from(context).notify(notificationId, notification)
            } catch (_: SecurityException) {
                // Notification permission revoked between schedule and trigger
            }
        }

        // Only reschedule next day's recurring alarms on regular alerts (not snoozes)
        if (!isSnooze) {
            cachedPrefs?.let { cached ->
                PrayerReminderScheduler.scheduleAll(context, cached)
            }
        }
    }

    private fun buildActionIntent(
        context: Context,
        action: String,
        requestCode: Int,
        prayer: Prayer,
        dateKey: String,
        formattedTime: String,
        notificationId: Int
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(PrayerReminderScheduler.EXTRA_PRAYER_KEY, prayer.key)
            putExtra(PrayerReminderScheduler.EXTRA_DATE_KEY, dateKey)
            putExtra(PrayerReminderScheduler.EXTRA_FORMATTED_TIME, formattedTime)
            putExtra(PrayerReminderScheduler.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
