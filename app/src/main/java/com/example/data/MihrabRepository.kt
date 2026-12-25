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
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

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
 * Security-rules parity: snapshot listeners track whether each document
 * already exists on the server so first-time writes (`allow create`) include
 * all required fields, full 5-prayer maps, and `createdAt = serverTimestamp()`,
 * while subsequent writes (`allow update`) omit `createdAt` to preserve its
 * immutability.
 *
 * Callers (ViewModel) pass the *displayed* previous values so deltas
 * (Qaza, Tasbih wrap) and full create payloads need no server read.
 */
class MihrabRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private val prefsLoaded = AtomicBoolean(false)
    private val knownPrefsExists = AtomicBoolean(false)
    private val serverPrefsExists = AtomicBoolean(false)

    private val logsLoaded = AtomicBoolean(false)
    private val knownLogDates: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val serverLogDates: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val ledgerLoaded = AtomicBoolean(false)
    private val knownLedgerExists = AtomicBoolean(false)
    private val serverLedgerExists = AtomicBoolean(false)

    private val tasbihLoaded = AtomicBoolean(false)
    private val knownTasbihExists = AtomicBoolean(false)
    private val serverTasbihExists = AtomicBoolean(false)

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun userRoot(uid: String) = db.collection("users").document(uid)
    private fun prefsRef(uid: String) = userRoot(uid).collection("settings").document("preferences")
    private fun logsCol(uid: String) = userRoot(uid).collection("prayerLogs")
    private fun ledgerRef(uid: String) = userRoot(uid).collection("qaza").document("ledger")
    private fun tasbihRef(uid: String) = userRoot(uid).collection("tasbih").document("state")

    private fun updateSingletonExistence(
        snap: DocumentSnapshot,
        loaded: AtomicBoolean,
        known: AtomicBoolean,
        server: AtomicBoolean
    ) {
        if (snap.exists()) {
            known.set(true)
            if (!snap.metadata.hasPendingWrites()) {
                server.set(true)
                if (!snap.metadata.isFromCache) loaded.set(true)
            }
        } else if (!snap.metadata.isFromCache && !snap.metadata.hasPendingWrites()) {
            server.set(false)
            known.set(false)
            loaded.set(true)
        }
    }

    private suspend fun ensureSingletonExists(
        ref: DocumentReference,
        loaded: AtomicBoolean,
        known: AtomicBoolean,
        server: AtomicBoolean
    ): Boolean {
        if (known.get()) return true
        if (loaded.get()) return false
        val exists = runCatching {
            val snap = ref.get().await()
            if (snap.exists()) {
                known.set(true)
                if (!snap.metadata.hasPendingWrites()) server.set(true)
            }
            if (!snap.metadata.isFromCache) loaded.set(true)
            snap.exists()
        }.getOrElse {
            runCatching {
                val cached = ref.get(Source.CACHE).await()
                if (cached.exists()) known.set(true)
                cached.exists()
            }.getOrDefault(false)
        }
        return exists
    }

    private suspend fun ensureLogExists(ref: DocumentReference, dateKey: String): Boolean {
        if (knownLogDates.contains(dateKey)) return true
        if (logsLoaded.get()) return false
        val exists = runCatching {
            val snap = ref.get().await()
            if (snap.exists()) {
                knownLogDates.add(dateKey)
                if (!snap.metadata.hasPendingWrites()) serverLogDates.add(dateKey)
            }
            snap.exists()
        }.getOrElse {
            runCatching {
                val cached = ref.get(Source.CACHE).await()
                if (cached.exists()) knownLogDates.add(dateKey)
                cached.exists()
            }.getOrDefault(false)
        }
        return exists
    }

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
                .map { snap ->
                    updateSingletonExistence(snap, prefsLoaded, knownPrefsExists, serverPrefsExists)
                    parsePreferences(snap, uid)
                }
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
                    val currentIds = querySnap.documents.mapTo(HashSet()) { it.id }
                    querySnap.documents.forEach { doc ->
                        knownLogDates.add(doc.id)
                        if (!doc.metadata.hasPendingWrites()) serverLogDates.add(doc.id)
                    }
                    if (!querySnap.metadata.isFromCache && !querySnap.metadata.hasPendingWrites()) {
                        serverLogDates.retainAll(currentIds)
                        knownLogDates.retainAll(currentIds)
                        logsLoaded.set(true)
                    }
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
                .map { snap ->
                    updateSingletonExistence(snap, ledgerLoaded, knownLedgerExists, serverLedgerExists)
                    parseQazaLedger(snap, uid)
                }
                .logFirestoreErrors(uid, OperationType.GET, path)
                .flowOn(Dispatchers.Default)
        )
    }

    fun observeTasbihState(): Flow<TasbihState> = flow {
        val uid = requireUserId()
        val path = tasbihRef(uid).path
        emitAll(
            tasbihRef(uid).snapshots()
                .map { snap ->
                    updateSingletonExistence(snap, tasbihLoaded, knownTasbihExists, serverTasbihExists)
                    parseTasbihState(snap, uid)
                }
                .logFirestoreErrors(uid, OperationType.GET, path)
                .flowOn(Dispatchers.Default)
        )
    }

    suspend fun savePreferences(prefs: UserPreferences): Result<Unit> {
        var path = "users/unauthenticated/settings/preferences"
        var markedCreated = false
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

            val exists = ensureSingletonExists(ref, prefsLoaded, knownPrefsExists, serverPrefsExists)
            if (!exists) markedCreated = knownPrefsExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val payload = mutableMapOf<String, Any>(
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
                "updatedAt" to ts
            )
            if (!exists) {
                payload["createdAt"] = ts
            }

            ref.set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedCreated && !serverPrefsExists.get()) knownPrefsExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Marks a prayer status with a latency-compensated merge and, when
     * [autoTrackQaza] is enabled, applies the MISSED delta to the Qaza ledger
     * in the same atomic batch. [displayedLog] and [displayedLedger] supply the
     * current client state so first-time creates satisfy strict rules without
     * a server round-trip. Returns the applied Qaza delta (+1 / -1 / 0).
     */
    suspend fun setPrayerStatus(
        dateKey: String,
        prayer: Prayer,
        newStatus: PrayerStatus,
        autoTrackQaza: Boolean,
        previousStatus: PrayerStatus,
        displayedLog: PrayerLog = PrayerLog.emptyFor("", dateKey),
        displayedLedger: QazaLedger = QazaLedger()
    ): Result<Int> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        var markedLogCreated = false
        var markedLedgerCreated = false
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            val qazaRef = ledgerRef(uid)
            path = logRef.path

            val becameMissed = previousStatus != PrayerStatus.MISSED && newStatus == PrayerStatus.MISSED
            val leftMissed = previousStatus == PrayerStatus.MISSED && newStatus != PrayerStatus.MISSED
            val rawQazaDelta = when {
                !autoTrackQaza -> 0
                becameMissed -> 1
                leftMissed -> -1
                else -> 0
            }
            val currentQazaCount = displayedLedger.countFor(prayer)
            val targetQazaCount = (currentQazaCount + rawQazaDelta).coerceIn(0, MAX_QAZA_PER_PRAYER)
            val qazaDelta = targetQazaCount - currentQazaCount

            val logExists = ensureLogExists(logRef, dateKey)
            val ledgerExists = if (qazaDelta != 0) {
                ensureSingletonExists(qazaRef, ledgerLoaded, knownLedgerExists, serverLedgerExists)
            } else {
                true
            }
            if (!logExists) markedLogCreated = knownLogDates.add(dateKey)
            if (qazaDelta != 0 && !ledgerExists) {
                markedLedgerCreated = knownLedgerExists.compareAndSet(false, true)
            }

            val ts = FieldValue.serverTimestamp()
            val nextStatuses = Prayer.entries.associateWith { p ->
                if (p == prayer) newStatus else displayedLog.statusOf(p)
            }
            val completedCount = PrayerLog.computeCompletedCount(nextStatuses)

            val logFields = if (!logExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "statuses" to nextStatuses.entries.associate { (p, s) -> p.key to s.name },
                    "jamaahFlags" to Prayer.entries.associate { p ->
                        p.key to if (p == prayer && !newStatus.countsAsDone) false else displayedLog.isJamaah(p)
                    },
                    "completedCount" to completedCount,
                    "excused" to displayedLog.excused,
                    "notes" to Prayer.entries.associate { p -> p.key to displayedLog.noteFor(p).take(PrayerLog.MAX_NOTE_LENGTH) },
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mutableMapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "statuses" to mapOf(prayer.key to newStatus.name),
                    "completedCount" to completedCount,
                    "updatedAt" to ts
                ).also { map ->
                    if (!newStatus.countsAsDone) {
                        map["jamaahFlags"] = mapOf(prayer.key to false)
                    }
                }
            }

            val batch = db.batch()
            batch.set(logRef, logFields, SetOptions.merge())
            if (qazaDelta != 0) {
                val qazaFields = if (!ledgerExists) {
                    mapOf<String, Any>(
                        "userId" to uid,
                        "remaining" to Prayer.entries.associate { p ->
                            val base = displayedLedger.countFor(p)
                            p.key to (if (p == prayer) targetQazaCount else base).coerceIn(0, MAX_QAZA_PER_PRAYER)
                        },
                        "totalMadeUp" to displayedLedger.totalMadeUp.coerceIn(0, MAX_TOTAL_MADE_UP),
                        "createdAt" to ts,
                        "updatedAt" to ts
                    )
                } else {
                    mapOf<String, Any>(
                        "userId" to uid,
                        "remaining" to mapOf(prayer.key to FieldValue.increment(qazaDelta.toLong())),
                        "updatedAt" to ts
                    )
                }
                batch.set(qazaRef, qazaFields, SetOptions.merge())
            }
            batch.commit().await()

            Result.success(qazaDelta)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLogCreated && !serverLogDates.contains(dateKey)) knownLogDates.remove(dateKey)
            if (markedLedgerCreated && !serverLedgerExists.get()) knownLedgerExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Toggles Jama'ah with a latency-compensated merge. When turning Jama'ah
     * on for a prayer that isn't done yet, the status becomes ON_TIME.
     */
    suspend fun toggleJamaah(
        dateKey: String,
        prayer: Prayer,
        isJamaah: Boolean,
        previousStatus: PrayerStatus,
        displayedLog: PrayerLog = PrayerLog.emptyFor("", dateKey)
    ): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        var markedLogCreated = false
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            val logExists = ensureLogExists(logRef, dateKey)
            if (!logExists) markedLogCreated = knownLogDates.add(dateKey)

            val promoteToOnTime = isJamaah && !previousStatus.countsAsDone
            val nextStatuses = Prayer.entries.associateWith { p ->
                if (p == prayer && promoteToOnTime) PrayerStatus.ON_TIME else displayedLog.statusOf(p)
            }
            val completedCount = PrayerLog.computeCompletedCount(nextStatuses)
            val ts = FieldValue.serverTimestamp()

            val fields = if (!logExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "statuses" to nextStatuses.entries.associate { (p, s) -> p.key to s.name },
                    "jamaahFlags" to Prayer.entries.associate { p ->
                        p.key to if (p == prayer) isJamaah else displayedLog.isJamaah(p)
                    },
                    "completedCount" to completedCount,
                    "excused" to displayedLog.excused,
                    "notes" to Prayer.entries.associate { p -> p.key to displayedLog.noteFor(p).take(PrayerLog.MAX_NOTE_LENGTH) },
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mutableMapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "jamaahFlags" to mapOf(prayer.key to isJamaah),
                    "completedCount" to completedCount,
                    "updatedAt" to ts
                ).also { map ->
                    if (promoteToOnTime) {
                        map["statuses"] = mapOf(prayer.key to PrayerStatus.ON_TIME.name)
                    }
                }
            }
            logRef.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLogCreated && !serverLogDates.contains(dateKey)) knownLogDates.remove(dateKey)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Marks a day as excused/travel so it protects streaks without inflating Qaza or
     * penalizing the 30-day completion denominator.
     */
    suspend fun setDayExcused(
        dateKey: String,
        excused: Boolean,
        displayedLog: PrayerLog = PrayerLog.emptyFor("", dateKey)
    ): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        var markedLogCreated = false
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path

            val logExists = ensureLogExists(logRef, dateKey)
            if (!logExists) markedLogCreated = knownLogDates.add(dateKey)
            val ts = FieldValue.serverTimestamp()

            val fields = if (!logExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "statuses" to Prayer.entries.associate { p -> p.key to displayedLog.statusOf(p).name },
                    "jamaahFlags" to Prayer.entries.associate { p -> p.key to displayedLog.isJamaah(p) },
                    "completedCount" to PrayerLog.computeCompletedCount(displayedLog.statuses),
                    "excused" to excused,
                    "notes" to Prayer.entries.associate { p -> p.key to displayedLog.noteFor(p).take(PrayerLog.MAX_NOTE_LENGTH) },
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "excused" to excused,
                    "updatedAt" to ts
                )
            }
            logRef.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLogCreated && !serverLogDates.contains(dateKey)) knownLogDates.remove(dateKey)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Saves a short reflection note (up to 240 chars) for a specific prayer on [dateKey].
     */
    suspend fun setPrayerNote(
        dateKey: String,
        prayer: Prayer,
        note: String,
        displayedLog: PrayerLog = PrayerLog.emptyFor("", dateKey)
    ): Result<Unit> {
        var path = "users/unauthenticated/prayerLogs/$dateKey"
        var markedLogCreated = false
        return try {
            val uid = requireUserId()
            require(DATE_KEY_REGEX.matches(dateKey)) { "Invalid dateKey format: $dateKey" }
            val logRef = logsCol(uid).document(dateKey)
            path = logRef.path
            val cleanNote = note.trim().take(PrayerLog.MAX_NOTE_LENGTH)

            val logExists = ensureLogExists(logRef, dateKey)
            if (!logExists) markedLogCreated = knownLogDates.add(dateKey)
            val ts = FieldValue.serverTimestamp()

            val fields = if (!logExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "statuses" to Prayer.entries.associate { p -> p.key to displayedLog.statusOf(p).name },
                    "jamaahFlags" to Prayer.entries.associate { p -> p.key to displayedLog.isJamaah(p) },
                    "completedCount" to PrayerLog.computeCompletedCount(displayedLog.statuses),
                    "excused" to displayedLog.excused,
                    "notes" to Prayer.entries.associate { p ->
                        p.key to if (p == prayer) cleanNote else displayedLog.noteFor(p).take(PrayerLog.MAX_NOTE_LENGTH)
                    },
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mapOf<String, Any>(
                    "userId" to uid,
                    "dateKey" to dateKey,
                    "notes" to mapOf(prayer.key to cleanNote),
                    "updatedAt" to ts
                )
            }
            logRef.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLogCreated && !serverLogDates.contains(dateKey)) knownLogDates.remove(dateKey)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Adjusts one Qaza counter using full-create parity on first write and
     * `FieldValue.increment` on updates. [displayedLedger] supplies current
     * values to clamp at 0 and compute how many were made up with no read.
     */
    suspend fun adjustQaza(
        prayer: Prayer,
        delta: Int,
        countAsMadeUp: Boolean,
        currentCount: Int,
        currentTotalMadeUp: Int,
        displayedLedger: QazaLedger = QazaLedger()
    ): Result<Unit> {
        var path = "users/unauthenticated/qaza/ledger"
        var markedLedgerCreated = false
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
            val nextMadeUp = (currentTotalMadeUp + madeUpDelta).coerceIn(0, MAX_TOTAL_MADE_UP)
            val appliedMadeUp = nextMadeUp - currentTotalMadeUp.coerceIn(0, MAX_TOTAL_MADE_UP)

            val ledgerExists = ensureSingletonExists(ref, ledgerLoaded, knownLedgerExists, serverLedgerExists)
            if (!ledgerExists) markedLedgerCreated = knownLedgerExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = if (!ledgerExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "remaining" to Prayer.entries.associate { p ->
                        p.key to (if (p == prayer) newCount else displayedLedger.countFor(p)).coerceIn(0, MAX_QAZA_PER_PRAYER)
                    },
                    "totalMadeUp" to nextMadeUp,
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mutableMapOf<String, Any>(
                    "userId" to uid,
                    "remaining" to mapOf(prayer.key to FieldValue.increment(appliedDelta.toLong())),
                    "updatedAt" to ts
                ).also { map ->
                    if (appliedMadeUp != 0) {
                        map["totalMadeUp"] = FieldValue.increment(appliedMadeUp.toLong())
                    }
                }
            }
            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLedgerCreated && !serverLedgerExists.get()) knownLedgerExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun setQazaBacklog(
        counts: Map<Prayer, Int>,
        currentTotalMadeUp: Int = 0
    ): Result<Unit> {
        var path = "users/unauthenticated/qaza/ledger"
        var markedLedgerCreated = false
        return try {
            val uid = requireUserId()
            val ref = ledgerRef(uid)
            path = ref.path
            val remMap = Prayer.entries.associate { it.key to (counts[it] ?: 0).coerceIn(0, MAX_QAZA_PER_PRAYER) }

            val ledgerExists = ensureSingletonExists(ref, ledgerLoaded, knownLedgerExists, serverLedgerExists)
            if (!ledgerExists) markedLedgerCreated = knownLedgerExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "remaining" to remMap,
                "updatedAt" to ts
            )
            if (!ledgerExists) {
                fields["totalMadeUp"] = currentTotalMadeUp.coerceIn(0, MAX_TOTAL_MADE_UP)
                fields["createdAt"] = ts
            }

            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedLedgerCreated && !serverLedgerExists.get()) knownLedgerExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Increments the Tasbih counter with full-create parity on first write and
     * `FieldValue.increment` merges on updates. Returns true when a round completed.
     */
    suspend fun incrementTasbih(
        targetCount: Int,
        currentCount: Int,
        displayedState: TasbihState = TasbihState()
    ): Result<Boolean> {
        var path = "users/unauthenticated/tasbih/state"
        var markedTasbihCreated = false
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path

            val target = targetCount.coerceIn(1, 10_000)
            val roundDone = (currentCount + 1) >= target

            val tasbihExists = ensureSingletonExists(ref, tasbihLoaded, knownTasbihExists, serverTasbihExists)
            if (!tasbihExists) markedTasbihCreated = knownTasbihExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = if (!tasbihExists) {
                mapOf<String, Any>(
                    "userId" to uid,
                    "selectedPresetId" to displayedState.selectedPresetId.ifBlank { "subhanallah" }.take(64),
                    "currentCount" to if (roundDone) 0 else (currentCount + 1).coerceIn(0, 1_000_000),
                    "targetCount" to target,
                    "roundsCompleted" to (displayedState.roundsCompleted + if (roundDone) 1 else 0).coerceIn(0, 1_000_000),
                    "lifetimeTotal" to (displayedState.lifetimeTotal + 1).coerceIn(0, 10_000_000),
                    "customPresets" to serializePresets(displayedState.customPresets),
                    "createdAt" to ts,
                    "updatedAt" to ts
                )
            } else {
                mutableMapOf<String, Any>(
                    "userId" to uid,
                    "targetCount" to target,
                    "lifetimeTotal" to FieldValue.increment(1L),
                    "updatedAt" to ts
                ).also { map ->
                    if (roundDone) {
                        map["currentCount"] = 0
                        map["roundsCompleted"] = FieldValue.increment(1L)
                    } else {
                        map["currentCount"] = FieldValue.increment(1L)
                    }
                }
            }
            ref.set(fields, SetOptions.merge()).await()

            Result.success(roundDone)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedTasbihCreated && !serverTasbihExists.get()) knownTasbihExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun selectTasbihPreset(
        preset: TasbihPreset,
        displayedState: TasbihState = TasbihState()
    ): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        var markedTasbihCreated = false
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path
            val safeTarget = preset.target.coerceIn(1, 10_000)

            val tasbihExists = ensureSingletonExists(ref, tasbihLoaded, knownTasbihExists, serverTasbihExists)
            if (!tasbihExists) markedTasbihCreated = knownTasbihExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "selectedPresetId" to preset.id.take(64),
                "currentCount" to 0,
                "targetCount" to safeTarget,
                "updatedAt" to ts
            )
            if (!tasbihExists) {
                fields["roundsCompleted"] = displayedState.roundsCompleted.coerceIn(0, 1_000_000)
                fields["lifetimeTotal"] = displayedState.lifetimeTotal.coerceIn(0, 10_000_000)
                fields["customPresets"] = serializePresets(displayedState.customPresets)
                fields["createdAt"] = ts
            }

            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedTasbihCreated && !serverTasbihExists.get()) knownTasbihExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun resetTasbihCount(displayedState: TasbihState = TasbihState()): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        var markedTasbihCreated = false
        return try {
            val uid = requireUserId()
            val ref = tasbihRef(uid)
            path = ref.path

            val tasbihExists = ensureSingletonExists(ref, tasbihLoaded, knownTasbihExists, serverTasbihExists)
            if (!tasbihExists) markedTasbihCreated = knownTasbihExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "currentCount" to 0,
                "roundsCompleted" to 0,
                "updatedAt" to ts
            )
            if (!tasbihExists) {
                fields["selectedPresetId"] = displayedState.selectedPresetId.ifBlank { "subhanallah" }.take(64)
                fields["targetCount"] = displayedState.targetCount.coerceIn(1, 10_000)
                fields["lifetimeTotal"] = displayedState.lifetimeTotal.coerceIn(0, 10_000_000)
                fields["customPresets"] = serializePresets(displayedState.customPresets)
                fields["createdAt"] = ts
            }

            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedTasbihCreated && !serverTasbihExists.get()) knownTasbihExists.set(false)
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun addCustomTasbihPreset(
        label: String,
        arabic: String,
        target: Int,
        currentPresets: List<TasbihPreset>,
        displayedState: TasbihState = TasbihState()
    ): Result<Unit> {
        var path = "users/unauthenticated/tasbih/state"
        var markedTasbihCreated = false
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

            val tasbihExists = ensureSingletonExists(ref, tasbihLoaded, knownTasbihExists, serverTasbihExists)
            if (!tasbihExists) markedTasbihCreated = knownTasbihExists.compareAndSet(false, true)
            val ts = FieldValue.serverTimestamp()

            val fields = mutableMapOf<String, Any>(
                "userId" to uid,
                "selectedPresetId" to newPreset.id,
                "currentCount" to 0,
                "targetCount" to safeTarget,
                "customPresets" to serializePresets(updated),
                "updatedAt" to ts
            )
            if (!tasbihExists) {
                fields["roundsCompleted"] = displayedState.roundsCompleted.coerceIn(0, 1_000_000)
                fields["lifetimeTotal"] = displayedState.lifetimeTotal.coerceIn(0, 10_000_000)
                fields["createdAt"] = ts
            }

            ref.set(fields, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (markedTasbihCreated && !serverTasbihExists.get()) knownTasbihExists.set(false)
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
        val notesRaw = data["notes"] as? Map<*, *>
        val statuses = Prayer.entries.associateWith { p ->
            PrayerStatus.safeValueOf(statusRaw?.get(p.key) as? String)
        }
        val jamaah = Prayer.entries.associateWith { p ->
            (jamaahRaw?.get(p.key) as? Boolean) ?: false
        }
        val notes = Prayer.entries.associateWith { p ->
            ((notesRaw?.get(p.key) as? String) ?: "").take(PrayerLog.MAX_NOTE_LENGTH)
        }
        return PrayerLog(
            userId = (data["userId"] as? String) ?: uid,
            dateKey = (data["dateKey"] as? String) ?: snap.id,
            statuses = statuses,
            jamaahFlags = jamaah,
            completedCount = PrayerLog.computeCompletedCount(statuses),
            excused = (data["excused"] as? Boolean) ?: false,
            notes = notes,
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
