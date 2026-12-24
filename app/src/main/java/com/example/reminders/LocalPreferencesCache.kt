package com.example.reminders

import android.content.Context
import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.HighLatRule
import com.example.data.LocationMode
import com.example.data.Prayer
import com.example.data.UserPreferences

/**
 * Lightweight local mirror of reminder-relevant UserPreferences so BootReceiver
 * and ReminderReceiver can recompute Adhan prayer times offline/after reboot
 * without needing an active Compose UI or Firestore listener.
 */
object LocalPreferencesCache {
    private const val PREFS_NAME = "mihrab_reminder_cache"

    fun save(context: Context, prefs: UserPreferences) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().apply {
            putString("locationMode", prefs.locationMode.name)
            putString("cityLabel", prefs.cityLabel)
            putString("lat", prefs.latitude.toString())
            putString("lon", prefs.longitude.toString())
            putString("timezoneId", prefs.timezoneId)
            putString("countryCode", prefs.countryCode)
            putString("method", prefs.calculationMethod.name)
            putString("madhab", prefs.madhab.name)
            putString("highLat", prefs.highLatitudeRule.name)
            putInt("hijriOffset", prefs.hijriOffsetDays)
            putBoolean("remindersEnabled", prefs.remindersEnabled)
            putInt("leadTime", prefs.leadTimeMinutes)
            Prayer.entries.forEach { p ->
                putInt("adj_${p.key}", prefs.adjustmentFor(p))
                putBoolean("rem_${p.key}", prefs.isReminderOn(p))
            }
        }.apply()
    }

    fun load(context: Context): UserPreferences? {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!sp.contains("lat") || !sp.contains("lon")) return null
        val lat = sp.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = sp.getString("lon", null)?.toDoubleOrNull() ?: return null
        return UserPreferences(
            locationMode = LocationMode.safeValueOf(sp.getString("locationMode", null)),
            cityLabel = sp.getString("cityLabel", "Makkah, Saudi Arabia") ?: "Makkah, Saudi Arabia",
            latitude = lat,
            longitude = lon,
            timezoneId = sp.getString("timezoneId", "Asia/Riyadh") ?: "Asia/Riyadh",
            countryCode = sp.getString("countryCode", "SA") ?: "SA",
            calculationMethod = CalcMethod.safeValueOf(sp.getString("method", null)),
            madhab = AsrSchool.safeValueOf(sp.getString("madhab", null)),
            highLatitudeRule = HighLatRule.safeValueOf(sp.getString("highLat", null)),
            prayerAdjustments = Prayer.entries.associateWith { sp.getInt("adj_${it.key}", 0) },
            hijriOffsetDays = sp.getInt("hijriOffset", 0),
            remindersEnabled = sp.getBoolean("remindersEnabled", true),
            perPrayerReminders = Prayer.entries.associateWith { sp.getBoolean("rem_${it.key}", true) },
            leadTimeMinutes = sp.getInt("leadTime", 0)
        )
    }
}
