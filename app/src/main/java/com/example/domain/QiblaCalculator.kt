package com.example.domain

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object QiblaCalculator {
    const val KAABA_LATITUDE = 21.4225
    const val KAABA_LONGITUDE = 39.8262
    const val ALIGNMENT_THRESHOLD_DEGREES = 5.0
    private const val EARTH_RADIUS_KM = 6371.0

    /**
     * Returns the initial true-north great-circle bearing (0..360°) from the given
     * coordinates toward the Kaaba in Makkah.
     */
    fun calculateBearing(latitude: Double, longitude: Double): Double {
        val phi1 = Math.toRadians(latitude)
        val phi2 = Math.toRadians(KAABA_LATITUDE)
        val deltaLambda = Math.toRadians(KAABA_LONGITUDE - longitude)

        val y = sin(deltaLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(deltaLambda)
        val rawDeg = Math.toDegrees(atan2(y, x))
        return normalizeDegrees(rawDeg)
    }

    /**
     * Great-circle distance in kilometers from the given coordinates to the Kaaba.
     */
    fun calculateDistanceKm(latitude: Double, longitude: Double): Double {
        val phi1 = Math.toRadians(latitude)
        val phi2 = Math.toRadians(KAABA_LATITUDE)
        val deltaPhi = Math.toRadians(KAABA_LATITUDE - latitude)
        val deltaLambda = Math.toRadians(KAABA_LONGITUDE - longitude)

        val a = sin(deltaPhi / 2) * sin(deltaPhi / 2) +
            cos(phi1) * cos(phi2) * sin(deltaLambda / 2) * sin(deltaLambda / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Applies geomagnetic declination offset to convert magnetic azimuth to true-north heading.
     */
    fun applyDeclination(magneticHeadingDeg: Double, declinationDeg: Float): Double =
        normalizeDegrees(magneticHeadingDeg + declinationDeg.toDouble())

    /**
     * Signed shortest angular difference (target - current) normalized to [-180, +180].
     */
    fun shortestAngleDiff(currentHeadingDeg: Double, targetBearingDeg: Double): Double {
        var diff = (targetBearingDeg - currentHeadingDeg + 540.0) % 360.0 - 180.0
        if (diff == -180.0 && targetBearingDeg > currentHeadingDeg) {
            diff = 180.0
        }
        return diff
    }

    fun isAligned(trueHeadingDeg: Double, qiblaBearingDeg: Double): Boolean =
        kotlin.math.abs(shortestAngleDiff(trueHeadingDeg, qiblaBearingDeg)) <= ALIGNMENT_THRESHOLD_DEGREES

    fun normalizeDegrees(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }
}
