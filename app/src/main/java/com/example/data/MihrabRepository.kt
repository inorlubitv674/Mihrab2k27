package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Firestore data layer.
 *
 * Performance contract: every write uses latency-compensated `set(..., merge)`
 * (or a [com.google.firebase.firestore.WriteBatch] of merges) instead of
 * `runTransaction`. Transactions have no latency compensation — the UI only
 * updates after a server round-trip (and possible retries), which is the
 * 5–10s checkbox lag. Merge-sets are applied to the local cache immediately,
 * so `snapshots()` emits the new value in the same frame while the server
 * sync happens in the background. Single-field nested merges also avoid
 * read-modify-write of whole documents, so rapid taps never contend.
 *
 * Callers (ViewModel) pass the *displayed* previous values so deltas
 * (Qaza, Tasbih wrap) are computed without any server read.
 */
class MihrabRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun userRoot(uid: String) = db.collection("users").document(uid)
    private fun prefsRef(uid: String) = userRoot(uid).collection("settings").document("preferences")
    private fun logsCol(uid: String) = userRoot(uid).collection("prayerLogs")
    private fun ledgerRef(uid: String) = userRoot(uid).collection("qaza").document("ledger")
    private fun tasbihRef(uid: String) = userRoot(uid).collection("tasbih").document("state")

    private fun <T> Flow<T>.logFirestoreErrors(
        uid: String,
        operation: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        if (error is CancellationException) throw error
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operation, path)
        }
        throw error
    }

    fun observePreferences(): Flow<UserPreferences> = flow {
        val uid = requireUserId()
        val path = prefsRef(uid).path
        emitAll(
            prefsRef(uid).snapshots()
                .map { snap -> parsePreferences(snap, uid) }
                .logFirestoreErrors(uid, OperationType.GET, path)
                // Parsing (map building, coercions) is pure CPU work — keep it
                // off the main thread so snapshot bursts never drop frames.
                .flowOn(Dispatchers.Default)
        )
    }

    fun observePrayerLogs(): Flow<Map<String, PrayerLog>> = flow {
        val uid = requireUserId()
        val path = logsCol(uid).path
        emitAll(
            logsCol(uid).snapshots()
                .map { querySnap ->
                    querySnap.documents.mapNotNull { doc ->
                        val log = parsePrayerLog(doc, uid)
                        if (log.dateKey.isNotBlank()) log.dateKey to log else null
                    }.toMap()
                }
                .logFirestoreErrors(uid, OperationType.LIST, path)
                .flowOn(Dispatchers.Default)
        )
    }

    fun observeQazaLedger(): Flow<QazaLedger> = flow {
        val uid = requireUserId()
        val path = ledgerRef(uid).path
        emitAll(
            ledgerRef(uid).snapshots()
                .map { snap -> parseQazaLedger(snap, uid) }
                .logFirestoreErrors(uid, OperationType.GET, path)
                .flowOn(Dispatchers.Default)
        )
    }

    fun observeTasbihState(): Flow<TasbihState> = flow {
        val uid = requireUserId()
        val path = tasbihRef(uid).path
        emitAll(
            tasbihRef(uid).snapshots()
                .map { snap -> parseTasbihState(snap, uid) }
                .logFirestoreErrors(uid, OperationType.GET, path)
                .flowOn(Dispatchers.Default)
        )
    }

    suspend fun savePreferences(prefs: UserPreferences): Result<Unit> {
        var path = "users/unauthenticated/settings/preferences"
        return try {
            val uid = requireUserId()
            val ref = prefsRef(uid)
            path = ref.path
            val safeCity = prefs.cityLabel.trim().ifBlank { "Makkah, Saudi Arabia" }.take(80)
            val safeTz = prefs.timezoneId.trim().ifBlank { "UTC" }.take(64)
            val safeCountry = prefs.countryCode.trim().uppercase().take(8)
            val safeLead = if (prefs.leadTimeMinutes in listOf(0, 10, 15)) prefs.leadTimeMinutes else 0
            val adjMap = Prayer.entries.associate { it.key to prefs.adjustmentFor(it) }
            val remMap = Prayer.entries.associate { it.key to prefs.isReminderOn(it) }

            // Single latency-compensated merge — no read, no transaction.
            // `createdAt` is intentionally omitted: merge-writes must not
            // overwrite the original creation timestamp on every save.
            ref.set(
                mapOf(
                    "userId" to uid,
                    "locationMode" to prefs.locationMode.name,
                    "cityLabel" to safeCity,
                    "latitude" to prefs.latitude.coerceIn(-90.0, 90.0),
                    "longitude" to prefs.longitude.coerceIn(-180.0, 180.0),
                    "timezoneId" to safeTz,
                    "countryCode" to safeCountry,
                    "calculationMethod" to prefs.calculationMethod.name,
                    "madhab" to prefs.madhab.name,
                    "highLatitudeRule" to prefs.highLatitudeRule.name,
                    "prayerAdjustments" to adjMap,
                    "hijriOffsetDays" to prefs.hijriOffsetDays.coerceIn(-2, 2),
                    "autoTrackQaza" to prefs.autoTrackQaza,
                    "remindersEnabled" to prefs.remindersEnabled,
                    "perPrayerReminders" to remMap,
                    "leadTimeMinutes" to safeLead,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Marks a prayer status with a latency-compensated merge and, when
     * [autoTrackQaza] is enabled, applies the MISSED delta to the Qaza ledger
     * via `FieldValue.increment` in the same atomic batch. [previousStatus]
     * is the currently displayed status (supplied by the ViewModel's
     * optimistic state) so no server read is needed to compute the delta.
     * Returns the applied Qaza delta (+1 / -1 / 0).
     */
    suspend fun setPrayerStatus(
        dateKey: String,
        prayer: Prayer,
        newStatus: PrayerStatus,
        autoTrackQaza: Boolean,
        previousStatus: PrayerStatus
    ): Result<Int> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            val qazaRef = ledgerRef(uid)
            path = logRef.path

            val becameMissed = previousStatus != PrayerStatus.MISSED && newStatus == PrayerStatus.MISSED
            val leftMissed = previousStatus == PrayerStatus.MISSED && newStatus != PrayerStatus.MISSED
            val qazaDelta = when {
                !autoTrackQaza -> 0
                becameMissed -> 1
                leftMissed -> -1
                else -> 0
            }

            // Nested single-key merge: creates the doc if needed, preserves
            // every other prayer's status/jamaah without reading the doc.
            // `completedCount` is not written — parsers recompute it from
            // `statuses`, so a stale stored value can never drift.
            val logFields = mutableMapOf<String, Any>(
                "userId" to uid,
                "dateKey" to dateKey,
                "statuses" to mapOf(prayer.key to newStatus.name),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!newStatus.countsAsDone) {
                logFields["jamaahFlags"] = mapOf(prayer.key to false)
            }

            val batch = db.batch()
            batch.set(logRef, logFields, SetOptions.merge())
            if (qazaDelta != 0) {
                batch.set(
                    qazaRef,
                    mapOf(
                        "userId" to uid,
                        "remaining" to mapOf(prayer.key to FieldValue.increment(qazaDelta.toLong())),
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
            }
            batch.commit().await()

            Result.success(qazaDelta)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Toggles Jama'ah with a latency-compensated merge. When turning Jama'ah
     * on for a prayer that isn't done yet, the status becomes ON_TIME
     * (mirrors the previous transaction semantics). [previousStatus] is the
     * displayed status from the ViewModel.
     */
    suspend fun toggleJamaah(
        dateKey: String,
        prayer: Prayer,
        isJamaah: Boolean,
        previousStatus: PrayerStatus
    ): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "dateKey" to dateKey,
                "jamaahFlags" to mapOf(prayer.key to isJamaah),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isJamaah && !previousStatus.countsAsDone) {
                fields["statuses"] = mapOf(prayer.key to PrayerStatus.ON_TIME.name)
            }
            logRef.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Adjusts one Qaza counter with `FieldValue.increment`. [currentCount] /
     * [currentTotalMadeUp] are the displayed values (ViewModel) used only to
     * clamp the delta at 0 and to compute how many were made up — no read.
     */
    suspend fun adjustQaza(
        prayer: Prayer,
        delta: Int,
        countAsMadeUp: Boolean,
        currentCount: Int,
        currentTotalMadeUp: Int
    ): Result<Unit> {
        var path = "users/unauthenticated/qaza/ledger"
        return try {
            val uid = requireUserId()
            val ref = ledgerRef(uid)
            path = ref.path

            val oldCount = currentCount.coerceIn(0, MAX_QAZA_PER_PRAYER)
            val newCount = (oldCount + delta).coerceIn(0, MAX_QAZA_PER_PRAYER)
            val appliedDelta = newCount - oldCount
            if (appliedDelta == 0) return Result.success(Unit)
            val actualRemoved = (oldCount - newCount).coerceAtLeast(0)
            val madeUpDelta = if (countAsMadeUp && actualRemoved > 0) actualRemoved else 0

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "remaining" to mapOf(prayer.key to FieldValue.increment(appliedDelta.toLong())),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (madeUpDelta != 0) {
                // Clamp totalMadeUp at MAX on the client; the server value is
                // also coerced on read, so a concurrent overflow self-heals.
                val nextMadeUp = (currentTotalMadeUp + madeUpDelta).coerceIn(0, MAX_TOTAL_MADE_UP)
                val appliedMadeUp = nextMadeUp - currentTotalMadeUp.coerceIn(0, MAX_TOTAL_MADE_UP)
                if (appliedMadeUp != 0) {
                    fields["totalMadeUp"] = FieldValue.increment(appliedMadeUp.toLong())
                }
            }
            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setQazaBacklog(counts: Map<Prayer, Int>): Result<Unit> {
        var path = "users/unauthenticated/qaza/ledger"
        return try {
            val uid = requireUserId()
            val ref = ledgerRef(uid)
            path = ref.path
            val remMap = Prayer.entries.associate { it.key to (counts[it] ?: 0).coerceIn(0, MAX_QAZA_PER_PRAYER) }

            ref.set(
                mapOf(
                    "userId" to uid,
                    "remaining" to remMap,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Increments the Tasbih counter with `FieldValue.increment` merges —
     * no transaction, so every tap updates instantly via latency
     * compensation. [currentCount] / [targetCount] are the displayed values
     * used to detect the round wrap. Returns true when a round completed.
     */
    suspend fun incrementTasbih(targetCount: Int, currentCount: Int): Result<Boolean> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path

            val target = targetCount.coerceIn(1, 10_000)
            val roundDone = (currentCount + 1) >= target

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "targetCount" to target,
                "lifetimeTotal" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (roundDone) {
                fields["currentCount"] = 0
                fields["roundsCompleted"] = FieldValue.increment(1L)
            } else {
                fields["currentCount"] = FieldValue.increment(1L)
            }
            ref.set(fields, SetOptions.merge()).await()

            Result.success(roundDone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun selectTasbihPreset(preset: TasbihPreset): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path
            val safeTarget = preset.target.coerceIn(1, 10_000)
            ref.set(
                mapOf(
                    "userId" to uid,
                    "selectedPresetId" to preset.id.take(64),
                    "currentCount" to 0,
                    "targetCount" to safeTarget,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun resetTasbihCount(): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path
            // Merge-zero: preserves lifetimeTotal and presets, creates a
            // zeroed doc if the user never used Tasbih (harmless).
            ref.set(
                mapOf(
                    "userId" to uid,
                    "currentCount" to 0,
                    "roundsCompleted" to 0,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun addCustomTasbihPreset(
        label: String,
        arabic: String,
        target: Int,
        currentPresets: List<TasbihPreset>
    ): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path
            val cleanLabel = label.trim().take(40)
            require(cleanLabel.isNotBlank()) { "Preset label cannot be empty." }
            val safeTarget = target.coerceIn(1, 10_000)
            val newPreset = TasbihPreset(
                id = "custom_${System.currentTimeMillis()}",
                label = cleanLabel,
                arabic = arabic.trim().take(60),
                target = safeTarget,
                isCustom = true
            )
            val updated = (currentPresets + newPreset).takeLast(15)
            ref.set(
                mapOf(
                    "userId" to uid,
                    "selectedPresetId" to newPreset.id,
                    "currentCount" to 0,
                    "targetCount" to safeTarget,
                    "customPresets" to serializePresets(updated),
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun serializePresets(presets: List<TasbihPreset>): List<Map<String, Any>> =
        presets.take(15).map { p ->
            mapOf(
                "id" to p.id.take(64),
                "label" to p.label.take(40),
                "arabic" to p.arabic.take(60),
                "target" to p.target.coerceIn(1, 10_000)
            )
        }

    private fun parsePreferences(snap: DocumentSnapshot, uid: String): UserPreferences {
        if (!snap.exists()) return UserPreferences(userId = uid)
        val data = snap.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return UserPreferences(userId = uid)
        val adjRaw = data["prayerAdjustments"] as? Map<*, *>
        val remRaw = data["perPrayerReminders"] as? Map<*, *>
        return UserPreferences(
            userId = (data["userId"] as? String) ?: uid,
            locationMode = LocationMode.safeValueOf(data["locationMode"] as? String),
            cityLabel = (data["cityLabel"] as? String)?.takeIf { it.isNotBlank() } ?: "Makkah, Saudi Arabia",
            latitude = ((data["latitude"] as? Number)?.toDouble() ?: 21.4225).coerceIn(-90.0, 90.0),
            longitude = ((data["longitude"] as? Number)?.toDouble() ?: 39.8262).coerceIn(-180.0, 180.0),
            timezoneId = (data["timezoneId"] as? String)?.takeIf { it.isNotBlank() } ?: "Asia/Riyadh",
            countryCode = (data["countryCode"] as? String) ?: "SA",
            calculationMethod = CalcMethod.safeValueOf(data["calculationMethod"] as? String),
            madhab = AsrSchool.safeValueOf(data["madhab"] as? String),
            highLatitudeRule = HighLatRule.safeValueOf(data["highLatitudeRule"] as? String),
            prayerAdjustments = Prayer.entries.associateWith { p ->
                ((adjRaw?.get(p.key) as? Number)?.toInt() ?: 0).coerceIn(-30, 30)
            },
            hijriOffsetDays = ((data["hijriOffsetDays"] as? Number)?.toInt() ?: 0).coerceIn(-2, 2),
            autoTrackQaza = (data["autoTrackQaza"] as? Boolean) ?: true,
            remindersEnabled = (data["remindersEnabled"] as? Boolean) ?: true,
            perPrayerReminders = Prayer.entries.associateWith { p ->
                (remRaw?.get(p.key) as? Boolean) ?: true
            },
            leadTimeMinutes = ((data["leadTimeMinutes"] as? Number)?.toInt() ?: 0).let {
                if (it in listOf(0, 10, 15)) it else 0
            },
            createdAt = data["createdAt"] as? com.google.firebase.Timestamp,
            updatedAt = data["updatedAt"] as? com.google.firebase.Timestamp
        )
    }

    private fun parsePrayerLog(snap: DocumentSnapshot, uid: String): PrayerLog {
        val data = snap.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return PrayerLog.emptyFor(uid, snap.id)
        val statusRaw = data["statuses"] as? Map<*, *>
        val jamaahRaw = data["jamaahFlags"] as? Map<*, *>
        val statuses = Prayer.entries.associateWith { p ->
            PrayerStatus.safeValueOf(statusRaw?.get(p.key) as? String)
        }
        val jamaah = Prayer.entries.associateWith { p ->
            (jamaahRaw?.get(p.key) as? Boolean) ?: false
        }
        return PrayerLog(
            userId = (data["userId"] as? String) ?: uid,
            dateKey = (data["dateKey"] as? String) ?: snap.id,
            statuses = statuses,
            jamaahFlags = jamaah,
            completedCount = PrayerLog.computeCompletedCount(statuses),
            createdAt = data["createdAt"] as? com.google.firebase.Timestamp,
            updatedAt = data["updatedAt"] as? com.google.firebase.Timestamp
        )
    }

    private fun parseQazaLedger(snap: DocumentSnapshot, uid: String): QazaLedger {
        if (!snap.exists()) return QazaLedger(userId = uid)
        val data = snap.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return QazaLedger(userId = uid)
        val remRaw = data["remaining"] as? Map<*, *>
        return QazaLedger(
            userId = (data["userId"] as? String) ?: uid,
            remaining = Prayer.entries.associateWith { p ->
                ((remRaw?.get(p.key) as? Number)?.toInt() ?: 0).coerceIn(0, MAX_QAZA_PER_PRAYER)
            },
            totalMadeUp = ((data["totalMadeUp"] as? Number)?.toInt() ?: 0).coerceIn(0, MAX_TOTAL_MADE_UP),
            createdAt = data["createdAt"] as? com.google.firebase.Timestamp,
            updatedAt = data["updatedAt"] as? com.google.firebase.Timestamp
        )
    }

    private fun parseTasbihState(snap: DocumentSnapshot, uid: String): TasbihState {
        if (!snap.exists()) return TasbihState(userId = uid)
        val data = snap.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return TasbihState(userId = uid)
        val rawPresets = data["customPresets"] as? List<*>
        val presets = rawPresets.orEmpty().mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val label = (m["label"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            TasbihPreset(
                id = id,
                label = label,
                arabic = (m["arabic"] as? String).orEmpty(),
                target = ((m["target"] as? Number)?.toInt() ?: 33).coerceIn(1, 10_000),
                isCustom = true
            )
        }
        return TasbihState(
            userId = (data["userId"] as? String) ?: uid,
            selectedPresetId = (data["selectedPresetId"] as? String)?.takeIf { it.isNotBlank() } ?: "subhanallah",
            currentCount = ((data["currentCount"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            targetCount = ((data["targetCount"] as? Number)?.toInt() ?: 33).coerceIn(1, 10_000),
            roundsCompleted = ((data["roundsCompleted"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            lifetimeTotal = ((data["lifetimeTotal"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
            customPresets = presets,
            createdAt = data["createdAt"] as? com.google.firebase.Timestamp,
            updatedAt = data["updatedAt"] as? com.google.firebase.Timestamp
        )
    }

    companion object {
        private val DATE_KEY_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        const val MAX_QAZA_PER_PRAYER = 50_000
        const val MAX_TOTAL_MADE_UP = 250_000
    }
}
