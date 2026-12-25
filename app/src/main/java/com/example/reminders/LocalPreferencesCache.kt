package com.example.reminders

import android.content.Context
import androidx.core.content.edit
import com.example.data.AppThemeMode
import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.HighLatRule
import com.example.data.LocationMode
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.data.UserPreferences

/**
 * Lightweight local mirror of reminder-relevant UserPreferences, device-local
 * ringtone selection, and today's prayer completion snapshot so BootReceiver,
 * ReminderReceiver, and home screen widgets work offline without an active
 * Compose UI or Firestore listener.
 */
object LocalPreferencesCache {
    private const val PREFS_NAME = "mihrab_reminder_cache"
    private const val KEY_RINGTONE_SET = "ringtone_customized"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_RINGTONE_TITLE = "ringtone_title"
    private const val KEY_CHANNEL_VERSION = "notification_channel_version"
    private const val KEY_TODAY_LOG_DATE = "widget_today_date"
    private const val KEY_TOUR_COMPLETED = "onboarding_tour_completed"
    private const val KEY_THEME_MODE = "app_theme_mode"

    const val RINGTONE_SILENT_URI = ""

    data class RingtoneSetting(
        val customized: Boolean,
        /** `null` = system default notification sound, `""` = silent, else `content://...` URI string. */
        val uriString: String?,
        val title: String?
    ) {
        val isSilent: Boolean get() = uriString == RINGTONE_SILENT_URI
    }

    fun save(context: Context, prefs: UserPreferences) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit {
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
        }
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

    fun saveRingtone(context: Context, uriString: String?, title: String?): Int {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val nextVersion = sp.getInt(KEY_CHANNEL_VERSION, 0) + 1
        sp.edit {
            putBoolean(KEY_RINGTONE_SET, uriString != null)
            putString(KEY_RINGTONE_URI, uriString)
            putString(KEY_RINGTONE_TITLE, title)
            putInt(KEY_CHANNEL_VERSION, nextVersion)
        }
        return nextVersion
    }

    fun loadRingtone(context: Context): RingtoneSetting {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return RingtoneSetting(
            customized = sp.getBoolean(KEY_RINGTONE_SET, false),
            uriString = sp.getString(KEY_RINGTONE_URI, null),
            title = sp.getString(KEY_RINGTONE_TITLE, null)
        )
    }

    fun getChannelVersion(context: Context): Int {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getInt(KEY_CHANNEL_VERSION, 0)
    }

    fun saveTodayLog(context: Context, dateKey: String, log: PrayerLog?) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit {
            putString(KEY_TODAY_LOG_DATE, dateKey)
            Prayer.entries.forEach { p ->
                val status = log?.statusOf(p) ?: PrayerStatus.UNLOGGED
                putString("widget_status_${p.key}", status.name)
            }
        }
    }

    fun loadTodayStatuses(context: Context, expectedDateKey: String): Map<Prayer, PrayerStatus> {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getString(KEY_TODAY_LOG_DATE, null) != expectedDateKey) {
            return Prayer.entries.associateWith { PrayerStatus.UNLOGGED }
        }
        return Prayer.entries.associateWith { p ->
            PrayerStatus.safeValueOf(sp.getString("widget_status_${p.key}", null))
        }
    }

    fun updateTodayPrayerStatus(
        context: Context,
        dateKey: String,
        prayer: Prayer,
        status: PrayerStatus,
        /** When supplied, stale notifications for other dates are ignored. */
        todayDateKey: String? = null
    ) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (todayDateKey != null && dateKey != todayDateKey) return

        val cachedDate = sp.getString(KEY_TODAY_LOG_DATE, null)
        // ISO date keys sort chronologically. Never let an older notification
        // overwrite a newer day's widget snapshot, including when a caller
        // supplies the explicit today key.
        if (cachedDate != null && dateKey < cachedDate) return

        val isNewDay = cachedDate != dateKey
        sp.edit {
            if (isNewDay) {
                putString(KEY_TODAY_LOG_DATE, dateKey)
                Prayer.entries.forEach { p ->
                    putString("widget_status_${p.key}", if (p == prayer) status.name else PrayerStatus.UNLOGGED.name)
                }
            } else {
                putString("widget_status_${prayer.key}", status.name)
            }
        }
    }

    fun hasCompletedTour(context: Context): Boolean {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getBoolean(KEY_TOUR_COMPLETED, false)
    }

    fun setTourCompleted(context: Context, completed: Boolean = true) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit { putBoolean(KEY_TOUR_COMPLETED, completed) }
    }

    fun loadThemeMode(context: Context): AppThemeMode {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppThemeMode.safeValueOf(sp.getString(KEY_THEME_MODE, null))
    }

    fun saveThemeMode(context: Context, mode: AppThemeMode) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit { putString(KEY_THEME_MODE, mode.name) }
    }
}
