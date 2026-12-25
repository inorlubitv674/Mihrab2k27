package com.example.domain

import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class HeatmapDay(
    val date: LocalDate,
    val dateKey: String,
    val completedCount: Int,
    val isExcused: Boolean = false,
    val isToday: Boolean,
    val isFuture: Boolean
)

data class StreakMetrics(
    val currentStreak: Int,
    val bestStreak: Int,
    val completedLast30Days: Int,
    val possiblePrayersLast30Days: Int,
    val completionRate30Days: Float,
    val onTimeLast30Days: Int,
    val lateLast30Days: Int,
    val missedLast30Days: Int,
    val jamaahLast30Days: Int,
    val excusedDaysLast30Days: Int,
    val perfectDaysTotal: Int,
    val heatmapDays: List<HeatmapDay>
) {
    val onTimeRate30Days: Float
        get() = if (completedLast30Days > 0) (onTimeLast30Days.toFloat() / completedLast30Days).coerceIn(0f, 1f) else 0f

    val jamaahRate30Days: Float
        get() = if (completedLast30Days > 0) (jamaahLast30Days.toFloat() / completedLast30Days).coerceIn(0f, 1f) else 0f
}

object StreakCalculator {
    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun formatDateKey(date: LocalDate): String = date.format(DATE_FORMATTER)

    fun parseDateKey(dateKey: String): LocalDate? = try {
        LocalDate.parse(dateKey, DATE_FORMATTER)
    } catch (_: Exception) {
        null
    }

    /**
     * Computes streak & heatmap metrics with excused-day protection:
     * - Done = ON_TIME or LATE (MISSED / UNLOGGED do not count)
     * - Perfect day = all 5 prayers done
     * - Excused day = travel/excused protection; bridges streaks without breaking
     *   and is excluded from the 30-day completion denominator.
     * - Current streak = consecutive perfect days bridged across excused days ending
     *   today (or yesterday if today isn't 5/5 yet).
     */
    fun calculate(
        logsByDateKey: Map<String, PrayerLog>,
        today: LocalDate
    ): StreakMetrics {
        fun logFor(date: LocalDate): PrayerLog? = logsByDateKey[formatDateKey(date)]
        fun completedCountFor(date: LocalDate): Int {
            val log = logFor(date) ?: return 0
            return PrayerLog.computeCompletedCount(log.statuses)
        }
        fun isExcused(date: LocalDate): Boolean = logFor(date)?.excused == true

        // Current streak ending today, or yesterday if today is not yet complete/excused
        var currentStreak = 0
        val startDay = if (completedCountFor(today) == Prayer.entries.size) {
            today
        } else {
            today.minusDays(1)
        }
        var cursor = startDay
        var guard = 0
        while (guard < 3650) {
            guard++
            val done = completedCountFor(cursor)
            val excused = isExcused(cursor)
            when {
                done == Prayer.entries.size -> {
                    currentStreak++
                    cursor = cursor.minusDays(1)
                }
                excused -> {
                    // Bridge across excused days without incrementing or breaking the streak
                    cursor = cursor.minusDays(1)
                }
                else -> break
            }
        }

        // Best streak across all loaded logs, bridging across excused dates
        val datedLogs = logsByDateKey.values
            .mapNotNull { log -> parseDateKey(log.dateKey)?.let { it to log } }
            .sortedBy { it.first }
        val logMapByDate = datedLogs.associate { it.first to it.second }

        val perfectDates = datedLogs
            .filter { (_, log) -> PrayerLog.computeCompletedCount(log.statuses) == Prayer.entries.size }
            .map { it.first }

        var bestStreak = 0
        if (datedLogs.isNotEmpty()) {
            val earliest = datedLogs.first().first
            val latest = datedLogs.last().first
            var run = 0
            var d = earliest
            var walkGuard = 0
            while (!d.isAfter(latest) && walkGuard < 5000) {
                walkGuard++
                val log = logMapByDate[d]
                val done = if (log != null) PrayerLog.computeCompletedCount(log.statuses) else 0
                val excused = log?.excused == true
                when {
                    done == Prayer.entries.size -> {
                        run++
                        if (run > bestStreak) bestStreak = run
                    }
                    excused -> {
                        // preserve active run across excused day
                    }
                    else -> run = 0
                }
                d = d.plusDays(1)
            }
        }

        // 30-day breakdown (inclusive of today: today - 29 .. today)
        var done30 = 0
        var onTime30 = 0
        var late30 = 0
        var missed30 = 0
        var jamaah30 = 0
        var excused30 = 0
        for (i in 0 until 30) {
            val log = logFor(today.minusDays(i.toLong())) ?: continue
            if (log.excused) {
                excused30++
                continue
            }
            Prayer.entries.forEach { prayer ->
                when (log.statusOf(prayer)) {
                    PrayerStatus.ON_TIME -> {
                        onTime30++
                        done30++
                    }
                    PrayerStatus.LATE -> {
                        late30++
                        done30++
                    }
                    PrayerStatus.MISSED -> missed30++
                    PrayerStatus.UNLOGGED -> {}
                }
                if (log.statusOf(prayer).countsAsDone && log.isJamaah(prayer)) {
                    jamaah30++
                }
            }
        }
        val nonExcusedDays = (30 - excused30).coerceAtLeast(0)
        val possible30 = nonExcusedDays * Prayer.entries.size
        val rate30 = if (possible30 > 0) (done30.toFloat() / possible30).coerceIn(0f, 1f) else 0f

        // 28-day heatmap (4 rows x 7 columns, ending today)
        val heatmap = (27 downTo 0).map { daysAgo ->
            val date = today.minusDays(daysAgo.toLong())
            val key = formatDateKey(date)
            HeatmapDay(
                date = date,
                dateKey = key,
                completedCount = completedCountFor(date),
                isExcused = isExcused(date),
                isToday = date == today,
                isFuture = date.isAfter(today)
            )
        }

        return StreakMetrics(
            currentStreak = currentStreak,
            bestStreak = bestStreak,
            completedLast30Days = done30,
            possiblePrayersLast30Days = possible30,
            completionRate30Days = rate30,
            onTimeLast30Days = onTime30,
            lateLast30Days = late30,
            missedLast30Days = missed30,
            jamaahLast30Days = jamaah30,
            excusedDaysLast30Days = excused30,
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
            if (log.excused) continue
            Prayer.entries.forEach { prayer ->
                if (!log.statusOf(prayer).countsAsDone &&
                    log.statusOf(prayer) != PrayerStatus.UNLOGGED
                ) {
                    counts[prayer] = (counts[prayer] ?: 0) + 1
                }
            }
        }
        return counts
    }
}
