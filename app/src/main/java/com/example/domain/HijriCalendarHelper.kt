package com.example.domain

import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone as IcuTimeZone
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Date

data class HijriDateInfo(
    val day: Int,
    val monthNumber: Int, // 1..12 (9 = Ramadan)
    val monthName: String,
    val year: Int
) {
    val isRamadan: Boolean get() = monthNumber == 9
    fun formatted(): String = "$day $monthName $year AH"
}

object HijriCalendarHelper {
    private val MONTH_NAMES = listOf(
        "Muharram",
        "Safar",
        "Rabi' al-Awwal",
        "Rabi' al-Thani",
        "Jumada al-Ula",
        "Jumada al-Thani",
        "Rajab",
        "Sha'ban",
        "Ramadan",
        "Shawwal",
        "Dhu al-Qi'dah",
        "Dhu al-Hijjah"
    )

    /**
     * Converts a local Gregorian date to Hijri using API-24 native ICU IslamicCalendar
     * configured for Umm al-Qura with an optional user moon-sighting offset (-2..+2 days).
     */
    fun toHijri(date: LocalDate, zoneId: ZoneId, offsetDays: Int = 0): HijriDateInfo {
        val safeOffset = offsetDays.coerceIn(-2, 2)
        val adjustedDate = date.plusDays(safeOffset.toLong())
        val instant = adjustedDate.atStartOfDay(zoneId).plusHours(12).toInstant()

        val calendar = IslamicCalendar(IcuTimeZone.getTimeZone(zoneId.id)).apply {
            calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
            time = Date.from(instant)
        }

        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val monthZeroBased = calendar.get(Calendar.MONTH).coerceIn(0, 11)
        val year = calendar.get(Calendar.YEAR)

        return HijriDateInfo(
            day = day,
            monthNumber = monthZeroBased + 1,
            monthName = MONTH_NAMES[monthZeroBased],
            year = year
        )
    }

    fun isRamadan(date: LocalDate, zoneId: ZoneId, offsetDays: Int = 0): Boolean =
        toHijri(date, zoneId, offsetDays).isRamadan
}
