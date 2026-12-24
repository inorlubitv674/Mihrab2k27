package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.TimeZone

/**
 * Recomputes and reschedules daily prayer reminders after device reboot,
 * clock change, timezone/DST change, or app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        val cached = LocalPreferencesCache.load(context) ?: return
        val updatedPrefs = if (action == Intent.ACTION_TIMEZONE_CHANGED &&
            cached.locationMode == com.example.data.LocationMode.GPS
        ) {
            cached.copy(timezoneId = TimeZone.getDefault().id)
        } else {
            cached
        }
        PrayerReminderScheduler.scheduleAll(context, updatedPrefs)
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED
        )
    }
}
