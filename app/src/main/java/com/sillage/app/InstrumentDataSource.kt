package com.sillage.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class InstrumentReading(
    val speedKnots: Double? = null,
    val headingDegrees: Int? = null,
    val headingElapsedRealtimeMillis: Long? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val positionFixElapsedRealtimeMillis: Long? = null,
    val positionFixUnixMillis: Long? = null,
    val positionAccuracyMeters: Float? = null,
    val runMetrics: RunMetrics = RunMetrics()
)

data class RunMetrics(
    val maximumSpeedKnots: Double? = null,
    val distanceNauticalMiles: Double = 0.0
) {
    fun record(validatedMaximumSpeedKnots: Double?, distanceMeters: Double): RunMetrics = RunMetrics(
        maximumSpeedKnots = when {
            validatedMaximumSpeedKnots == null -> maximumSpeedKnots
            maximumSpeedKnots == null -> validatedMaximumSpeedKnots
            else -> max(maximumSpeedKnots, validatedMaximumSpeedKnots)
        },
        distanceNauticalMiles = distanceNauticalMiles + metersToNauticalMiles(distanceMeters)
    )
}

private const val METERS_PER_NAUTICAL_MILE = 1852.0
private const val MAX_POSITION_ACCURACY_METERS = 25.0
private const val MAX_SPEED_ACCURACY_KNOTS = 1.0
private const val MAX_SPEED_DIFFERENCE_KNOTS = 5.0
private const val HEADING_SAMPLING_PERIOD_MICROS = 200_000

internal data class MaximumSpeedSample(
    val speedKnots: Double?,
    val positionAccuracyMeters: Double?,
    val speedAccuracyKnots: Double?,
    val latitude: Double,
    val longitude: Double,
    val fixElapsedRealtimeMillis: Long
)

internal class MaximumSpeedFilter {
    private var previous: MaximumSpeedSample? = null

    fun reset() {
        previous = null
    }

    fun record(sample: MaximumSpeedSample, nowMillis: Long): Double? {
        val speed = sample.speedKnots
        val positionAccuracy = sample.positionAccuracyMeters
        val speedAccuracy = sample.speedAccuracyKnots
        if (speed == null || !speed.isFinite() || speed < 0.0 ||
            positionAccuracy == null || !positionAccuracy.isFinite() ||
            positionAccuracy !in 0.0..MAX_POSITION_ACCURACY_METERS ||
            speedAccuracy == null || !speedAccuracy.isFinite() ||
            speedAccuracy !in 0.0..MAX_SPEED_ACCURACY_KNOTS ||
            !sample.latitude.isFinite() || sample.latitude !in -90.0..90.0 ||
            !sample.longitude.isFinite() || sample.longitude !in -180.0..180.0 ||
            gpsFixRemainingMillis(sample.fixElapsedRealtimeMillis, nowMillis) == 0L
        ) {
            reset()
            return null
        }

        val earlier = previous
        if (earlier != null && sample.fixElapsedRealtimeMillis <= earlier.fixElapsedRealtimeMillis) {
            reset()
            return null
        }
        previous = sample
        if (earlier == null ||
            gpsFixRemainingMillis(earlier.fixElapsedRealtimeMillis, nowMillis) == 0L
        ) return null

        val earlierSpeed = checkNotNull(earlier.speedKnots)
        return if (abs(speed - earlierSpeed) <= MAX_SPEED_DIFFERENCE_KNOTS) {
            min(speed, earlierSpeed)
        } else {
            null
        }
    }
}

internal fun metersToNauticalMiles(distanceMeters: Double): Double =
    distanceMeters / METERS_PER_NAUTICAL_MILE

internal fun headingSampleIsDue(previousNanos: Long?, timestampNanos: Long): Boolean =
    previousNanos == null || (timestampNanos >= previousNanos &&
        timestampNanos - previousNanos >= HEADING_SAMPLING_PERIOD_MICROS * 1_000L)

class InstrumentDataSource(context: Context) : SensorEventListener, LocationListener {
    private val appContext = context.applicationContext
    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val locationManager =
        appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val windowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var onReadingChanged: (InstrumentReading) -> Unit = {}
    private var reading = InstrumentReading()
    private var lastLocation: Location? = null
    private var lastHeadingSampleNanos: Long? = null
    private val maximumSpeedFilter = MaximumSpeedFilter()

    fun start(locationIntervalMillis: Long, onReadingChanged: (InstrumentReading) -> Unit) {
        this.onReadingChanged = onReadingChanged
        lastHeadingSampleNanos = null
        maximumSpeedFilter.reset()
        publish(
            reading.copy(
                speedKnots = null,
                headingDegrees = null,
                headingElapsedRealtimeMillis = null,
                positionFixElapsedRealtimeMillis = null
            )
        )
        rotationSensor?.let {
            sensorManager.registerListener(this, it, HEADING_SAMPLING_PERIOD_MICROS)
        }

        val hasLocationPermission =
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    appContext,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

        if (hasLocationPermission) {
            try {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    locationIntervalMillis,
                    0f,
                    this,
                    Looper.getMainLooper()
                )
            } catch (_: SecurityException) {
                publish(reading.copy(speedKnots = null))
            }
        } else {
            publish(reading.copy(speedKnots = null))
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        locationManager.removeUpdates(this)
        onReadingChanged = {}
        lastLocation = null
        lastHeadingSampleNanos = null
        maximumSpeedFilter.reset()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        if (event.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE) {
            lastHeadingSampleNanos = null
            publish(reading.copy(headingDegrees = null, headingElapsedRealtimeMillis = null))
            return
        }
        if (!headingSampleIsDue(lastHeadingSampleNanos, event.timestamp)) return

        val rotationMatrix = FloatArray(9)
        val screenRotationMatrix = FloatArray(9)
        val orientation = FloatArray(3)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        @Suppress("DEPRECATION")
        val rotation = windowManager.defaultDisplay.rotation
        val (axisX, axisY) = when (rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        if (!SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, screenRotationMatrix)) {
            lastHeadingSampleNanos = null
            publish(reading.copy(headingDegrees = null, headingElapsedRealtimeMillis = null))
            return
        }
        SensorManager.getOrientation(screenRotationMatrix, orientation)
        lastHeadingSampleNanos = event.timestamp

        publish(
            reading.copy(
                headingDegrees = normalizeHeading(orientation[0].toDouble()),
                headingElapsedRealtimeMillis = event.timestamp / 1_000_000L
            )
        )
    }

    override fun onLocationChanged(location: Location) {
        val speedKnots = if (location.hasSpeed()) metersPerSecondToKnots(location.speed) else null
        val distanceMeters = lastLocation?.distanceTo(location)?.toDouble() ?: 0.0
        val validatedMaximumSpeed = maximumSpeedFilter.record(
            MaximumSpeedSample(
                speedKnots = speedKnots,
                positionAccuracyMeters = if (location.hasAccuracy()) location.accuracy.toDouble() else null,
                speedAccuracyKnots = if (location.hasSpeedAccuracy()) {
                    metersPerSecondToKnots(location.speedAccuracyMetersPerSecond)
                } else {
                    null
                },
                latitude = location.latitude,
                longitude = location.longitude,
                fixElapsedRealtimeMillis = location.elapsedRealtimeNanos / 1_000_000L
            ),
            SystemClock.elapsedRealtime()
        )
        lastLocation = Location(location)
        publish(
            reading.copy(
                speedKnots = speedKnots,
                latitude = location.latitude,
                longitude = location.longitude,
                positionFixElapsedRealtimeMillis = location.elapsedRealtimeNanos / 1_000_000L,
                positionFixUnixMillis = location.time,
                positionAccuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                runMetrics = reading.runMetrics.record(validatedMaximumSpeed, distanceMeters)
            )
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_ROTATION_VECTOR &&
            accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
        ) {
            lastHeadingSampleNanos = null
            publish(reading.copy(headingDegrees = null, headingElapsedRealtimeMillis = null))
        }
    }
    @Deprecated("Deprecated in Android")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            maximumSpeedFilter.reset()
            publish(reading.copy(speedKnots = null, positionFixElapsedRealtimeMillis = null))
        }
    }

    private fun publish(updatedReading: InstrumentReading) {
        reading = updatedReading
        onReadingChanged(updatedReading)
    }
}

internal fun metersPerSecondToKnots(speed: Float): Double = speed * 1.943844

internal fun normalizeHeading(azimuthRadians: Double): Int {
    val degrees = Math.toDegrees(azimuthRadians).roundToInt()
    return ((degrees % 360) + 360) % 360
}
