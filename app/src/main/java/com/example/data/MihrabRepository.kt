package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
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

    /**
     * Writes a document that may or may not exist yet, without a transaction.
     *
     * Firestore rules require every field on `create` but only the editable fields
     * on `update`, so one merge-set can't satisfy both. Strategy:
     *  1. `update` (latency-compensated; the common case, doc already exists).
     *  2. If that is rejected, `set` the full document (first write of the day/user).
     *  3. If the create also loses a race with another writer, retry `update` so the
     *     real error (if any) surfaces.
     * Note: on a missing doc, rules evaluate `existing()` and deny with
     * PERMISSION_DENIED rather than NOT_FOUND, so the error code is not inspected.
     */
    private suspend fun upsert(
        ref: DocumentReference,
        updates: Map<String, Any>,
        creates: Map<String, Any>
    ) {
        try {
            ref.update(updates).await()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Doc probably doesn't exist yet — fall through to create.
        }
        try {
            ref.set(creates).await()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Doc was created concurrently — fall through to update.
        }
        ref.update(updates).await()
    }

    private fun prayerStatusMap(prayer: Prayer, status: PrayerStatus): Map<String, String> =
        Prayer.entries.associate { p ->
            p.key to (if (p == prayer) status.name else PrayerStatus.UNLOGGED.name)
        }

    private fun prayerFlagMap(prayer: Prayer, value: Boolean): Map<String, Boolean> =
        Prayer.entries.associate { p -> p.key to (p == prayer && value) }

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

            val editable = mapOf(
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
                "leadTimeMinutes" to safeLead
            )
            // `createdAt` is immutable per rules: only set on create.
            upsert(
                ref = ref,
                updates = editable + ("updatedAt" to FieldValue.serverTimestamp()),
                creates = editable + mapOf(
                    "userId" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Sets one prayer's status. [completedCount] is the value after this change and
     * [currentQazaCount] the displayed Qaza count for this prayer; both come from the
     * ViewModel so no read is needed. Rules require `completedCount` to stay in sync.
     * Returns the Qaza delta applied (+1 / -1 / 0).
     */
    suspend fun setPrayerStatus(
        dateKey: String,
        prayer: Prayer,
        newStatus: PrayerStatus,
        completedCount: Int,
        autoTrackQaza: Boolean,
        previousStatus: PrayerStatus,
        currentQazaCount: Int
    ): Result<Int> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            val updates = mutableMapOf<String, Any>(
                "statuses.${prayer.key}" to newStatus.name,
                "completedCount" to completedCount.coerceIn(0, 5),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!newStatus.countsAsDone) {
                updates["jamaahFlags.${prayer.key}"] = false
            }
            val creates = mapOf(
                "userId" to uid,
                "dateKey" to dateKey,
                "statuses" to prayerStatusMap(prayer, newStatus),
                "jamaahFlags" to prayerFlagMap(prayer, false),
                "completedCount" to completedCount.coerceIn(0, 5),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            upsert(logRef, updates, creates)

            val becameMissed = previousStatus != PrayerStatus.MISSED && newStatus == PrayerStatus.MISSED
            val leftMissed = previousStatus == PrayerStatus.MISSED && newStatus != PrayerStatus.MISSED
            val qazaDelta = when {
                !autoTrackQaza -> 0
                becameMissed && currentQazaCount < MAX_QAZA_PER_PRAYER -> 1
                leftMissed && currentQazaCount > 0 -> -1
                else -> 0
            }
            if (qazaDelta != 0) {
                // Qaza is a secondary effect: the prayer status is already saved, so a
                // ledger failure is reported but does not roll the prayer back.
                runCatching { applyQazaDelta(uid, prayer, qazaDelta, currentQazaCount) }
                    .onFailure { handleFirestoreError(it, OperationType.WRITE, ledgerRef(uid).path) }
            }
            Result.success(qazaDelta)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun applyQazaDelta(uid: String, prayer: Prayer, delta: Int, currentCount: Int) {
        val newCount = (currentCount + delta).coerceIn(0, MAX_QAZA_PER_PRAYER)
        val remaining = Prayer.entries.associate { p ->
            p.key to if (p == prayer) newCount else 0
        }
        upsert(
            ref = ledgerRef(uid),
            updates = mapOf(
                "remaining.${prayer.key}" to newCount,
                "updatedAt" to FieldValue.serverTimestamp()
            ),
            creates = mapOf(
                "userId" to uid,
                "remaining" to remaining,
                "totalMadeUp" to 0,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
    }

    /**
     * Toggles Jama'ah. Turning it on for a prayer not yet done also sets ON_TIME
     * (matches the previous transaction semantics). [completedCount] is the value
     * after the change.
     */
    suspend fun toggleJamaah(
        dateKey: String,
        prayer: Prayer,
        isJamaah: Boolean,
        previousStatus: PrayerStatus,
        completedCount: Int
    ): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            val setOnTime = isJamaah && !previousStatus.countsAsDone
            val newStatus = if (setOnTime) PrayerStatus.ON_TIME else previousStatus
            val updates = mutableMapOf<String, Any>(
                "jamaahFlags.${prayer.key}" to isJamaah,
                "completedCount" to completedCount.coerceIn(0, 5),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (setOnTime) updates["statuses.${prayer.key}"] = PrayerStatus.ON_TIME.name
            val creates = mapOf(
                "userId" to uid,
                "dateKey" to dateKey,
                "statuses" to prayerStatusMap(prayer, newStatus),
                "jamaahFlags" to prayerFlagMap(prayer, isJamaah),
                "completedCount" to completedCount.coerceIn(0, 5),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            upsert(logRef, updates, creates)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Adjusts one Qaza counter. [currentCount] / [currentTotalMadeUp] are the displayed
     * values, used to clamp the delta at 0 and at the rules' maximums.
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
            val madeUpDelta = if (countAsMadeUp && appliedDelta < 0) -appliedDelta else 0
            val oldMadeUp = currentTotalMadeUp.coerceIn(0, MAX_TOTAL_MADE_UP)
            val appliedMadeUp = (oldMadeUp + madeUpDelta).coerceIn(0, MAX_TOTAL_MADE_UP) - oldMadeUp

            val updates = mutableMapOf<String, Any>(
                "remaining.${prayer.key}" to FieldValue.increment(appliedDelta.toLong()),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (appliedMadeUp != 0) {
                updates["totalMadeUp"] = FieldValue.increment(appliedMadeUp.toLong())
            }
            val remaining = Prayer.entries.associate { p -> p.key to if (p == prayer) newCount else 0 }
            upsert(
                ref = ref,
                updates = updates,
                creates = mapOf(
                    "userId" to uid,
                    "remaining" to remaining,
                    "totalMadeUp" to (oldMadeUp + appliedMadeUp).coerceIn(0, MAX_TOTAL_MADE_UP),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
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

            upsert(
                ref = ref,
                updates = mapOf(
                    "remaining" to remMap,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                creates = mapOf(
                    "userId" to uid,
                    "remaining" to remMap,
                    "totalMadeUp" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Increments the Tasbih counter. [currentCount] / [targetCount] are the displayed
     * values, used to detect a completed round. Returns true when a round completed.
     */
    suspend fun incrementTasbih(targetCount: Int, currentCount: Int): Result<Boolean> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path

            val target = targetCount.coerceIn(1, 10_000)
            val roundDone = (currentCount + 1) >= target

            val updates = mutableMapOf<String, Any>(
                "targetCount" to target,
                "lifetimeTotal" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (roundDone) {
                updates["currentCount"] = 0
                updates["roundsCompleted"] = FieldValue.increment(1L)
            } else {
                updates["currentCount"] = FieldValue.increment(1L)
            }
            upsert(
                ref = ref,
                updates = updates,
                creates = mapOf(
                    "userId" to uid,
                    "selectedPresetId" to "subhanallah",
                    "currentCount" to if (roundDone) 0 else 1,
                    "targetCount" to target,
                    "roundsCompleted" to if (roundDone) 1 else 0,
                    "lifetimeTotal" to 1,
                    "customPresets" to emptyList<Map<String, Any>>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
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
            upsert(
                ref = ref,
                updates = mapOf(
                    "selectedPresetId" to preset.id.take(64),
                    "currentCount" to 0,
                    "targetCount" to safeTarget,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                creates = tasbihCreateFields(uid) + mapOf(
                    "selectedPresetId" to preset.id.take(64),
                    "targetCount" to safeTarget
                )
            )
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
            upsert(
                ref = ref,
                updates = mapOf(
                    "currentCount" to 0,
                    "roundsCompleted" to 0,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                creates = tasbihCreateFields(uid)
            )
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
            val presets = serializePresets((currentPresets + newPreset).takeLast(15))
            upsert(
                ref = ref,
                updates = mapOf(
                    "selectedPresetId" to newPreset.id,
                    "currentCount" to 0,
                    "targetCount" to safeTarget,
                    "customPresets" to presets,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                creates = tasbihCreateFields(uid) + mapOf(
                    "selectedPresetId" to newPreset.id,
                    "targetCount" to safeTarget,
                    "customPresets" to presets
                )
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /** Full set of Tasbih fields required by rules on create. */
    private fun tasbihCreateFields(uid: String): Map<String, Any> = mapOf(
        "userId" to uid,
        "selectedPresetId" to "subhanallah",
        "currentCount" to 0,
        "targetCount" to 33,
        "roundsCompleted" to 0,
        "lifetimeTotal" to 0,
        "customPresets" to emptyList<Map<String, Any>>(),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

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
