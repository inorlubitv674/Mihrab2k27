package com.example.platform

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.example.domain.QiblaCalculator

data class CompassReading(
    val trueHeadingDeg: Double = 0.0,
    val declinationDeg: Float = 0f,
    val accuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM,
    val sensorsAvailable: Boolean = true
) {
    val needsCalibration: Boolean
        get() = sensorsAvailable && (
            accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW
            )
}

/**
 * Observes accelerometer + magnetometer only while composed, remaps axes using
 * DisplayManager rotation (API 24-37 safe), smooths azimuth, and applies
 * GeomagneticField declination to return true-north heading.
 */
@Composable
fun rememberCompassReading(
    latitude: Double,
    longitude: Double
): State<CompassReading> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(CompassReading()) }

    DisposableEffect(context, latitude, longitude) {
        val sensorManager = context.getSystemService(SensorManager::class.java)
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnet = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        if (sensorManager == null || accel == null || magnet == null) {
            state.value = CompassReading(sensorsAvailable = false)
            return@DisposableEffect onDispose {}
        }

        // Sensor math runs on a dedicated background thread. Without a handler,
        // SensorManager delivers ~60 events/s on the MAIN looper, competing with taps.
        val sensorThread = HandlerThread("compass-sensor").apply { start() }
        val sensorHandler = Handler(sensorThread.looper)
        val mainHandler = Handler(Looper.getMainLooper())
        var lastPublishMs = 0L
        var lastPublished: CompassReading? = null

        val declination = try {
            GeomagneticField(
                latitude.toFloat(),
                longitude.toFloat(),
                0f,
                System.currentTimeMillis()
            ).declination
        } catch (_: Exception) {
            0f
        }

        val gravity = FloatArray(3)
        val geomagnetic = FloatArray(3)
        val rotationMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        var hasGravity = false
        var hasMagnet = false
        var currentAccuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        var smoothedHeading: Double? = null

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val alpha = 0.22f
                when (event.sensor.type) {
                    Sensor.TYPE_ACCELEROMETER -> {
                        for (i in 0..2) {
                            gravity[i] = if (hasGravity) {
                                gravity[i] + alpha * (event.values[i] - gravity[i])
                            } else {
                                event.values[i]
                            }
                        }
                        hasGravity = true
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        for (i in 0..2) {
                            geomagnetic[i] = if (hasMagnet) {
                                geomagnetic[i] + alpha * (event.values[i] - geomagnetic[i])
                            } else {
                                event.values[i]
                            }
                        }
                        hasMagnet = true
                    }
                }

                if (hasGravity && hasMagnet &&
                    SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)
                ) {
                    val rotation = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
                        ?: Surface.ROTATION_0
                    val (axisX, axisY) = when (rotation) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
                    SensorManager.getOrientation(remappedMatrix, orientation)

                    val magneticDeg = QiblaCalculator.normalizeDegrees(Math.toDegrees(orientation[0].toDouble()))
                    val trueDeg = QiblaCalculator.applyDeclination(magneticDeg, declination)
                    val prev = smoothedHeading
                    val next = if (prev == null) {
                        trueDeg
                    } else {
                        val delta = QiblaCalculator.shortestAngleDiff(prev, trueDeg)
                        QiblaCalculator.normalizeDegrees(prev + delta * 0.18)
                    }
                    smoothedHeading = next

                    // Throttle UI publishes to ~15 Hz and skip sub-half-degree jitter,
                    // so the Qibla panel isn't recomposed for every raw sensor sample.
                    val now = android.os.SystemClock.uptimeMillis()
                    val prevPublished = lastPublished
                    val changedEnough = prevPublished == null ||
                        prevPublished.accuracy != currentAccuracy ||
                        kotlin.math.abs(QiblaCalculator.shortestAngleDiff(prevPublished.trueHeadingDeg, next)) >= 0.5
                    if (changedEnough && now - lastPublishMs >= 66L) {
                        lastPublishMs = now
                        val reading = CompassReading(
                            trueHeadingDeg = next,
                            declinationDeg = declination,
                            accuracy = currentAccuracy,
                            sensorsAvailable = true
                        )
                        lastPublished = reading
                        mainHandler.post { state.value = reading }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    currentAccuracy = accuracy
                    mainHandler.post { state.value = state.value.copy(accuracy = accuracy) }
                }
            }
        }

        sensorManager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI, sensorHandler)
        sensorManager.registerListener(listener, magnet, SensorManager.SENSOR_DELAY_UI, sensorHandler)

        onDispose {
            sensorManager.unregisterListener(listener)
            sensorThread.quitSafely()
        }
    }

    return state
}
