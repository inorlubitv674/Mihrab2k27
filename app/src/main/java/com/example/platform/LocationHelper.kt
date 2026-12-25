package com.example.platform

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.os.Build
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume

data class ResolvedLocation(
    val latitude: Double,
    val longitude: Double,
    val cityLabel: String,
    val countryCode: String,
    val timezoneId: String
)

object LocationHelper {
    /**
     * Fetches the current device location via Play Services FusedLocationProvider
     * (caller must verify ACCESS_COARSE_LOCATION or ACCESS_FINE_LOCATION is granted).
     */
    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(context: Context): Result<ResolvedLocation> = try {
        val appContext = context.applicationContext
        val client = LocationServices.getFusedLocationProviderClient(appContext)
        val cts = CancellationTokenSource()
        val location: Location? = try {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: client.lastLocation.await()

        if (location == null) {
            Result.failure(IllegalStateException("Unable to acquire GPS fix. Try again or select a city manually."))
        } else {
            val geocoded = reverseGeocode(appContext, location.latitude, location.longitude)
            val tzId = TimeZone.getDefault().id
            Result.success(
                ResolvedLocation(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    cityLabel = geocoded.first,
                    countryCode = geocoded.second,
                    timezoneId = tzId
                )
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun reverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val fallbackLabel = String.format(Locale.getDefault(), "%.3f°, %.3f°", latitude, longitude)
        if (!Geocoder.isPresent()) return@withContext fallbackLabel to ""
        val geocoder = Geocoder(context, Locale.getDefault())
        try {
            val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    geocoder.getFromLocation(latitude, longitude, 1) { list ->
                        if (cont.isActive) cont.resume(list.firstOrNull())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
            }
            if (address != null) {
                val city = address.locality ?: address.subAdminArea ?: address.adminArea
                val country = address.countryName
                val label = listOfNotNull(city, country).joinToString(", ").ifBlank { fallbackLabel }
                label to address.countryCode.orEmpty().uppercase()
            } else {
                fallbackLabel to ""
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fallbackLabel to ""
        }
    }
}
