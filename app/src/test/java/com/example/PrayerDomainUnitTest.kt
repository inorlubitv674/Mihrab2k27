package com.example

import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.HighLatRule
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.data.UserPreferences
import com.example.domain.CountryDefaults
import com.example.domain.PrayerTimeCalculator
import com.example.domain.QiblaCalculator
import com.example.domain.ReminderPlanner
import com.example.domain.StreakCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PrayerDomainUnitTest {

    @Test
    fun qiblaBearingMatchesKnownCities() {
        val london = QiblaCalculator.calculateBearing(51.5074, -0.1278)
        assertEquals(119.0, london, 1.5)

        val nyc = QiblaCalculator.calculateBearing(40.7128, -74.0060)
        assertEquals(58.5, nyc, 1.5)

        val karachi = QiblaCalculator.calculateBearing(24.8607, 67.0011)
        assertEquals(267.7, karachi, 1.5)

        val tokyo = QiblaCalculator.calculateBearing(35.6762, 139.6503)
        assertEquals(293.0, tokyo, 1.5)
    }

    @Test
    fun qiblaDeclinationAndAlignmentLockWorkCorrectly() {
        val adjusted = QiblaCalculator.applyDeclination(magneticHeadingDeg = 355.0, declinationDeg = 10.0f)
        assertEquals(5.0, adjusted, 0.001)

        assertTrue(QiblaCalculator.isAligned(trueHeadingDeg = 116.0, qiblaBearingDeg = 119.0))
        assertTrue(QiblaCalculator.isAligned(trueHeadingDeg = 358.0, qiblaBearingDeg = 2.0))
        assertFalse(QiblaCalculator.isAligned(trueHeadingDeg = 110.0, qiblaBearingDeg = 119.0))
    }

    @Test
    fun adhanProducesOrderedTimesAcrossMethodsAndHighLatitudes() {
        val makkah = UserPreferences(
            cityLabel = "Makkah",
            latitude = 21.4225,
            longitude = 39.8262,
            timezoneId = "Asia/Riyadh",
            calculationMethod = CalcMethod.UMM_AL_QURA,
            madhab = AsrSchool.SHAFI
        )
        val scheduleMakkah = PrayerTimeCalculator.calculate(LocalDate.of(2026, 6, 15), makkah)
        assertOrdered(scheduleMakkah.times)

        // London summer solstice with high-latitude rule should never fail or invert
        val london = UserPreferences(
            cityLabel = "London",
            latitude = 51.5074,
            longitude = -0.1278,
            timezoneId = "Europe/London",
            calculationMethod = CalcMethod.MWL,
            madhab = AsrSchool.SHAFI,
            highLatitudeRule = HighLatRule.SEVENTH_OF_THE_NIGHT
        )
        val scheduleLondon = PrayerTimeCalculator.calculate(LocalDate.of(2026, 6, 21), london)
        assertOrdered(scheduleLondon.times)

        // Karachi Hanafi Asr should be later than Shafi Asr
        val karachiShafi = UserPreferences(
            latitude = 24.8607, longitude = 67.0011, timezoneId = "Asia/Karachi",
            calculationMethod = CalcMethod.KARACHI, madhab = AsrSchool.SHAFI
        )
        val karachiHanafi = karachiShafi.copy(madhab = AsrSchool.HANAFI)
        val day = LocalDate.of(2026, 4, 10)
        assertTrue(
            PrayerTimeCalculator.calculate(day, karachiHanafi).timeFor(Prayer.ASR)
                .isAfter(PrayerTimeCalculator.calculate(day, karachiShafi).timeFor(Prayer.ASR))
        )

        // Per-prayer manual minute offset shifts Fajr by exactly +5 min
        val adjusted = karachiShafi.copy(prayerAdjustments = Prayer.entries.associateWith { if (it == Prayer.FAJR) 5 else 0 })
        val diffSeconds = PrayerTimeCalculator.calculate(day, adjusted).timeFor(Prayer.FAJR).epochSecond -
            PrayerTimeCalculator.calculate(day, karachiShafi).timeFor(Prayer.FAJR).epochSecond
        assertEquals(300L, diffSeconds)
    }

    @Test
    fun nextPrayerWrapsAcrossDayAndRespectsDstTimezone() {
        val nyc = UserPreferences(
            latitude = 40.7128,
            longitude = -74.0060,
            timezoneId = "America/New_York",
            calculationMethod = CalcMethod.ISNA
        )
        val lateNightUtc = Instant.parse("2026-07-01T03:55:00Z") // 11:55 PM EDT on June 30
        val next = PrayerTimeCalculator.nextPrayer(lateNightUtc, nyc)
        assertEquals(Prayer.FAJR, next.prayer)
        assertTrue(next.isTomorrow)
        assertEquals(ZoneId.of("America/New_York"), PrayerTimeCalculator.resolveZoneId("America/New_York"))
    }

    @Test
    fun streakCalculatorFollowsExplicitD3Definitions() {
        val today = LocalDate.of(2026, 12, 24)
        fun perfect(d: LocalDate) = PrayerLog(
            userId = "u1",
            dateKey = StreakCalculator.formatDateKey(d),
            statuses = Prayer.entries.associateWith { if (it == Prayer.ASR) PrayerStatus.LATE else PrayerStatus.ON_TIME },
            completedCount = 5
        )
        fun partial(d: LocalDate) = PrayerLog(
            userId = "u1",
            dateKey = StreakCalculator.formatDateKey(d),
            statuses = Prayer.entries.associateWith { if (it == Prayer.FAJR) PrayerStatus.ON_TIME else PrayerStatus.MISSED },
            completedCount = 1
        )

        // Perfect yesterday and 2 days before, today still unlogged -> active streak = 2
        val logs = mapOf(
            StreakCalculator.formatDateKey(today.minusDays(1)) to perfect(today.minusDays(1)),
            StreakCalculator.formatDateKey(today.minusDays(2)) to perfect(today.minusDays(2)),
            StreakCalculator.formatDateKey(today.minusDays(3)) to partial(today.minusDays(3)),
            // Earlier 3-day best run
            StreakCalculator.formatDateKey(today.minusDays(10)) to perfect(today.minusDays(10)),
            StreakCalculator.formatDateKey(today.minusDays(11)) to perfect(today.minusDays(11)),
            StreakCalculator.formatDateKey(today.minusDays(12)) to perfect(today.minusDays(12))
        )

        val metrics = StreakCalculator.calculate(logs, today)
        assertEquals(2, metrics.currentStreak)
        assertEquals(3, metrics.bestStreak)
        assertEquals(26, metrics.completedLast30Days)
        assertEquals(26f / 150f, metrics.completionRate30Days, 0.0001f)
        assertEquals(28, metrics.heatmapDays.size)
    }

    @Test
    fun reminderPlannerDoesNotSkipPrayerWhenEarlyWindowHasStarted() {
        val zone = ZoneId.of("UTC")
        val now = Instant.parse("2026-12-24T04:50:00Z")
        val todayPrayer = Instant.parse("2026-12-24T05:00:00Z")
        val tomorrowPrayer = Instant.parse("2026-12-25T05:00:00Z")

        val result = ReminderPlanner.nextTrigger(now, todayPrayer, tomorrowPrayer, 15, zone)

        assertEquals(todayPrayer, result.triggerAt)
        assertEquals(0, result.leadMinutes)
        assertEquals("2026-12-24", result.dateKey)
    }

    @Test
    fun reminderPlannerUsesEarlyTriggerAndCarriesPrayerDate() {
        val zone = ZoneId.of("UTC")
        val todayPrayer = Instant.parse("2026-12-24T05:00:00Z")
        val tomorrowPrayer = Instant.parse("2026-12-25T05:00:00Z")

        val early = ReminderPlanner.nextTrigger(
            Instant.parse("2026-12-24T04:00:00Z"),
            todayPrayer,
            tomorrowPrayer,
            15,
            zone
        )
        assertEquals(Instant.parse("2026-12-24T04:45:00Z"), early.triggerAt)
        assertEquals(15, early.leadMinutes)
        assertEquals("2026-12-24", early.dateKey)

        val nextDay = ReminderPlanner.nextTrigger(
            Instant.parse("2026-12-24T05:01:00Z"),
            todayPrayer,
            tomorrowPrayer,
            15,
            zone
        )
        assertEquals(Instant.parse("2026-12-25T04:45:00Z"), nextDay.triggerAt)
        assertEquals("2026-12-25", nextDay.dateKey)
    }

    @Test
    fun reminderPlannerUsesLocalPrayerDateNearMidnight() {
        val result = ReminderPlanner.nextTrigger(
            now = Instant.parse("2026-12-25T03:00:00Z"),
            todayPrayerTime = Instant.parse("2026-12-25T04:30:00Z"),
            tomorrowPrayerTime = Instant.parse("2026-12-26T04:30:00Z"),
            leadMinutes = 0,
            zoneId = ZoneId.of("America/New_York")
        )

        assertEquals("2026-12-24", result.dateKey)
        assertEquals(Instant.parse("2026-12-25T04:30:00Z"), result.triggerAt)
    }

    @Test
    fun reminderPlannerFallbackNeverReturnsPastTrigger() {
        val now = Instant.parse("2026-12-24T05:00:00Z")
        val result = ReminderPlanner.nextTrigger(
            now = now,
            todayPrayerTime = now.minusSeconds(3600),
            tomorrowPrayerTime = now.minusSeconds(1800),
            leadMinutes = 15,
            zoneId = ZoneId.of("UTC")
        )

        assertTrue(result.triggerAt.isAfter(now))
    }

    @Test
    fun countryDefaultsMapExpectedMethodsAndMadhabs() {
        assertEquals(CalcMethod.KARACHI, CountryDefaults.defaultsForCountry("PK").method)
        assertEquals(AsrSchool.HANAFI, CountryDefaults.defaultsForCountry("PK").madhab)
        assertEquals(CalcMethod.UMM_AL_QURA, CountryDefaults.defaultsForCountry("SA").method)
        assertEquals(CalcMethod.ISNA, CountryDefaults.defaultsForCountry("US").method)
        assertEquals(CalcMethod.EGYPTIAN, CountryDefaults.defaultsForCountry("EG").method)
        assertEquals(CalcMethod.MWL, CountryDefaults.defaultsForCountry("GB").method)
    }

    private fun assertOrdered(times: Map<Prayer, Instant>) {
        assertTrue(times.getValue(Prayer.FAJR).isBefore(times.getValue(Prayer.DHUHR)))
        assertTrue(times.getValue(Prayer.DHUHR).isBefore(times.getValue(Prayer.ASR)))
        assertTrue(times.getValue(Prayer.ASR).isBefore(times.getValue(Prayer.MAGHRIB)))
        assertTrue(times.getValue(Prayer.MAGHRIB).isBefore(times.getValue(Prayer.ISHA)))
    }
}
