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
import com.example.platform.LocationHelper
import com.example.reminders.PrayerReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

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

    private fun <T> observeAsUiState(flow: kotlinx.coroutines.flow.Flow<T>, fallbackMsg: String): StateFlow<UiState<T>> =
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
        repository.observePreferences().onEach { prefs ->
            // Keep local reminder alarms synced to latest cloud preferences
            PrayerReminderScheduler.scheduleAll(appContext, prefs)
        },
        "Failed to load preferences."
    )

    val prayerLogsState: StateFlow<UiState<Map<String, PrayerLog>>> = observeAsUiState(
        repository.observePrayerLogs(),
        "Failed to load prayer logs."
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

    fun currentPreferences(): UserPreferences =
        (preferencesState.value as? UiState.Success)?.data ?: UserPreferences(userId = userId)

    fun currentLogs(): Map<String, PrayerLog> =
        (prayerLogsState.value as? UiState.Success)?.data ?: emptyMap()

    fun currentLedger(): QazaLedger =
        (qazaLedgerState.value as? UiState.Success)?.data ?: QazaLedger(userId = userId)

    fun setPrayerStatus(dateKey: String, prayer: Prayer, newStatus: PrayerStatus) {
        val prefs = currentPreferences()
        val prevStatus = currentLogs()[dateKey]?.statusOf(prayer) ?: PrayerStatus.UNLOGGED
        viewModelScope.launch {
            val result = repository.setPrayerStatus(
                dateKey = dateKey,
                prayer = prayer,
                newStatus = newStatus,
                autoTrackQaza = prefs.autoTrackQaza
            )
            result.onSuccess { qazaDelta ->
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
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not save prayer status."))
            }
        }
    }

    fun undoMissedPrayer(dateKey: String, prayer: Prayer, previousStatus: PrayerStatus) {
        setPrayerStatus(dateKey, prayer, previousStatus)
    }

    fun toggleJamaah(dateKey: String, prayer: Prayer, isJamaah: Boolean) {
        viewModelScope.launch {
            repository.toggleJamaah(dateKey, prayer, isJamaah)
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Jama'ah status."))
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
        savePreferences(updated)
        _feedback.tryEmit(FeedbackEvent.Message("Location set to ${preset.name}."))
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
        savePreferences(updated)
        _feedback.tryEmit(FeedbackEvent.Message("Custom location saved."))
    }

    fun refreshGpsLocation() {
        if (_isFetchingGps.value) return
        viewModelScope.launch {
            _isFetchingGps.value = true
            val result = LocationHelper.fetchCurrentLocation(appContext)
            _isFetchingGps.value = false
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
                savePreferences(updated)
                _feedback.emit(FeedbackEvent.Message("Location updated to ${resolved.cityLabel}."))
            }.onFailure { err ->
                _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "GPS lookup failed."))
            }
        }
    }

    private fun savePreferences(prefs: UserPreferences) {
        viewModelScope.launch {
            repository.savePreferences(prefs)
                .onSuccess {
                    PrayerReminderScheduler.scheduleAll(appContext, prefs)
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not save settings."))
                }
        }
    }

    fun adjustQaza(prayer: Prayer, delta: Int, countAsMadeUp: Boolean) {
        viewModelScope.launch {
            repository.adjustQaza(prayer, delta, countAsMadeUp)
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Qaza ledger."))
                }
        }
    }

    fun setQazaBacklog(counts: Map<Prayer, Int>) {
        viewModelScope.launch {
            repository.setQazaBacklog(counts)
                .onSuccess {
                    _feedback.emit(FeedbackEvent.Message("Qaza backlog updated."))
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not set Qaza backlog."))
                }
        }
    }

    fun incrementTasbih() {
        viewModelScope.launch {
            repository.incrementTasbih()
                .onSuccess { completedRound ->
                    if (completedRound) _feedback.emit(FeedbackEvent.TasbihRoundComplete)
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not update Tasbih."))
                }
        }
    }

    fun selectTasbihPreset(preset: TasbihPreset) {
        viewModelScope.launch {
            repository.selectTasbihPreset(preset)
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not change dhikr preset."))
                }
        }
    }

    fun resetTasbihCount() {
        viewModelScope.launch {
            repository.resetTasbihCount()
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not reset Tasbih."))
                }
        }
    }

    fun addCustomTasbihPreset(label: String, arabic: String, target: Int) {
        viewModelScope.launch {
            repository.addCustomTasbihPreset(label, arabic, target)
                .onSuccess {
                    _feedback.emit(FeedbackEvent.Message("Custom dhikr saved."))
                }
                .onFailure { err ->
                    _feedback.emit(FeedbackEvent.Message(err.localizedMessage ?: "Could not add preset."))
                }
        }
    }

    fun generateQazaPlan(dailyMinutes: Int = 20) {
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
