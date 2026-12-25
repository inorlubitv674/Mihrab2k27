package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.CityPreset
import com.example.data.HighLatRule
import com.example.data.LocationMode
import com.example.data.MihrabRepository
import com.example.data.PlannerUiState
import com.example.data.Prayer
import com.example.data.PrayerLog
import com.example.data.PrayerStatus
import com.example.data.QazaLedger
import com.example.data.QazaPlannerRepository
import com.example.data.TasbihPreset
import com.example.data.TasbihState
import com.example.data.UiState
import com.example.data.UserPreferences
import com.example.domain.CountryDefaults
import com.example.domain.PrayerTimeCalculator
import com.example.domain.StreakCalculator
import com.example.domain.StreakMetrics
import com.example.platform.LocationHelper
import com.example.reminders.LocalPreferencesCache
import com.example.reminders.PrayerReminderScheduler
import com.example.widget.MihrabWidgetUpdater
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

sealed interface FeedbackEvent {
    data class Message(val text: String) : FeedbackEvent
    data class PrayerMissedWithAutoQaza(
        val dateKey: String,
        val prayer: Prayer,
        val previousStatus: PrayerStatus
    ) : FeedbackEvent
    data object TasbihRoundComplete : FeedbackEvent
}

class MihrabViewModel(
    private val userId: String,
    private val repository: MihrabRepository,
    private val plannerRepository: QazaPlannerRepository,
    private val appContext: Context
) : ViewModel() {

    private fun <T> observeAsUiState(
        flow: kotlinx.coroutines.flow.Flow<T>,
        fallbackMsg: String
    ): StateFlow<UiState<T>> =
        flow
            .map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(UiState.Error(root.message ?: fallbackMsg))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = UiState.Loading
            )

    val preferencesState: StateFlow<UiState<UserPreferences>> = observeAsUiState(
        repository.observePreferences(),
        "Failed to load preferences."
    )

    /**
     * Optimistic overlay for prayer logs. The repository listener is the source
     * of truth, but every tap writes a *local* optimistic entry here so the UI
     * updates in the same frame (no waiting on a server round-trip). When the
     * server snapshot converges to the same statuses/jamaah, the overlay entry
     * is dropped automatically in [mergeLogs], so there is never a flicker and
     * later server-side edits (e.g. another device) are never masked.
     */
    private val _optimisticLogs = MutableStateFlow(emptyMap<String, PrayerLog>())

    val prayerLogsState: StateFlow<UiState<Map<String, PrayerLog>>> =
        combine(repository.observePrayerLogs(), _optimisticLogs) { base, overlay ->
            mergeLogs(base, overlay)
        }
            // Merge + downstream work runs on Default, never on the main thread.
            .flowOn(Dispatchers.Default)
            .map<Map<String, PrayerLog>, UiState<Map<String, PrayerLog>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                emit(UiState.Error(root.message ?: "Failed to load prayer logs."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = UiState.Loading
            )

    /** Minute ticker so streak/“today” stay correct across midnight without a per-frame clock. */
    private val minuteTick = kotlinx.coroutines.flow.flow {
        while (true) {
            emit(Unit)
            delay(60_000L)
        }
    }

    /**
     * Streak + heatmap metrics computed off the main thread and cached. Previously
     * every visit to the Streaks tab re-ran this on the main thread during composition.
     */
    val streakMetrics: StateFlow<StreakMetrics> = combine(
        preferencesState,
        prayerLogsState,
        minuteTick
    ) { prefsUi, logsUi, _ ->
        val prefs = (prefsUi as? UiState.Success)?.data
        val logs = (logsUi as? UiState.Success)?.data ?: emptyMap()
        val zone = PrayerTimeCalculator.resolveZoneId(prefs?.timezoneId ?: "Asia/Riyadh")
        StreakCalculator.calculate(logs, LocalDate.now(zone))
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = StreakCalculator.calculate(emptyMap(), LocalDate.now())
        )

    val qazaLedgerState: StateFlow<UiState<QazaLedger>> = observeAsUiState(
        repository.observeQazaLedger(),
        "Failed to load Qaza ledger."
    )

    val tasbihState: StateFlow<UiState<TasbihState>> = observeAsUiState(
        repository.observeTasbihState(),
        "Failed to load Tasbih state."
    )

    private val _feedback = MutableSharedFlow<FeedbackEvent>(extraBufferCapacity = 8)
    val feedback: SharedFlow<FeedbackEvent> = _feedback.asSharedFlow()

    private val _isFetchingGps = MutableStateFlow(false)
    val isFetchingGps: StateFlow<Boolean> = _isFetchingGps.asStateFlow()

    private val _plannerState = MutableStateFlow<PlannerUiState>(PlannerUiState.Idle)
    val plannerState: StateFlow<PlannerUiState> = _plannerState.asStateFlow()

    private var plannerJob: Job? = null

    init {
        // Reminder rescheduling is moved off the main thread and debounced so a
        // single preference tweak (or rapid successive ones) never blocks UI
        // work, and only scheduling-relevant fields trigger a recompute.
        observeAndScheduleReminders()
        observeAndSyncWidgets()
    }

    private fun observeAndSyncWidgets() {
        viewModelScope.launch(Dispatchers.IO) {
            combine(
                preferencesState.mapNotNull { (it as? UiState.Success)?.data },
                prayerLogsState.mapNotNull { (it as? UiState.Success)?.data }
            ) { prefs, logs ->
                prefs to logs
            }.collect { (prefs, logs) ->
                val zoneId = PrayerTimeCalculator.resolveZoneId(prefs.timezoneId)
                val todayKey = StreakCalculator.formatDateKey(LocalDate.now(zoneId))
                LocalPreferencesCache.save(appContext, prefs)
                LocalPreferencesCache.saveTodayLog(appContext, todayKey, logs[todayKey])
                runCatching { MihrabWidgetUpdater.updateAll(appContext) }
            }
        }
    }

    private fun observeAndScheduleReminders() {
        viewModelScope.launch(Dispatchers.IO) {
            var lastSignature: String? = null
            preferencesState
                .mapNotNull { (it as? UiState.Success)?.data }
                .collect { prefs ->
                    val sig = reminderSignature(prefs)
                    if (sig == lastSignature) return@collect
                    delay(400) // coalesce rapid bursts (e.g. onboarding)
                    val newest = (preferencesState.value as? UiState.Success)?.data ?: return@collect
                    if (reminderSignature(newest) == sig) {
                        lastSignature = sig
                        runCatching { PrayerReminderScheduler.scheduleAll(appContext, newest) }
                    }
                }
        }
    }

    private fun reminderSignature(p: UserPreferences): String = buildString {
        append(p.timezoneId).append('|')
        append(String.format(Locale.US, "%.4f", p.latitude)).append('|')
            .append(String.format(Locale.US, "%.4f", p.longitude)).append('|')
        append(p.calculationMethod.name).append('|').append(p.madhab.name).append('|')
        append(p.highLatitudeRule.name).append('|')
        Prayer.entries.forEach { prayer -> append(p.adjustmentFor(prayer)).append(',') }
        append('|')
        append(p.remindersEnabled).append('|')
        append(p.hijriOffsetDays).append('|')
        append(p.leadTimeMinutes).append('|')
        Prayer.entries.forEach { append(if (p.isReminderOn(it)) '1' else '0') }
    }

    private fun mergeLogs(
        base: Map<String, PrayerLog>,
        overlay: Map<String, PrayerLog>
    ): Map<String, PrayerLog> {
        if (overlay.isEmpty()) return base
        val out = base.toMutableMap()
        for ((key, optimistic) in overlay) {
            val server = base[key]
            // Server has caught up to the optimistic value (ignore sync-only
            // timestamps) -> drop the overlay so later server edits win.
            if (server != null &&
                server.statuses == optimistic.statuses &&
                server.jamaahFlags == optimistic.jamaahFlags &&
                server.completedCount == optimistic.completedCount &&
                server.excused == optimistic.excused &&
                server.notes == optimistic.notes
            ) {
                continue
            }
            out[key] = optimistic
        }
        return out
    }

    private val optimisticSeqByDate = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val optimisticSeqCounter = java.util.concurrent.atomic.AtomicLong(0L)

    private fun optimisticBaseLog(dateKey: String): PrayerLog =
        _optimisticLogs.value[dateKey]
            ?: currentLogs()[dateKey]
            ?: PrayerLog.emptyFor(userId, dateKey)

    private fun optimisticUpdate(dateKey: String, mutate: PrayerLog.() -> PrayerLog): Long {
        val current = optimisticBaseLog(dateKey)
        val seq = optimisticSeqCounter.incrementAndGet()
        optimisticSeqByDate[dateKey] = seq
        _optimisticLogs.value = _optimisticLogs.value + (dateKey to current.mutate())
        return seq
    }

    /** Removes the optimistic overlay only if no newer tap for [dateKey] is still in flight. */
    private fun rollbackOptimistic(dateKey: String, seq: Long) {
        if (optimisticSeqByDate[dateKey] == seq) {
            _optimisticLogs.value = _optimisticLogs.value - dateKey
        }
    }

    fun currentPreferences(): UserPreferences =
        (preferencesState.value as? UiState.Success)?.data ?: UserPreferences(userId = userId)

    fun currentLogs(): Map<String, PrayerLog> =
        (prayerLogsState.value as? UiState.Success)?.data ?: emptyMap()

    fun currentLedger(): QazaLedger =
        (qazaLedgerState.value as? UiState.Success)?.data ?: QazaLedger(userId = userId)

    /** Prevents a write built from fallback defaults while the real snapshot is unavailable. */
    private fun rejectIfUnavailable(vararg states: UiState<*>): Boolean {
        if (states.all { it is UiState.Success }) return false
        _feedback.tryEmit(
            FeedbackEvent.Message("Data is not available yet. Please try again.")
        )
        return true
    }

    fun setPrayerStatus(dateKey: String, prayer: Prayer, newStatus: PrayerStatus) {
        if (rejectIfUnavailable(preferencesState.value, prayerLogsState.value)) return
        val prefs = currentPreferences()
        if (prefs.autoTrackQaza && rejectIfUnavailable(qazaLedgerState.value)) return
        val baseLog = optimisticBaseLog(dateKey)
        val prevStatus = baseLog.statusOf(prayer)
        val displayedLedger = currentLedger()

        // Optimistic: reflect the tap immediately, before any network call.
        val seq = optimisticUpdate(dateKey) {
            val newStatuses = statuses.toMutableMap().apply { put(prayer, newStatus) }
            copy(
                statuses = newStatuses,
                completedCount = PrayerLog.computeCompletedCount(newStatuses),
                jamaahFlags = if (!newStatus.countsAsDone) {
                    jamaahFlags.toMutableMap().apply { put(prayer, false) }
                } else {
                    jamaahFlags
                }
            )
        }

        viewModelScope.launch {
            val result = repository.setPrayerStatus(
                dateKey = dateKey,
                prayer = prayer,
                newStatus = newStatus,
                autoTrackQaza = prefs.autoTrackQaza,
                previousStatus = prevStatus,
                displayedLog = baseLog,
                displayedLedger = displayedLedger
            )
            result.onSuccess { qazaDelta ->
                rollbackOptimistic(dateKey, seq)
                if (qazaDelta > 0 && prefs.autoTrackQaza) {
                    _feedback.emit(
                        FeedbackEvent.PrayerMissedWithAutoQaza(
                            dateKey = dateKey,
                            prayer = prayer,
                            previousStatus = prevStatus
                        )
                    )
                }
            }.onFailure { err ->
                rollbackOptimistic(dateKey, seq)
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not save prayer status."))
            }
        }
    }

    fun undoMissedPrayer(dateKey: String, prayer: Prayer, previousStatus: PrayerStatus) {
        setPrayerStatus(dateKey, prayer, previousStatus)
    }

    fun toggleJamaah(dateKey: String, prayer: Prayer, isJamaah: Boolean) {
        if (rejectIfUnavailable(preferencesState.value, prayerLogsState.value)) return
        val prefs = currentPreferences()
        if (prefs.autoTrackQaza && rejectIfUnavailable(qazaLedgerState.value)) return
        val displayedLedger = currentLedger()
        val baseLog = optimisticBaseLog(dateKey)
        val prevStatus = baseLog.statusOf(prayer)

        val seq = optimisticUpdate(dateKey) {
            val newJamaah = jamaahFlags.toMutableMap().apply { put(prayer, isJamaah) }
            val newStatuses = if (isJamaah && !prevStatus.countsAsDone) {
                statuses.toMutableMap().apply { put(prayer, PrayerStatus.ON_TIME) }
            } else {
                statuses
            }
            copy(
                jamaahFlags = newJamaah,
                statuses = newStatuses,
                completedCount = PrayerLog.computeCompletedCount(newStatuses)
            )
        }

        viewModelScope.launch {
            repository.toggleJamaah(
                dateKey = dateKey,
                prayer = prayer,
                isJamaah = isJamaah,
                previousStatus = prevStatus,
                displayedLog = baseLog,
                autoTrackQaza = prefs.autoTrackQaza,
                displayedLedger = displayedLedger
            ).onSuccess {
                rollbackOptimistic(dateKey, seq)
            }.onFailure { err ->
                rollbackOptimistic(dateKey, seq)
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Jama'ah status."))
            }
        }
    }

    fun setDayExcused(dateKey: String, excused: Boolean) {
        if (rejectIfUnavailable(prayerLogsState.value)) return
        val baseLog = optimisticBaseLog(dateKey)
        val seq = optimisticUpdate(dateKey) { copy(excused = excused) }

        viewModelScope.launch {
            repository.setDayExcused(
                dateKey = dateKey,
                excused = excused,
                displayedLog = baseLog
            ).onSuccess {
                rollbackOptimistic(dateKey, seq)
                if (excused) {
                    _feedback.emit(FeedbackEvent.Message("Day marked excused — streak protected."))
                }
            }.onFailure { err ->
                rollbackOptimistic(dateKey, seq)
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update excused day."))
            }
        }
    }

    fun setPrayerNote(dateKey: String, prayer: Prayer, note: String) {
        if (rejectIfUnavailable(prayerLogsState.value)) return
        val baseLog = optimisticBaseLog(dateKey)
        val cleanNote = note.trim().take(PrayerLog.MAX_NOTE_LENGTH)
        val seq = optimisticUpdate(dateKey) {
            copy(notes = notes.toMutableMap().apply { put(prayer, cleanNote) })
        }

        viewModelScope.launch {
            repository.setPrayerNote(
                dateKey = dateKey,
                prayer = prayer,
                note = cleanNote,
                displayedLog = baseLog
            ).onSuccess {
                rollbackOptimistic(dateKey, seq)
            }.onFailure { err ->
                rollbackOptimistic(dateKey, seq)
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not save reflection note."))
            }
        }
    }

    fun togglePerPrayerReminder(prayer: Prayer, enabled: Boolean) {
        val prefs = currentPreferences()
        val nextMap = prefs.perPrayerReminders.toMutableMap().apply { put(prayer, enabled) }
        savePreferences(prefs.copy(perPrayerReminders = nextMap))
    }

    fun updateCalculationMethod(method: CalcMethod) {
        savePreferences(currentPreferences().copy(calculationMethod = method))
    }

    fun updateMadhab(madhab: AsrSchool) {
        savePreferences(currentPreferences().copy(madhab = madhab))
    }

    fun updateHighLatRule(rule: HighLatRule) {
        savePreferences(currentPreferences().copy(highLatitudeRule = rule))
    }

    fun updatePrayerAdjustment(prayer: Prayer, minutes: Int) {
        val prefs = currentPreferences()
        val nextMap = prefs.prayerAdjustments.toMutableMap().apply { put(prayer, minutes.coerceIn(-30, 30)) }
        savePreferences(prefs.copy(prayerAdjustments = nextMap))
    }

    fun updateHijriOffset(offsetDays: Int) {
        savePreferences(currentPreferences().copy(hijriOffsetDays = offsetDays.coerceIn(-2, 2)))
    }

    fun updateAutoTrackQaza(enabled: Boolean) {
        savePreferences(currentPreferences().copy(autoTrackQaza = enabled))
    }

    fun updateRemindersEnabled(enabled: Boolean) {
        savePreferences(currentPreferences().copy(remindersEnabled = enabled))
    }

    /** Recomputes alarms after returning from system permission/settings screens. */
    fun refreshReminders() {
        val prefs = (preferencesState.value as? UiState.Success)?.data ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { PrayerReminderScheduler.scheduleAll(appContext, prefs) }
        }
    }

    fun updateLeadTime(minutes: Int) {
        savePreferences(currentPreferences().copy(leadTimeMinutes = minutes))
    }

    fun selectManualCity(preset: CityPreset) {
        val regionDefaults = CountryDefaults.defaultsForCountry(preset.countryCode)
        val highLat = CountryDefaults.defaultHighLatitudeRule(preset.latitude)
        val updated = currentPreferences().copy(
            locationMode = LocationMode.MANUAL,
            cityLabel = preset.name,
            latitude = preset.latitude,
            longitude = preset.longitude,
            timezoneId = preset.timezoneId,
            countryCode = preset.countryCode,
            calculationMethod = regionDefaults.method,
            madhab = regionDefaults.madhab,
            highLatitudeRule = highLat
        )
        savePreferences(updated) {
            _feedback.tryEmit(FeedbackEvent.Message("Location set to ${preset.name}."))
        }
    }

    fun saveCustomCoordinates(
        label: String,
        latitude: Double,
        longitude: Double,
        timezoneId: String
    ) {
        val updated = currentPreferences().copy(
            locationMode = LocationMode.MANUAL,
            cityLabel = label.trim().ifBlank { "Custom Location" },
            latitude = latitude.coerceIn(-90.0, 90.0),
            longitude = longitude.coerceIn(-180.0, 180.0),
            timezoneId = timezoneId.trim().ifBlank { "UTC" },
            highLatitudeRule = CountryDefaults.defaultHighLatitudeRule(latitude)
        )
        savePreferences(updated) {
            _feedback.tryEmit(FeedbackEvent.Message("Custom location saved."))
        }
    }

    fun refreshGpsLocation() {
        if (_isFetchingGps.value || rejectIfUnavailable(preferencesState.value)) return
        viewModelScope.launch {
            _isFetchingGps.value = true
            val result = try {
                LocationHelper.fetchCurrentLocation(appContext)
            } finally {
                _isFetchingGps.value = false
            }
            result.onSuccess { resolved ->
                val defaults = CountryDefaults.defaultsForCountry(resolved.countryCode)
                val updated = currentPreferences().copy(
                    locationMode = LocationMode.GPS,
                    cityLabel = resolved.cityLabel,
                    latitude = resolved.latitude,
                    longitude = resolved.longitude,
                    timezoneId = resolved.timezoneId,
                    countryCode = resolved.countryCode,
                    calculationMethod = defaults.method,
                    madhab = defaults.madhab,
                    highLatitudeRule = CountryDefaults.defaultHighLatitudeRule(resolved.latitude)
                )
                savePreferences(updated) {
                    _feedback.emit(FeedbackEvent.Message("Location updated to ${resolved.cityLabel}."))
                }
            }.onFailure { err ->
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "GPS lookup failed."))
            }
        }
    }

    private fun savePreferences(prefs: UserPreferences, onSaved: () -> Unit = {}) {
        if (rejectIfUnavailable(preferencesState.value)) return
        viewModelScope.launch {
            repository.savePreferences(prefs)
                .onSuccess { onSaved() }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not save settings."))
                }
        }
    }

    fun adjustQaza(prayer: Prayer, delta: Int, countAsMadeUp: Boolean) {
        if (rejectIfUnavailable(qazaLedgerState.value)) return
        val ledger = currentLedger()
        val currentCount = ledger.countFor(prayer)
        val totalMadeUp = ledger.totalMadeUp
        viewModelScope.launch {
            repository.adjustQaza(
                prayer = prayer,
                delta = delta,
                countAsMadeUp = countAsMadeUp,
                currentCount = currentCount,
                currentTotalMadeUp = totalMadeUp,
                displayedLedger = ledger
            ).onFailure { err ->
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Qaza ledger."))
            }
        }
    }

    fun setQazaBacklog(counts: Map<Prayer, Int>) {
        if (rejectIfUnavailable(qazaLedgerState.value)) return
        val totalMadeUp = currentLedger().totalMadeUp
        viewModelScope.launch {
            repository.setQazaBacklog(counts, currentTotalMadeUp = totalMadeUp)
                .onSuccess {
                    _feedback.emit(FeedbackEvent.Message("Qaza backlog updated."))
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not set Qaza backlog."))
                }
        }
    }

    fun incrementTasbih() {
        if (rejectIfUnavailable(tasbihState.value)) return
        val state = (tasbihState.value as? UiState.Success)?.data ?: TasbihState(userId = userId)
        val target = state.targetCount
        val current = state.currentCount
        viewModelScope.launch {
            repository.incrementTasbih(targetCount = target, currentCount = current, displayedState = state)
                .onSuccess { completedRound ->
                    if (completedRound) _feedback.emit(FeedbackEvent.TasbihRoundComplete)
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Tasbih."))
                }
        }
    }

    fun selectTasbihPreset(preset: TasbihPreset) {
        if (rejectIfUnavailable(tasbihState.value)) return
        val state = (tasbihState.value as? UiState.Success)?.data ?: TasbihState(userId = userId)
        viewModelScope.launch {
            repository.selectTasbihPreset(preset, displayedState = state)
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not change dhikr preset."))
                }
        }
    }

    fun resetTasbihCount() {
        if (rejectIfUnavailable(tasbihState.value)) return
        val state = (tasbihState.value as? UiState.Success)?.data ?: TasbihState(userId = userId)
        viewModelScope.launch {
            repository.resetTasbihCount(displayedState = state)
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not reset Tasbih."))
                }
        }
    }

    fun addCustomTasbihPreset(label: String, arabic: String, target: Int) {
        if (rejectIfUnavailable(tasbihState.value)) return
        val state = (tasbihState.value as? UiState.Success)?.data ?: TasbihState(userId = userId)
        viewModelScope.launch {
            repository.addCustomTasbihPreset(label, arabic, target, state.customPresets, displayedState = state)
                .onSuccess {
                    _feedback.emit(FeedbackEvent.Message("Custom dhikr saved."))
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not add preset."))
                }
        }
    }

    fun generateQazaPlan(dailyMinutes: Int = 20) {
        if (rejectIfUnavailable(preferencesState.value, prayerLogsState.value, qazaLedgerState.value)) return
        plannerJob?.cancel()
        val prefs = currentPreferences()
        val zoneId = PrayerTimeCalculator.resolveZoneId(prefs.timezoneId)
        val today = LocalDate.now(zoneId)
        val logs = currentLogs()
        val ledger = currentLedger()
        val metrics = StreakCalculator.calculate(logs, today)
        val missed30 = StreakCalculator.missedBreakdownLast30Days(logs, today)

        plannerJob = viewModelScope.launch {
            plannerRepository.streamPlan(
                backlog = Prayer.entries.associateWith { ledger.countFor(it) },
                missedLast30Days = missed30,
                completionRatePercent = (metrics.completionRate30Days * 100).toInt(),
                dailyMinutesAvailable = dailyMinutes
            ).collect { state ->
                _plannerState.value = state
            }
        }
    }

    fun clearPlannerState() {
        plannerJob?.cancel()
        _plannerState.value = PlannerUiState.Idle
    }
}
