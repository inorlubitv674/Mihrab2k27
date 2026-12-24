package com.example.domain

import com.example.data.AsrSchool
import com.example.data.CalcMethod
import com.example.data.CityPreset
import com.example.data.HighLatRule
import kotlin.math.abs

data class RegionCalcDefaults(
    val method: CalcMethod,
    val madhab: AsrSchool
)

object CountryDefaults {
    val CURATED_CITIES: List<CityPreset> = listOf(
        CityPreset("Makkah, Saudi Arabia", "SA", 21.4225, 39.8262, "Asia/Riyadh"),
        CityPreset("Madinah, Saudi Arabia", "SA", 24.4672, 39.6111, "Asia/Riyadh"),
        CityPreset("Karachi, Pakistan", "PK", 24.8607, 67.0011, "Asia/Karachi"),
        CityPreset("Lahore, Pakistan", "PK", 31.5204, 74.3587, "Asia/Karachi"),
        CityPreset("London, United Kingdom", "GB", 51.5074, -0.1278, "Europe/London"),
        CityPreset("New York, USA", "US", 40.7128, -74.0060, "America/New_York"),
        CityPreset("Toronto, Canada", "CA", 43.6532, -79.3832, "America/Toronto"),
        CityPreset("Cairo, Egypt", "EG", 30.0444, 31.2357, "Africa/Cairo"),
        CityPreset("Istanbul, Turkey", "TR", 41.0082, 28.9784, "Europe/Istanbul"),
        CityPreset("Kuala Lumpur, Malaysia", "MY", 3.1390, 101.6869, "Asia/Kuala_Lumpur"),
        CityPreset("Dubai, UAE", "AE", 25.2048, 55.2708, "Asia/Dubai"),
        CityPreset("Sydney, Australia", "AU", -33.8688, 151.2093, "Australia/Sydney"),
        CityPreset("Stockholm, Sweden", "SE", 59.3293, 18.0686, "Europe/Stockholm"),
        CityPreset("San Francisco, USA", "US", 37.7749, -122.4194, "America/Los_Angeles")
    )

    val COMMON_TIMEZONES: List<String> = listOf(
        "Asia/Riyadh",
        "Asia/Karachi",
        "Asia/Dubai",
        "Asia/Kolkata",
        "Asia/Kuala_Lumpur",
        "Asia/Jakarta",
        "Africa/Cairo",
        "Europe/London",
        "Europe/Istanbul",
        "Europe/Paris",
        "Europe/Berlin",
        "Europe/Stockholm",
        "America/New_York",
        "America/Chicago",
        "America/Denver",
        "America/Los_Angeles",
        "America/Toronto",
        "Australia/Sydney"
    )

    fun defaultsForCountry(countryCode: String?): RegionCalcDefaults {
        return when (countryCode?.uppercase()) {
            "PK", "IN", "BD", "AF" -> RegionCalcDefaults(CalcMethod.KARACHI, AsrSchool.HANAFI)
            "SA", "YE", "OM", "QA", "BH" -> RegionCalcDefaults(CalcMethod.UMM_AL_QURA, AsrSchool.SHAFI)
            "EG", "SD", "LY" -> RegionCalcDefaults(CalcMethod.EGYPTIAN, AsrSchool.SHAFI)
            "US", "CA" -> RegionCalcDefaults(CalcMethod.ISNA, AsrSchool.SHAFI)
            "TR", "UZ", "KZ" -> RegionCalcDefaults(CalcMethod.MWL, AsrSchool.HANAFI)
            else -> RegionCalcDefaults(CalcMethod.MWL, AsrSchool.SHAFI)
        }
    }

    fun defaultHighLatitudeRule(latitude: Double): HighLatRule =
        if (abs(latitude) >= 48.0) {
            HighLatRule.SEVENTH_OF_THE_NIGHT
        } else {
            HighLatRule.MIDDLE_OF_THE_NIGHT
        }
}
