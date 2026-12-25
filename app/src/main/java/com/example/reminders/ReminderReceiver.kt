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

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PrayerReminderScheduler.ensureNotificationChannel(context)

        val prayerKey = intent.getStringExtra(PrayerReminderScheduler.EXTRA_PRAYER_KEY)
        val prayer = prayerKey?.let { Prayer.fromKey(it) } ?: return
        val leadMinutes = intent.getIntExtra(PrayerReminderScheduler.EXTRA_LEAD_MINUTES, 0)
        val formattedTime = intent.getStringExtra(PrayerReminderScheduler.EXTRA_FORMATTED_TIME).orEmpty()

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

            val title = if (leadMinutes > 0) {
                "${prayer.displayName} in $leadMinutes min"
            } else {
                "Time for ${prayer.displayName}"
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

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                if (soundUri != null) {
                    notificationBuilder.setSound(soundUri)
                } else {
                    notificationBuilder.setSilent(true)
                }
            }
            val notification = notificationBuilder.build()

            try {
                NotificationManagerCompat.from(context).notify(prayer.ordinal + 3000, notification)
            } catch (_: SecurityException) {
                // Notification permission revoked between schedule and trigger
            }
        }

        // Reschedule the next day's prayer reminders using cached local preferences
        LocalPreferencesCache.load(context)?.let { cached ->
            PrayerReminderScheduler.scheduleAll(context, cached)
        }
    }
}
