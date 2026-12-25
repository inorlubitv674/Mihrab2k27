package com.example.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.R
import com.example.data.MihrabRepository
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.data.QazaLedger
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import com.example.widget.MihrabWidgetUpdater
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/**
 * Handles quick action buttons on prayer reminder notifications:
 * - Mark On Time
 * - Mark Late
 * - Snooze 15m
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prayerKey = intent.getStringExtra(PrayerReminderScheduler.EXTRA_PRAYER_KEY)
        val prayer = prayerKey?.let { Prayer.fromKey(it) } ?: return
        val formattedTime = intent.getStringExtra(PrayerReminderScheduler.EXTRA_FORMATTED_TIME).orEmpty()
        val notificationId = intent.getIntExtra(
            PrayerReminderScheduler.EXTRA_NOTIFICATION_ID,
            prayer.ordinal + 3000
        )
        val cachedPrefs = LocalPreferencesCache.load(context)
        val zoneId = PrayerTimeCalculator.resolveZoneId(cachedPrefs?.timezoneId ?: "Asia/Riyadh")
        val todayKey = StreakCalculator.formatDateKey(LocalDate.now(zoneId))
        val dateKey = intent.getStringExtra(PrayerReminderScheduler.EXTRA_DATE_KEY)
            ?.let { StreakCalculator.parseDateKey(it) }
            ?.let { StreakCalculator.formatDateKey(it) }
            ?: todayKey

        // Always dismiss the notification immediately for crisp feedback
        NotificationManagerCompat.from(context).cancel(notificationId)

        when (intent.action) {
            ACTION_SNOOZE_15M -> {
                PrayerReminderScheduler.scheduleSnooze(
                    context = context,
                    prayer = prayer,
                    formattedTime = formattedTime,
                    dateKey = dateKey,
                    minutes = PrayerReminderScheduler.DEFAULT_SNOOZE_MINUTES
                )
            }
            ACTION_MARK_ON_TIME, ACTION_MARK_LATE -> {
                val targetStatus = if (intent.action == ACTION_MARK_ON_TIME) {
                    PrayerStatus.ON_TIME
                } else {
                    PrayerStatus.LATE
                }
                LocalPreferencesCache.updateTodayPrayerStatus(
                    context = context,
                    dateKey = dateKey,
                    prayer = prayer,
                    status = targetStatus,
                    todayDateKey = todayKey
                )
                runCatching { MihrabWidgetUpdater.updateAll(context) }

                val uid = Firebase.auth.currentUser?.uid ?: return
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        withTimeoutOrNull(8_000L) {
                            persistStatusToFirestore(appContext, uid, dateKey, prayer, targetStatus)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private suspend fun persistStatusToFirestore(
        context: Context,
        uid: String,
        dateKey: String,
        prayer: Prayer,
        targetStatus: PrayerStatus
    ) {
        val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
        val repository = MihrabRepository(db)

        val logRef = db.collection("users").document(uid).collection("prayerLogs").document(dateKey)
        val snap = runCatching { logRef.get().await() }.getOrNull()
        val existingLog = if (snap != null && snap.exists()) {
            val statusRaw = snap.get("statuses") as? Map<*, *>
            val jamaahRaw = snap.get("jamaahFlags") as? Map<*, *>
            val notesRaw = snap.get("notes") as? Map<*, *>
            PrayerLog(
                userId = uid,
                dateKey = dateKey,
                statuses = Prayer.entries.associateWith { p ->
                    PrayerStatus.safeValueOf(statusRaw?.get(p.key) as? String)
                },
                jamaahFlags = Prayer.entries.associateWith { p ->
                    (jamaahRaw?.get(p.key) as? Boolean) ?: false
                },
                excused = (snap.get("excused") as? Boolean) ?: false,
                notes = Prayer.entries.associateWith { p ->
                    ((notesRaw?.get(p.key) as? String) ?: "").take(PrayerLog.MAX_NOTE_LENGTH)
                }
            )
        } else {
            PrayerLog.emptyFor(uid, dateKey)
        }

        val prefsSnap = runCatching {
            db.collection("users").document(uid).collection("settings").document("preferences").get().await()
        }.getOrNull()
        val autoTrackQaza = (prefsSnap?.get("autoTrackQaza") as? Boolean) ?: true

        val ledgerSnap = runCatching {
            db.collection("users").document(uid).collection("qaza").document("ledger").get().await()
        }.getOrNull()
        val existingLedger = if (ledgerSnap != null && ledgerSnap.exists()) {
            val remRaw = ledgerSnap.get("remaining") as? Map<*, *>
            QazaLedger(
                userId = uid,
                remaining = Prayer.entries.associateWith { p ->
                    ((remRaw?.get(p.key) as? Number)?.toLong() ?: 0L)
                        .coerceIn(0L, MihrabRepository.MAX_QAZA_PER_PRAYER.toLong()).toInt()
                },
                totalMadeUp = ((ledgerSnap.get("totalMadeUp") as? Number)?.toLong() ?: 0L)
                    .coerceIn(0L, MihrabRepository.MAX_TOTAL_MADE_UP.toLong()).toInt()
            )
        } else {
            QazaLedger(userId = uid)
        }

        repository.setPrayerStatus(
            dateKey = dateKey,
            prayer = prayer,
            newStatus = targetStatus,
            autoTrackQaza = autoTrackQaza,
            previousStatus = existingLog.statusOf(prayer),
            displayedLog = existingLog,
            displayedLedger = existingLedger
        )
    }

    companion object {
        const val ACTION_MARK_ON_TIME = "com.example.ACTION_NOTIFICATION_MARK_ON_TIME"
        const val ACTION_MARK_LATE = "com.example.ACTION_NOTIFICATION_MARK_LATE"
        const val ACTION_SNOOZE_15M = "com.example.ACTION_NOTIFICATION_SNOOZE_15M"
    }
}
