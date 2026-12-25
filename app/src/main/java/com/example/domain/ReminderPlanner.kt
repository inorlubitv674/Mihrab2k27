package com.example.domain

import java.time.Instant
import java.time.ZoneId

/** A concrete reminder alarm and the prayer date it belongs to. */
data class ReminderTrigger(
    val prayerTime: Instant,
    val triggerAt: Instant,
    val leadMinutes: Int,
    val dateKey: String
)

/**
 * Selects the next reminder without losing a prayer whose early-notification
 * window has already started. If the early trigger is in the past but the prayer
 * is still upcoming, the reminder is moved to the prayer time with zero lead.
 * This also prevents ReminderReceiver's reschedule pass from creating a loop of
 * immediate alarms.
 */
object ReminderPlanner {
    fun nextTrigger(
        now: Instant,
        todayPrayerTime: Instant,
        tomorrowPrayerTime: Instant,
        leadMinutes: Int,
        zoneId: ZoneId
    ): ReminderTrigger {
        val safeLeadMinutes = leadMinutes.coerceAtLeast(0)
        val leadSeconds = safeLeadMinutes * 60L
        val todayTrigger = todayPrayerTime.minusSeconds(leadSeconds)

        if (todayTrigger.isAfter(now)) {
            return ReminderTrigger(
                prayerTime = todayPrayerTime,
                triggerAt = todayTrigger,
                leadMinutes = safeLeadMinutes,
                dateKey = dateKey(todayPrayerTime, zoneId)
            )
        }

        if (todayPrayerTime.isAfter(now)) {
            return ReminderTrigger(
                prayerTime = todayPrayerTime,
                triggerAt = todayPrayerTime,
                leadMinutes = 0,
                dateKey = dateKey(todayPrayerTime, zoneId)
            )
        }

        val tomorrowTrigger = tomorrowPrayerTime.minusSeconds(leadSeconds)
        return if (tomorrowTrigger.isAfter(now)) {
            ReminderTrigger(
                prayerTime = tomorrowPrayerTime,
                triggerAt = tomorrowTrigger,
                leadMinutes = safeLeadMinutes,
                dateKey = dateKey(tomorrowPrayerTime, zoneId)
            )
        } else {
            // Calculated prayer times are on consecutive local dates, so this is
            // only a defensive fallback for invalid/skewed input. Never schedule
            // an already-past alarm, which Android would fire immediately.
            val fallbackTime = if (tomorrowPrayerTime.isAfter(now)) {
                tomorrowPrayerTime
            } else {
                now.plusSeconds(1)
            }
            ReminderTrigger(
                prayerTime = fallbackTime,
                triggerAt = fallbackTime,
                leadMinutes = 0,
                dateKey = dateKey(fallbackTime, zoneId)
            )
        }
    }

    private fun dateKey(prayerTime: Instant, zoneId: ZoneId): String =
        prayerTime.atZone(zoneId).toLocalDate().toString()
}
