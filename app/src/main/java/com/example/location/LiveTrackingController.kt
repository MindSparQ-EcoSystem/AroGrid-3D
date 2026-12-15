package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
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
import androidx.core.content.ContextCompat
import com.example.engine.GeoPoint
import com.example.engine.GeodeticMath
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A filtered, timestamped fix from the *phone/controller* — never from the drone. */
data class MobileGpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMsl: Float? = null,
    val speedMs: Float? = null,
    val bearingDeg: Float? = null,
    val timestampEpochMs: Long,
    val provider: String,
    val satelliteCount: Int? = null
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
}

/** Public state consumed by the cockpit HUD and the MapLibre mobile-GPS layers. */
data class MobileGpsState(
    val isTracking: Boolean = false,
    val hasFix: Boolean = false,
    val fix: MobileGpsFix? = null,
    val headingDeg: Float = 0f,
    val headingSource: String = "COMPASS",
    val distanceMeters: Double = 0.0,
    val trail: List<GeoPoint> = emptyList(),
    val lastUpdateEpochMs: Long = 0L,
    val lowAccuracy: Boolean = false,
    val statusMessage: String? = null,
    val permissionRequired: Boolean = false
) {
    val isStale: Boolean
        get() = hasFix && lastUpdateEpochMs > 0L &&
            System.currentTimeMillis() - lastUpdateEpochMs > 15_000L

    val accuracyLabel: String
        get() = fix?.let { "±${it.accuracyMeters.toInt()} m" } ?: "—"
}

/**
 * Continuous Android GNSS/network tracking using only platform APIs.
 * No Google Play Services Location dependency, no billing, works offline.
 *
 * The phone fix is intentionally kept separate from DroneTelemetry — a ground
 * station location must never be presented as the aircraft's position.
 */
class LiveTrackingController private constructor(private val app: Application) {

    private val locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager?

    private val _state = MutableStateFlow(MobileGpsState())
    val state: StateFlow<MobileGpsState> = _state.asStateFlow()

    private val _fixes = MutableSharedFlow<MobileGpsFix>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    /** Raw accepted device fixes for local Room track persistence. */
    val fixes: SharedFlow<MobileGpsFix> = _fixes.asSharedFlow()

    private var smoothedPosition: GeoPoint? = null
    private var lastAcceptedFix: MobileGpsFix? = null
    private var lastTrailPoint: GeoPoint? = null
    private var trailBuffer = mutableListOf<GeoPoint>()
    private var accumulatedDistance = 0.0
    private var compassHeading = 0f

    private val accelerometer = FloatArray(3)
    private val magnetometer = FloatArray(3)
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var hasAccelerometer = false
    private var hasMagnetometer = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            acceptLocation(location)
        }

        @Suppress("DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        @Suppress("DEPRECATION")
        override fun onProviderEnabled(provider: String) {
            _state.update { it.copy(statusMessage = "$provider enabled") }
        }

        @Suppress("DEPRECATION")
        override fun onProviderDisabled(provider: String) {
            _state.update { it.copy(statusMessage = "$provider disabled — GPS accuracy may drop") }
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, accelerometer, 0, 3)
                    hasAccelerometer = true
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, magnetometer, 0, 3)
                    hasMagnetometer = true
                }
            }
            if (hasAccelerometer && hasMagnetometer &&
                SensorManager.getRotationMatrix(rotationMatrix, null, accelerometer, magnetometer)
            ) {
                SensorManager.getOrientation(rotationMatrix, orientation)
                compassHeading = GeodeticMath.normalizeHeading(Math.toDegrees(orientation[0].toDouble()).toFloat())
                val current = _state.value
                val speed = current.fix?.speedMs ?: 0f
                if (!current.isTracking || speed <= 1f || current.fix?.bearingDeg == null) {
                    _state.update { it.copy(headingDeg = compassHeading, headingSource = "COMPASS") }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        if (!hasLocationPermission()) {
            _state.update { it.copy(permissionRequired = true, statusMessage = "Location permission required") }
            return
        }
        if (_state.value.isTracking) return

        requestProvider(LocationManager.GPS_PROVIDER, 1_000L, 2f)
        requestProvider(LocationManager.NETWORK_PROVIDER, 2_000L, 5f)
        requestProvider(LocationManager.PASSIVE_PROVIDER, 2_000L, 5f)

        sensorManager?.let { sm ->
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
            }
            sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let {
                sm.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI)
            }
        }

        _state.update {
            it.copy(
                isTracking = true,
                permissionRequired = false,
                statusMessage = "Live GPS tracking started (device location only)"
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestProvider(provider: String, minTimeMs: Long, minDistanceM: Float) {
        try {
            if (locationManager.isProviderEnabled(provider)) {
                locationManager.requestLocationUpdates(provider, minTimeMs, minDistanceM, locationListener, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            _state.update { it.copy(permissionRequired = true) }
        } catch (_: Exception) {
            // Provider may be unavailable on this device — other providers continue.
        }
    }

    fun stop() {
        try {
            locationManager.removeUpdates(locationListener)
        } catch (_: Exception) {
            // Safe guard.
        }
        try {
            sensorManager?.unregisterListener(sensorListener)
        } catch (_: Exception) {
            // Safe guard.
        }
        _state.update {
            it.copy(
                isTracking = false,
                statusMessage = if (it.hasFix) "Live GPS stopped — last device fix retained" else null
            )
        }
    }

    fun resetTrack() {
        trailBuffer = mutableListOf()
        accumulatedDistance = 0.0
        lastTrailPoint = null
        _state.update { it.copy(trail = emptyList(), distanceMeters = 0.0, statusMessage = "Device track reset") }
    }

    private fun acceptLocation(location: Location) {
        if (!_state.value.isTracking) return

        val now = System.currentTimeMillis()
        val accuracy = if (location.hasAccuracy() && location.accuracy >= 0f) location.accuracy else 50f
        val raw = GeoPoint(location.latitude, location.longitude)

        // Reject implausible jumps (mock locations / provider glitches). Never invent precision.
        val previous = lastAcceptedFix
        if (previous != null &&
            !LocationProcessor.isPlausibleJump(previous.position, raw, accuracy, now - previous.timestampEpochMs)
        ) {
            return
        }

        // Light exponential smoothing; the displayed accuracy remains the real provider accuracy.
        val smoothed = LocationProcessor.smooth(smoothedPosition, raw, accuracy)
        smoothedPosition = smoothed

        val speed = if (location.hasSpeed() && location.speed >= 0f) location.speed else null
        val bearing = if (location.hasBearing()) location.bearing else null
        val courseBearing = bearing?.takeIf { speed != null && speed > 1f }
        val useCourse = courseBearing != null
        val heading = courseBearing ?: compassHeading
        val satelliteCount = runCatching { location.extras?.getInt("satellites", -1) }.getOrNull()?.takeIf { it >= 0 }

        val fix = MobileGpsFix(
            latitude = smoothed.latitude,
            longitude = smoothed.longitude,
            accuracyMeters = accuracy,
            altitudeMsl = if (location.hasAltitude()) location.altitude.toFloat() else null,
            speedMs = speed,
            bearingDeg = bearing,
            timestampEpochMs = if (location.time > 0L) location.time else now,
            provider = location.provider ?: "unknown",
            satelliteCount = satelliteCount
        )
        lastAcceptedFix = fix
        _fixes.tryEmit(fix)

        // Very weak fixes are shown with their real accuracy but not baked into the trail.
        if (LocationProcessor.shouldAppendTrailPoint(lastTrailPoint, smoothed, accuracy)) {
            val step = lastTrailPoint?.let {
                GeodeticMath.distanceMeters(it.latitude, it.longitude, smoothed.latitude, smoothed.longitude)
            } ?: 0.0
            trailBuffer.add(smoothed)
            lastTrailPoint = smoothed
            accumulatedDistance += step
            if (trailBuffer.size > 2_000) trailBuffer.removeAt(0)
        }

        _state.update { current ->
            current.copy(
                hasFix = true,
                fix = fix,
                headingDeg = GeodeticMath.normalizeHeading(heading),
                headingSource = if (useCourse) "GPS COURSE" else "COMPASS",
                distanceMeters = accumulatedDistance,
                trail = trailBuffer.toList(),
                lastUpdateEpochMs = now,
                lowAccuracy = accuracy > 30f,
                statusMessage = if (accuracy > 30f) "Weak GPS fix ±${accuracy.toInt()} m — track recorded with caution" else null
            )
        }
    }

    companion object {
        @Volatile
        private var instance: LiveTrackingController? = null

        fun get(application: Application): LiveTrackingController =
            instance ?: synchronized(this) {
                instance ?: LiveTrackingController(application).also { instance = it }
            }
    }
}
