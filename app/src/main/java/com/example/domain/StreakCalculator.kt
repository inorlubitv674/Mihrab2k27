package com.example.domain

import com.example.data.Prayer
import com.example.data.PrayerLog
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class HeatmapDay(
    val date: LocalDate,
    val dateKey: String,
    val completedCount: Int,
    val isToday: Boolean,
    val isFuture: Boolean
)

data class StreakMetrics(
    val currentStreak: Int,
    val bestStreak: Int,
    val completedLast30Days: Int,
    val completionRate30Days: Float,
    val perfectDaysTotal: Int,
    val heatmapDays: List<HeatmapDay>
)

object StreakCalculator {
    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun formatDateKey(date: LocalDate): String = date.format(DATE_FORMATTER)

    fun parseDateKey(dateKey: String): LocalDate? = try {
        LocalDate.parse(dateKey, DATE_FORMATTER)
    } catch (_: Exception) {
        null
    }

    /**
     * Computes streak & heatmap metrics per Mihrab D3 definitions:
     * - Done = ON_TIME or LATE (MISSED / UNLOGGED do not count)
     * - Perfect day = all 5 prayers done
     * - Current streak = consecutive perfect days ending today (or yesterday if today isn't 5/5 yet)
     * - Best streak = longest contiguous run of perfect days across history
     * - 30-day completion rate = total prayers done in last 30 days / 150
     */
    fun calculate(
        logsByDateKey: Map<String, PrayerLog>,
        today: LocalDate
    ): StreakMetrics {
        fun completedCountFor(date: LocalDate): Int {
            val log = logsByDateKey[formatDateKey(date)] ?: return 0
            return PrayerLog.computeCompletedCount(log.statuses)
        }

        // Current streak ending today, or yesterday if today is not yet complete
        var currentStreak = 0
        val startDay = if (completedCountFor(today) == Prayer.entries.size) {
            today
        } else {
            today.minusDays(1)
        }
        var cursor = startDay
        while (completedCountFor(cursor) == Prayer.entries.size) {
            currentStreak++
            cursor = cursor.minusDays(1)
            if (currentStreak > 3650) break // defensive guard
        }

        // Best streak across all loaded logs
        val perfectDates = logsByDateKey.values
            .filter { PrayerLog.computeCompletedCount(it.statuses) == Prayer.entries.size }
            .mapNotNull { parseDateKey(it.dateKey) }
            .sorted()

        var bestStreak = 0
        var run = 0
        var prevDate: LocalDate? = null
        for (date in perfectDates) {
            run = if (prevDate != null && prevDate.plusDays(1) == date) {
                run + 1
            } else {
                1
            }
            if (run > bestStreak) bestStreak = run
            prevDate = date
        }

        // 30-day completion rate (inclusive of today: today - 29 .. today)
        var done30 = 0
        for (i in 0 until 30) {
            done30 += completedCountFor(today.minusDays(i.toLong()))
        }
        val rate30 = (done30 / 150f).coerceIn(0f, 1f)

        // 28-day heatmap (4 rows x 7 columns, ending today)
        val heatmap = (27 downTo 0).map { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            val key = formatDateKey(date)
            HeatmapDay(
                date = date,
                dateKey = key,
                completedCount = completedCountFor(date),
                isToday = date == today,
                isFuture = date.isAfter(today)
            )
        }

        return StreakMetrics(
            currentStreak = currentStreak,
            bestStreak = bestStreak,
            completedLast30Days = done30,
            completionRate30Days = rate30,
            perfectDaysTotal = perfectDates.size,
            heatmapDays = heatmap
        )
    }

    /**
     * Computes prayer breakdown counts over the past 30 days for the optional Qaza planner.
     */
    fun missedBreakdownLast30Days(
        logsByDateKey: Map<String, PrayerLog>,
        today: LocalDate
    ): Map<Prayer, Int> {
        val counts = mutableMapOf<Prayer, Int>()
        Prayer.entries.forEach { counts[it] = 0 }
        for (i in 0 until 30) {
            val log = logsByDateKey[formatDateKey(today.minusDays(i.toLong()))] ?: continue
            Prayer.entries.forEach { prayer ->
                if (!log.statusOf(prayer).countsAsDone &&
                    log.statusOf(prayer) != com.example.data.PrayerStatus.UNLOGGED
                ) {
                    counts[prayer] = (counts[prayer] ?: 0) + 1
                }
            }
        }
        return counts
    }
}
