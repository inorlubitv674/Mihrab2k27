package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp

enum class Prayer(val key: String, val displayName: String, val arabicName: String) {
    FAJR("fajr", "Fajr", "الفجر"),
    DHUHR("dhuhr", "Dhuhr", "الظهر"),
    ASR("asr", "Asr", "العصر"),
    MAGHRIB("maghrib", "Maghrib", "المغرب"),
    ISHA("isha", "Isha", "العشاء");

    companion object {
        fun fromKey(key: String): Prayer? = entries.firstOrNull { it.key == key }
    }
}

enum class PrayerStatus(val label: String) {
    UNLOGGED("Unlogged"),
    ON_TIME("On Time"),
    LATE("Late"),
    MISSED("Missed");

    val countsAsDone: Boolean get() = this == ON_TIME || this == LATE

    companion object {
        fun safeValueOf(raw: String?): PrayerStatus =
            entries.firstOrNull { it.name == raw } ?: UNLOGGED
    }
}

enum class LocationMode {
    GPS,
    MANUAL;

    companion object {
        fun safeValueOf(raw: String?): LocationMode =
            entries.firstOrNull { it.name == raw } ?: MANUAL
    }
}

enum class CalcMethod(val label: String, val shortLabel: String) {
    MWL("Muslim World League", "MWL"),
    ISNA("ISNA (North America)", "ISNA"),
    UMM_AL_QURA("Umm al-Qura (Makkah)", "Makkah"),
    EGYPTIAN("Egyptian General Authority", "Egypt"),
    KARACHI("Univ. of Islamic Sciences, Karachi", "Karachi");

    companion object {
        fun safeValueOf(raw: String?): CalcMethod =
            entries.firstOrNull { it.name == raw } ?: MWL
    }
}

enum class AsrSchool(val label: String) {
    SHAFI("Standard (Shafi'i / Maliki / Hanbali)"),
    HANAFI("Hanafi");

    companion object {
        fun safeValueOf(raw: String?): AsrSchool =
            entries.firstOrNull { it.name == raw } ?: SHAFI
    }
}

enum class AppThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun safeValueOf(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

enum class HighLatRule(val label: String) {
    MIDDLE_OF_THE_NIGHT("Middle of the Night"),
    SEVENTH_OF_THE_NIGHT("Seventh of the Night"),
    TWILIGHT_ANGLE("Twilight Angle");

    companion object {
        fun safeValueOf(raw: String?): HighLatRule =
            entries.firstOrNull { it.name == raw } ?: MIDDLE_OF_THE_NIGHT
    }
}

@Keep
data class CityPreset(
    val name: String,
    val countryCode: String,
    val latitude: Double,
    val longitude: Double,
    val timezoneId: String
)

@Keep
data class UserPreferences(
    val userId: String = "",
    val locationMode: LocationMode = LocationMode.MANUAL,
    val cityLabel: String = "Makkah, Saudi Arabia",
    val latitude: Double = 21.4225,
    val longitude: Double = 39.8262,
    val timezoneId: String = "Asia/Riyadh",
    val countryCode: String = "SA",
    val calculationMethod: CalcMethod = CalcMethod.UMM_AL_QURA,
    val madhab: AsrSchool = AsrSchool.SHAFI,
    val highLatitudeRule: HighLatRule = HighLatRule.MIDDLE_OF_THE_NIGHT,
    val prayerAdjustments: Map<Prayer, Int> = Prayer.entries.associateWith { 0 },
    val hijriOffsetDays: Int = 0,
    val autoTrackQaza: Boolean = true,
    val remindersEnabled: Boolean = true,
    val perPrayerReminders: Map<Prayer, Boolean> = Prayer.entries.associateWith { true },
    val leadTimeMinutes: Int = 0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun adjustmentFor(prayer: Prayer): Int = (prayerAdjustments[prayer] ?: 0).coerceIn(-30, 30)
    fun isReminderOn(prayer: Prayer): Boolean = perPrayerReminders[prayer] ?: true
}

@Keep
data class PrayerLog(
    val userId: String = "",
    val dateKey: String = "",
    val statuses: Map<Prayer, PrayerStatus> = Prayer.entries.associateWith { PrayerStatus.UNLOGGED },
    val jamaahFlags: Map<Prayer, Boolean> = Prayer.entries.associateWith { false },
    val completedCount: Int = 0,
    val excused: Boolean = false,
    val notes: Map<Prayer, String> = Prayer.entries.associateWith { "" },
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun statusOf(prayer: Prayer): PrayerStatus = statuses[prayer] ?: PrayerStatus.UNLOGGED
    fun isJamaah(prayer: Prayer): Boolean = jamaahFlags[prayer] ?: false
    fun noteFor(prayer: Prayer): String = notes[prayer].orEmpty()

    companion object {
        const val MAX_NOTE_LENGTH = 240

        fun computeCompletedCount(statuses: Map<Prayer, PrayerStatus>): Int =
            Prayer.entries.count { (statuses[it] ?: PrayerStatus.UNLOGGED).countsAsDone }

        fun emptyFor(userId: String, dateKey: String): PrayerLog = PrayerLog(
            userId = userId,
            dateKey = dateKey
        )
    }
}

@Keep
data class QazaLedger(
    val userId: String = "",
    val remaining: Map<Prayer, Int> = Prayer.entries.associateWith { 0 },
    val totalMadeUp: Int = 0,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun countFor(prayer: Prayer): Int = (remaining[prayer] ?: 0).coerceAtLeast(0)
    val totalRemaining: Int get() = Prayer.entries.sumOf { countFor(it) }
}

@Keep
data class TasbihPreset(
    val id: String,
    val label: String,
    val arabic: String,
    val target: Int,
    val isCustom: Boolean = false
) {
    companion object {
        val BUILT_IN: List<TasbihPreset> = listOf(
            TasbihPreset("subhanallah", "SubhanAllah", "سبحان الله", 33),
            TasbihPreset("alhamdulillah", "Alhamdulillah", "الحمد لله", 33),
            TasbihPreset("allahuakbar", "Allahu Akbar", "الله أكبر", 34),
            TasbihPreset("astaghfirullah", "Astaghfirullah", "أستغفر الله", 100),
            TasbihPreset("la_ilaha_illallah", "La ilaha illallah", "لا إله إلا الله", 100)
        )
    }
}

@Keep
data class TasbihState(
    val userId: String = "",
    val selectedPresetId: String = "subhanallah",
    val currentCount: Int = 0,
    val targetCount: Int = 33,
    val roundsCompleted: Int = 0,
    val lifetimeTotal: Int = 0,
    val customPresets: List<TasbihPreset> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val allPresets: List<TasbihPreset> get() = TasbihPreset.BUILT_IN + customPresets
    val activePreset: TasbihPreset
        get() = allPresets.firstOrNull { it.id == selectedPresetId } ?: TasbihPreset.BUILT_IN.first()
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface PlannerUiState {
    data object Idle : PlannerUiState
    data object Loading : PlannerUiState
    data class Streaming(val text: String) : PlannerUiState
    data class Success(val text: String) : PlannerUiState
    data class Error(val message: String) : PlannerUiState
}
