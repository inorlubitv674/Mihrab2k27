package com.example

import android.app.AlarmManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.CalcMethod
import com.example.data.Prayer
import com.example.data.UserPreferences
import com.example.domain.HijriCalendarHelper
import com.example.domain.PrayerTimeCalculator
import com.example.reminders.PrayerReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Before
    fun clearReminderCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("mihrab_reminder_cache", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `app name matches Mihrab`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Mihrab", context.getString(R.string.app_name))
    }

    @Test
    fun `hijri calendar applies moon sighting offset and ramadan isha rule`() {
        val zone = ZoneId.of("Asia/Riyadh")
        // 2026-02-20 falls inside Ramadan 1447 AH
        val ramadanDate = LocalDate.of(2026, 2, 20)
        val base = HijriCalendarHelper.toHijri(ramadanDate, zone, offsetDays = 0)
        val plusOne = HijriCalendarHelper.toHijri(ramadanDate, zone, offsetDays = 1)
        assertTrue("Expected non-blank Hijri month", base.monthName.isNotBlank())
        assertTrue("Expected offset date to differ", base.formatted() != plusOne.formatted())

        if (base.isRamadan) {
            val prefsUmm = UserPreferences(
                latitude = 21.4225,
                longitude = 39.8262,
                timezoneId = "Asia/Riyadh",
                calculationMethod = CalcMethod.UMM_AL_QURA
            )
            val schedule = PrayerTimeCalculator.calculate(ramadanDate, prefsUmm)
            val diffMinutes = (schedule.timeFor(Prayer.ISHA).epochSecond - schedule.timeFor(Prayer.MAGHRIB).epochSecond) / 60L
            // Umm al-Qura adds +90 min base + 30 min Ramadan = 120 min after Maghrib
            assertEquals(120L, diffMinutes)
        }
    }

    @Test
    fun `prayer reminder scheduler enqueues five alarms when enabled`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val prefs = UserPreferences(
            latitude = 51.5074,
            longitude = -0.1278,
            timezoneId = "Europe/London",
            calculationMethod = CalcMethod.MWL,
            remindersEnabled = true
        )
        val now = Instant.parse("2026-12-24T04:00:00Z")
        PrayerReminderScheduler.scheduleAll(context, prefs, now)

        val scheduled = Shadows.shadowOf(alarmManager).scheduledAlarms
        assertEquals(5, scheduled.size)
        assertTrue(scheduled.all { it.triggerAtMs > now.toEpochMilli() })
    }

    @Test
    fun `ringtone selection rotates notification channel and handles silent and reset`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val initialChannel = PrayerReminderScheduler.activeChannelId(context)

        val customUri = android.net.Uri.parse("content://media/internal/audio/media/42")
        PrayerReminderScheduler.updateNotificationRingtone(context, customUri)
        val customChannel = PrayerReminderScheduler.activeChannelId(context)
        assertTrue(customChannel != initialChannel)
        assertEquals(customUri, PrayerReminderScheduler.resolveSoundUri(context))

        PrayerReminderScheduler.updateNotificationRingtone(context, null)
        val silentChannel = PrayerReminderScheduler.activeChannelId(context)
        assertTrue(silentChannel != customChannel)
        assertEquals(null, PrayerReminderScheduler.resolveSoundUri(context))
        assertEquals("Silent", PrayerReminderScheduler.resolveRingtoneDisplayName(context))

        PrayerReminderScheduler.resetNotificationRingtoneToDefault(context)
        val resetChannel = PrayerReminderScheduler.activeChannelId(context)
        assertTrue(resetChannel != silentChannel)
        assertTrue(!com.example.reminders.LocalPreferencesCache.loadRingtone(context).customized)
    }

    @Test
    fun `local cache stores today prayer statuses for widgets and ignores stale dates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val log = com.example.data.PrayerLog(
            dateKey = "2026-12-25",
            statuses = Prayer.entries.associateWith {
                if (it == Prayer.FAJR || it == Prayer.DHUHR) com.example.data.PrayerStatus.ON_TIME
                else com.example.data.PrayerStatus.UNLOGGED
            }
        )
        com.example.reminders.LocalPreferencesCache.saveTodayLog(context, "2026-12-25", log)

        val sameDay = com.example.reminders.LocalPreferencesCache.loadTodayStatuses(context, "2026-12-25")
        assertEquals(com.example.data.PrayerStatus.ON_TIME, sameDay[Prayer.FAJR])
        assertEquals(com.example.data.PrayerStatus.ON_TIME, sameDay[Prayer.DHUHR])
        assertEquals(com.example.data.PrayerStatus.UNLOGGED, sameDay[Prayer.ASR])

        val nextDay = com.example.reminders.LocalPreferencesCache.loadTodayStatuses(context, "2026-12-26")
        assertTrue(nextDay.values.all { it == com.example.data.PrayerStatus.UNLOGGED })
    }

    @Test
    fun `onboarding tour flag defaults false and persists completion`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertTrue(!com.example.reminders.LocalPreferencesCache.hasCompletedTour(context))
        com.example.reminders.LocalPreferencesCache.setTourCompleted(context, true)
        assertTrue(com.example.reminders.LocalPreferencesCache.hasCompletedTour(context))
    }

    @Test
    fun `theme mode defaults to system and persists light and dark choices`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(
            com.example.data.AppThemeMode.SYSTEM,
            com.example.reminders.LocalPreferencesCache.loadThemeMode(context)
        )
        com.example.reminders.LocalPreferencesCache.saveThemeMode(context, com.example.data.AppThemeMode.DARK)
        assertEquals(
            com.example.data.AppThemeMode.DARK,
            com.example.reminders.LocalPreferencesCache.loadThemeMode(context)
        )
        com.example.reminders.LocalPreferencesCache.saveThemeMode(context, com.example.data.AppThemeMode.LIGHT)
        assertEquals(
            com.example.data.AppThemeMode.LIGHT,
            com.example.reminders.LocalPreferencesCache.loadThemeMode(context)
        )
    }

    @Test
    fun `excused day bridges streak and adjusts 30 day breakdown stats`() {
        val today = LocalDate.of(2026, 12, 25)
        val allOnTime = Prayer.entries.associateWith { com.example.data.PrayerStatus.ON_TIME }
        val allJamaah = Prayer.entries.associateWith { it == Prayer.FAJR || it == Prayer.MAGHRIB }
        val logs = mapOf(
            "2026-12-25" to com.example.data.PrayerLog(
                dateKey = "2026-12-25",
                statuses = allOnTime,
                jamaahFlags = allJamaah
            ),
            "2026-12-24" to com.example.data.PrayerLog(
                dateKey = "2026-12-24",
                excused = true
            ),
            "2026-12-23" to com.example.data.PrayerLog(
                dateKey = "2026-12-23",
                statuses = Prayer.entries.associateWith {
                    if (it == Prayer.ISHA) com.example.data.PrayerStatus.LATE
                    else com.example.data.PrayerStatus.ON_TIME
                }
            )
        )

        val metrics = com.example.domain.StreakCalculator.calculate(logs, today)
        assertEquals(2, metrics.currentStreak)
        assertEquals(2, metrics.bestStreak)
        assertEquals(1, metrics.excusedDaysLast30Days)
        assertEquals(145, metrics.possiblePrayersLast30Days)
        assertEquals(10, metrics.completedLast30Days)
        assertEquals(9, metrics.onTimeLast30Days)
        assertEquals(1, metrics.lateLast30Days)
        assertEquals(2, metrics.jamaahLast30Days)
        assertEquals(0, metrics.missedLast30Days)
    }

    @Test
    fun `stale notification cannot overwrite newer widget date`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val newerLog = com.example.data.PrayerLog(
            dateKey = "2026-12-26",
            statuses = Prayer.entries.associateWith {
                if (it == Prayer.DHUHR) com.example.data.PrayerStatus.ON_TIME
                else com.example.data.PrayerStatus.UNLOGGED
            }
        )
        com.example.reminders.LocalPreferencesCache.saveTodayLog(context, "2026-12-26", newerLog)

        com.example.reminders.LocalPreferencesCache.updateTodayPrayerStatus(
            context = context,
            dateKey = "2026-12-25",
            prayer = Prayer.FAJR,
            status = com.example.data.PrayerStatus.LATE,
            todayDateKey = "2026-12-26"
        )
        // Both the legacy call and an explicitly stale today key are protected.
        com.example.reminders.LocalPreferencesCache.updateTodayPrayerStatus(
            context = context,
            dateKey = "2026-12-25",
            prayer = Prayer.FAJR,
            status = com.example.data.PrayerStatus.LATE
        )
        com.example.reminders.LocalPreferencesCache.updateTodayPrayerStatus(
            context = context,
            dateKey = "2026-12-25",
            prayer = Prayer.FAJR,
            status = com.example.data.PrayerStatus.LATE,
            todayDateKey = "2026-12-25"
        )

        val statuses = com.example.reminders.LocalPreferencesCache.loadTodayStatuses(context, "2026-12-26")
        assertEquals(com.example.data.PrayerStatus.ON_TIME, statuses[Prayer.DHUHR])
        assertEquals(com.example.data.PrayerStatus.UNLOGGED, statuses[Prayer.FAJR])
    }

    @Test
    fun `snooze schedules independent alarm and quick action updates widget cache`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val before = Shadows.shadowOf(alarmManager).scheduledAlarms.size

        PrayerReminderScheduler.scheduleSnooze(
            context = context,
            prayer = Prayer.FAJR,
            formattedTime = "05:30 AM",
            dateKey = "2026-12-25",
            minutes = 15
        )
        val after = Shadows.shadowOf(alarmManager).scheduledAlarms.size
        assertEquals(before + 1, after)

        com.example.reminders.LocalPreferencesCache.updateTodayPrayerStatus(
            context = context,
            dateKey = "2026-12-25",
            prayer = Prayer.FAJR,
            status = com.example.data.PrayerStatus.LATE,
            todayDateKey = "2026-12-25"
        )
        val statuses = com.example.reminders.LocalPreferencesCache.loadTodayStatuses(context, "2026-12-25")
        assertEquals(com.example.data.PrayerStatus.LATE, statuses[Prayer.FAJR])
    }
}

