package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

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
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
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
        )
    }

    fun observeQazaLedger(): Flow<QazaLedger> = flow {
        val uid = requireUserId()
        val path = ledgerRef(uid).path
        emitAll(
            ledgerRef(uid).snapshots()
                .map { snap -> parseQazaLedger(snap, uid) }
                .logFirestoreErrors(uid, OperationType.GET, path)
        )
    }

    fun observeTasbihState(): Flow<TasbihState> = flow {
        val uid = requireUserId()
        val path = tasbihRef(uid).path
        emitAll(
            tasbihRef(uid).snapshots()
                .map { snap -> parseTasbihState(snap, uid) }
                .logFirestoreErrors(uid, OperationType.GET, path)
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

            db.runTransaction { tx ->
                val snap = tx.get(ref)
                val fields = mutableMapOf<String, Any>(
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
                )
                if (!snap.exists()) {
                    fields["userId"] = uid
                    fields["createdAt"] = FieldValue.serverTimestamp()
                    tx.set(ref, fields)
                } else {
                    tx.update(ref, fields)
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically updates a prayer status in `prayerLogs/{dateKey}` and, when
     * `autoTrackQaza` is enabled, diffs previous vs. new MISSED status to update
     * `qaza/ledger` inside the same Firestore transaction (clamped >= 0).
     */
    suspend fun setPrayerStatus(
        dateKey: String,
        prayer: Prayer,
        newStatus: PrayerStatus,
        autoTrackQaza: Boolean
    ): Result<Int> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            val qazaRef = ledgerRef(uid)
            path = logRef.path

            val qazaDeltaApplied = db.runTransaction { tx ->
                val logSnap = tx.get(logRef)
                val qazaSnap = if (autoTrackQaza) tx.get(qazaRef) else null

                val currentLog = if (logSnap.exists()) parsePrayerLog(logSnap, uid) else PrayerLog.emptyFor(uid, dateKey)
                val oldStatus = currentLog.statusOf(prayer)

                val updatedStatuses = currentLog.statuses.toMutableMap().apply { put(prayer, newStatus) }
                val updatedJamaah = currentLog.jamaahFlags.toMutableMap().apply {
                    if (!newStatus.countsAsDone) put(prayer, false)
                }
                val completedCount = PrayerLog.computeCompletedCount(updatedStatuses)

                val statusMap = Prayer.entries.associate { it.key to (updatedStatuses[it] ?: PrayerStatus.UNLOGGED).name }
                val jamaahMap = Prayer.entries.associate { it.key to (updatedJamaah[it] ?: false) }

                if (!logSnap.exists()) {
                    tx.set(
                        logRef,
                        mapOf(
                            "userId" to uid,
                            "dateKey" to dateKey,
                            "statuses" to statusMap,
                            "jamaahFlags" to jamaahMap,
                            "completedCount" to completedCount,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        logRef,
                        mapOf(
                            "statuses" to statusMap,
                            "jamaahFlags" to jamaahMap,
                            "completedCount" to completedCount,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                var delta = 0
                if (autoTrackQaza && qazaSnap != null && oldStatus != newStatus) {
                    val becameMissed = oldStatus != PrayerStatus.MISSED && newStatus == PrayerStatus.MISSED
                    val leftMissed = oldStatus == PrayerStatus.MISSED && newStatus != PrayerStatus.MISSED
                    if (becameMissed || leftMissed) {
                        delta = if (becameMissed) 1 else -1
                        val currentLedger = if (qazaSnap.exists()) parseQazaLedger(qazaSnap, uid) else QazaLedger(userId = uid)
                        val oldCount = currentLedger.countFor(prayer)
                        val newCount = (oldCount + delta).coerceIn(0, MAX_QAZA_PER_PRAYER)
                        val appliedDelta = newCount - oldCount
                        if (!qazaSnap.exists()) {
                            val rem = Prayer.entries.associate { p ->
                                p.key to if (p == prayer) newCount else 0
                            }
                            tx.set(
                                qazaRef,
                                mapOf(
                                    "userId" to uid,
                                    "remaining" to rem,
                                    "totalMadeUp" to 0,
                                    "createdAt" to FieldValue.serverTimestamp(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        } else if (appliedDelta != 0) {
                            val remMap = Prayer.entries.associate { p ->
                                p.key to if (p == prayer) newCount else currentLedger.countFor(p)
                            }
                            tx.update(
                                qazaRef,
                                mapOf(
                                    "remaining" to remMap,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        delta = appliedDelta
                    }
                }
                delta
            }.await()

            Result.success(qazaDeltaApplied)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleJamaah(dateKey: String, prayer: Prayer, isJamaah: Boolean): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            db.runTransaction { tx ->
                val snap = tx.get(logRef)
                val current = if (snap.exists()) parsePrayerLog(snap, uid) else PrayerLog.emptyFor(uid, dateKey)
                val updatedStatuses = current.statuses.toMutableMap().apply {
                    if (isJamaah && !(this[prayer] ?: PrayerStatus.UNLOGGED).countsAsDone) {
                        put(prayer, PrayerStatus.ON_TIME)
                    }
                }
                val updatedJamaah = current.jamaahFlags.toMutableMap().apply { put(prayer, isJamaah) }
                val completed = PrayerLog.computeCompletedCount(updatedStatuses)
                val statusMap = Prayer.entries.associate { it.key to (updatedStatuses[it] ?: PrayerStatus.UNLOGGED).name }
                val jamaahMap = Prayer.entries.associate { it.key to (updatedJamaah[it] ?: false) }

                if (!snap.exists()) {
                    tx.set(
                        logRef,
                        mapOf(
                            "userId" to uid,
                            "dateKey" to dateKey,
                            "statuses" to statusMap,
                            "jamaahFlags" to jamaahMap,
                            "completedCount" to completed,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        logRef,
                        mapOf(
                            "statuses" to statusMap,
                            "jamaahFlags" to jamaahMap,
                            "completedCount" to completed,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adjustQaza(prayer: Prayer, delta: Int, countAsMadeUp: Boolean): Result<Unit> {
        var path = "users/unauthenticated/qaza/ledger"
        return try {
            val uid = requireUserId()
            val ref = ledgerRef(uid)
            path = ref.path

            db.runTransaction { tx ->
                val snap = tx.get(ref)
                val current = if (snap.exists()) parseQazaLedger(snap, uid) else QazaLedger(userId = uid)
                val oldCount = current.countFor(prayer)
                val newCount = (oldCount + delta).coerceIn(0, MAX_QAZA_PER_PRAYER)
                val actualRemoved = (oldCount - newCount).coerceAtLeast(0)
                val nextMadeUp = if (countAsMadeUp && actualRemoved > 0) {
                    (current.totalMadeUp + actualRemoved).coerceIn(0, MAX_TOTAL_MADE_UP)
                } else {
                    current.totalMadeUp
                }
                val remMap = Prayer.entries.associate { p ->
                    p.key to if (p == prayer) newCount else current.countFor(p)
                }
                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "remaining" to remMap,
                            "totalMadeUp" to nextMadeUp,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "remaining" to remMap,
                            "totalMadeUp" to nextMadeUp,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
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

            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "remaining" to remMap,
                            "totalMadeUp" to 0,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "remaining" to remMap,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically increments Tasbih count using FieldValue.increment() where possible
     * or a transaction when crossing a target round boundary.
     */
    suspend fun incrementTasbih(): Result<Boolean> {
        var path = "users/unauthenticated/tasbih/state"
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path

            val completedRound = db.runTransaction { tx ->
                val snap = tx.get(ref)
                val current = if (snap.exists()) parseTasbihState(snap, uid) else TasbihState(userId = uid)
                val target = current.targetCount.coerceIn(1, 10_000)
                val nextRaw = current.currentCount + 1
                val roundDone = nextRaw >= target
                val nextCount = if (roundDone) 0 else nextRaw
                val nextRounds = if (roundDone) (current.roundsCompleted + 1).coerceAtMost(1_000_000) else current.roundsCompleted
                val nextLifetime = (current.lifetimeTotal + 1).coerceAtMost(10_000_000)

                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "selectedPresetId" to current.selectedPresetId,
                            "currentCount" to nextCount,
                            "targetCount" to target,
                            "roundsCompleted" to nextRounds,
                            "lifetimeTotal" to nextLifetime,
                            "customPresets" to serializePresets(current.customPresets),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else if (!roundDone) {
                    tx.update(
                        ref,
                        mapOf(
                            "currentCount" to FieldValue.increment(1L),
                            "lifetimeTotal" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "currentCount" to 0,
                            "roundsCompleted" to FieldValue.increment(1L),
                            "lifetimeTotal" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                roundDone
            }.await()

            Result.success(completedRound)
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
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "selectedPresetId" to preset.id.take(64),
                            "currentCount" to 0,
                            "targetCount" to safeTarget,
                            "roundsCompleted" to 0,
                            "lifetimeTotal" to 0,
                            "customPresets" to emptyList<Map<String, Any>>(),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "selectedPresetId" to preset.id.take(64),
                            "currentCount" to 0,
                            "targetCount" to safeTarget,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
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
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "currentCount" to 0,
                        "roundsCompleted" to 0,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addCustomTasbihPreset(label: String, arabic: String, target: Int): Result<Unit> {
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
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                val current = if (snap.exists()) parseTasbihState(snap, uid) else TasbihState(userId = uid)
                val updated = (current.customPresets + newPreset).takeLast(15)
                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "selectedPresetId" to newPreset.id,
                            "currentCount" to 0,
                            "targetCount" to safeTarget,
                            "roundsCompleted" to 0,
                            "lifetimeTotal" to 0,
                            "customPresets" to serializePresets(updated),
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.update(
                        ref,
                        mapOf(
                            "selectedPresetId" to newPreset.id,
                            "currentCount" to 0,
                            "targetCount" to safeTarget,
                            "customPresets" to serializePresets(updated),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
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
