package com.example.domain

import com.batoulapps.adhan2.CalculationMethod
import com.batoulapps.adhan2.Coordinates
import com.batoulapps.adhan2.HighLatitudeRule
import com.batoulapps.adhan2.Madhab
import com.batoulapps.adhan2.PrayerAdjustments
import com.batoulapps.adhan2.PrayerTimes
import com.batoulapps.adhan2.data.DateComponents
import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.HighLatRule
import com.example.data.Prayer
import com.example.data.UserPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class DailyPrayerSchedule(
    val date: LocalDate,
    val zoneId: ZoneId,
    val hijri: HijriDateInfo,
    val sunrise: Instant,
    val times: Map<Prayer, Instant>
) {
    fun timeFor(prayer: Prayer): Instant = times.getValue(prayer)
}

data class NextPrayerInfo(
    val prayer: Prayer,
    val triggerAt: Instant,
    val isTomorrow: Boolean
)

object PrayerTimeCalculator {
    private val TIME_FORMATTER_12H: DateTimeFormatter =
        DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private const val THIRTY_MINUTES_SECONDS = 30L * 60L

    fun resolveZoneId(timezoneId: String?): ZoneId {
        if (timezoneId.isNullOrBlank()) return ZoneId.systemDefault()
        return try {
            ZoneId.of(timezoneId)
        } catch (_: Exception) {
            ZoneId.systemDefault()
        }
    }

    /**
     * Computes prayer times for the given local solar date using Adhan2, applying:
     * - Calculation method & Asr madhab
     * - High-latitude rule
     * - Per-prayer manual minute adjustments
     * - Conditional Umm al-Qura +30 min Isha adjustment during Ramadan
     */
    fun calculate(date: LocalDate, prefs: UserPreferences): DailyPrayerSchedule {
        val zoneId = resolveZoneId(prefs.timezoneId)
        val hijri = HijriCalendarHelper.toHijri(date, zoneId, prefs.hijriOffsetDays)
        val coords = Coordinates(
            prefs.latitude.coerceIn(-90.0, 90.0),
            prefs.longitude.coerceIn(-180.0, 180.0)
        )
        val baseParams = when (prefs.calculationMethod) {
            CalcMethod.MWL -> CalculationMethod.MUSLIM_WORLD_LEAGUE.parameters
            CalcMethod.ISNA -> CalculationMethod.NORTH_AMERICA.parameters
            CalcMethod.UMM_AL_QURA -> CalculationMethod.UMM_AL_QURA.parameters
            CalcMethod.EGYPTIAN -> CalculationMethod.EGYPTIAN.parameters
            CalcMethod.KARACHI -> CalculationMethod.KARACHI.parameters
        }
        val adhanMadhab = when (prefs.madhab) {
            AsrSchool.SHAFI -> Madhab.SHAFI
            AsrSchool.HANAFI -> Madhab.HANAFI
        }
        val adhanHighLat = when (prefs.highLatitudeRule) {
            HighLatRule.MIDDLE_OF_THE_NIGHT -> HighLatitudeRule.MIDDLE_OF_THE_NIGHT
            HighLatRule.SEVENTH_OF_THE_NIGHT -> HighLatitudeRule.SEVENTH_OF_THE_NIGHT
            HighLatRule.TWILIGHT_ANGLE -> HighLatitudeRule.TWILIGHT_ANGLE
        }
        val adjustments = PrayerAdjustments(
            fajr = prefs.adjustmentFor(Prayer.FAJR),
            sunrise = 0,
            dhuhr = prefs.adjustmentFor(Prayer.DHUHR),
            asr = prefs.adjustmentFor(Prayer.ASR),
            maghrib = prefs.adjustmentFor(Prayer.MAGHRIB),
            isha = prefs.adjustmentFor(Prayer.ISHA)
        )
        val params = baseParams.copy(
            madhab = adhanMadhab,
            highLatitudeRule = adhanHighLat,
            prayerAdjustments = adjustments
        )
        val dc = DateComponents(date.year, date.monthValue, date.dayOfMonth)
        val prayerTimes = PrayerTimes(coords, dc, params)

        val fajr = Instant.ofEpochMilli(prayerTimes.fajr.toEpochMilliseconds())
        val sunrise = Instant.ofEpochMilli(prayerTimes.sunrise.toEpochMilliseconds())
        val dhuhr = Instant.ofEpochMilli(prayerTimes.dhuhr.toEpochMilliseconds())
        val asr = Instant.ofEpochMilli(prayerTimes.asr.toEpochMilliseconds())
        val maghrib = Instant.ofEpochMilli(prayerTimes.maghrib.toEpochMilliseconds())
        var isha = Instant.ofEpochMilli(prayerTimes.isha.toEpochMilliseconds())

        // Umm al-Qura Ramadan adjustment (+30 min Isha) is not automatic in Adhan
        if (prefs.calculationMethod == CalcMethod.UMM_AL_QURA && hijri.isRamadan) {
            isha = isha.plusSeconds(THIRTY_MINUTES_SECONDS)
        }

        return DailyPrayerSchedule(
            date = date,
            zoneId = zoneId,
            hijri = hijri,
            sunrise = sunrise,
            times = mapOf(
                Prayer.FAJR to fajr,
                Prayer.DHUHR to dhuhr,
                Prayer.ASR to asr,
                Prayer.MAGHRIB to maghrib,
                Prayer.ISHA to isha
            )
        )
    }

    fun nextPrayer(now: Instant, prefs: UserPreferences): NextPrayerInfo {
        val zoneId = resolveZoneId(prefs.timezoneId)
        val today = now.atZone(zoneId).toLocalDate()
        val todaySchedule = calculate(today, prefs)
        for (prayer in Prayer.entries) {
            val time = todaySchedule.timeFor(prayer)
            if (time.isAfter(now)) {
                return NextPrayerInfo(prayer = prayer, triggerAt = time, isTomorrow = false)
            }
        }
        val tomorrowSchedule = calculate(today.plusDays(1), prefs)
        return NextPrayerInfo(
            prayer = Prayer.FAJR,
            triggerAt = tomorrowSchedule.timeFor(Prayer.FAJR),
            isTomorrow = true
        )
    }

    fun formatLocalTime(instant: Instant, zoneId: ZoneId): String =
        instant.atZone(zoneId).toLocalTime().format(TIME_FORMATTER_12H)

    fun formatCountdown(now: Instant, target: Instant): String {
        val totalSeconds = (target.epochSecond - now.epochSecond).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.getDefault(), "%dh %02dm %02ds", hours, minutes, seconds)
        } else {
            String.format(Locale.getDefault(), "%02dm %02ds", minutes, seconds)
        }
    }
}
