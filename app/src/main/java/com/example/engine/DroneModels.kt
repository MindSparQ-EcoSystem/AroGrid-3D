package com.example.engine

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

enum class FlightState(val label: String, val isAirborne: Boolean) {
    DISARMED("DISARMED", false),
    ARMED("ARMED", false),
    TAKING_OFF("TAKING OFF", true),
    HOVER("HOVER HOLD", true),
    MANUAL("MANUAL M2", true),
    AUTO_MISSION("AUTO MISSION", true),
    RTH("RETURN HOME", true),
    LANDING("LANDING", true)
}

enum class CameraFollowMode(val label: String, val defaultTilt: Float) {
    CHASE_3D("Chase 3D", 58f),
    ORBIT_3D("Orbit 3D", 52f),
    TOP_DOWN("Top-Down", 0f)
}

enum class MapLayerMode(val label: String) {
    HYBRID("Hybrid 3D"),
    SATELLITE("Satellite"),
    TERRAIN("Terrain"),
    TACTICAL_DARK("Tactical Dark"),
    OFFLINE_CACHE("Offline Tiles")
}

enum class MissionFinishAction(val id: String, val label: String) {
    HOVER("HOVER", "Hover at Final WP"),
    RTH("RTH", "Return to Home"),
    LAND("LAND", "Auto-Land");

    companion object {
        fun fromId(id: String): MissionFinishAction =
            entries.firstOrNull { it.id == id } ?: RTH
    }
}

data class GeoPoint(
    val latitude: Double,
    val longitude: Double
)

data class JoystickInput(
    val throttle: Float = 0f, // Left Stick Y: -1 (descend) .. +1 (climb)
    val yaw: Float = 0f,      // Left Stick X: -1 (CCW) .. +1 (CW)
    val pitch: Float = 0f,    // Right Stick Y: -1 (backward) .. +1 (forward)
    val roll: Float = 0f      // Right Stick X: -1 (left) .. +1 (right)
) {
    val hasManualDeflection: Boolean
        get() = kotlin.math.abs(throttle) > 0.08f ||
            kotlin.math.abs(yaw) > 0.08f ||
            kotlin.math.abs(pitch) > 0.08f ||
            kotlin.math.abs(roll) > 0.08f
}

data class WaypointDraft(
    val id: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Float = 38f,
    val speedMs: Float = 11f,
    val hoverSeconds: Int = 2
)

data class FlightSettings(
    val maxAltitudeMeters: Float = 120f,
    val maxHorizontalSpeedMs: Float = 15f,
    val maxVerticalSpeedMs: Float = 5.5f,
    val geofenceRadiusMeters: Float = 800f,
    val rthAltitudeMeters: Float = 42f,
    val windSpeedMs: Float = 1.8f,
    val windDirectionDeg: Float = 245f,
    val missionFinishAction: MissionFinishAction = MissionFinishAction.RTH
)

data class DroneTelemetry(
    val latitude: Double = DEFAULT_HOME_LAT,
    val longitude: Double = DEFAULT_HOME_LNG,
    val altitudeMeters: Float = 0f,
    val homeLatitude: Double = DEFAULT_HOME_LAT,
    val homeLongitude: Double = DEFAULT_HOME_LNG,
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val rotorPhaseRad: Float = 0f,
    val rotorRpmFactor: Float = 0f, // 0 = stopped, 0.35 = idle armed, 1.0 = full flight
    val velocityNorth: Float = 0f,
    val velocityEast: Float = 0f,
    val velocityUp: Float = 0f,
    val groundSpeedMs: Float = 0f,
    val distanceFromHomeMeters: Double = 0.0,
    val bearingToHomeDeg: Float = 0f,
    val flightState: FlightState = FlightState.DISARMED,
    val batteryPercent: Float = 100f,
    val gpsSatellites: Int = 18,
    val activeWaypointIndex: Int = -1,
    val activeWaypointHoverRemaining: Float = 0f,
    val geofenceWarning: Boolean = false,
    val lowBatteryRthTriggered: Boolean = false,
    val flightDurationSeconds: Float = 0f,
    val sessionMaxAltitudeMeters: Float = 0f,
    val sessionMaxSpeedMs: Float = 0f,
    val sessionDistanceFlownMeters: Double = 0.0
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
    val homePosition: GeoPoint get() = GeoPoint(homeLatitude, homeLongitude)

    companion object {
        // Default Home: Kathmandu Valley (Durbar Marg / Ratna Park aerial zone)
        const val DEFAULT_HOME_LAT = 27.7172
        const val DEFAULT_HOME_LNG = 85.3240
    }
}

object GeodeticMath {
    private const val EARTH_RADIUS_M = 6378137.0

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2.0) * sin(dLng / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_M * c
    }

    fun bearingDegrees(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Float {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lng2 - lng1)
        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        return (((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0)).toFloat()
    }

    fun offsetByEnuMeters(lat: Double, lng: Double, northMeters: Double, eastMeters: Double): GeoPoint {
        val dLat = northMeters / EARTH_RADIUS_M
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val dLng = eastMeters / (EARTH_RADIUS_M * cosLat)
        return GeoPoint(
            latitude = (lat + Math.toDegrees(dLat)).coerceIn(-85.0, 85.0),
            longitude = ((lng + Math.toDegrees(dLng) + 540.0) % 360.0) - 180.0
        )
    }

    fun enuDeltaMeters(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Pair<Double, Double> {
        val dNorth = Math.toRadians(toLat - fromLat) * EARTH_RADIUS_M
        val cosLat = cos(Math.toRadians(fromLat)).coerceAtLeast(0.01)
        val dEast = Math.toRadians(toLng - fromLng) * EARTH_RADIUS_M * cosLat
        return dNorth to dEast
    }

    fun shortestAngleDeltaDeg(fromDeg: Float, toDeg: Float): Float {
        var diff = (toDeg - fromDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return diff
    }

    fun normalizeHeading(deg: Float): Float {
        val mod = deg % 360f
        return if (mod < 0f) mod + 360f else mod
    }

    fun totalPathDistanceMeters(start: GeoPoint, waypoints: List<WaypointDraft>): Double {
        if (waypoints.isEmpty()) return 0.0
        var total = distanceMeters(start.latitude, start.longitude, waypoints.first().latitude, waypoints.first().longitude)
        for (i in 0 until waypoints.lastIndex) {
            total += distanceMeters(
                waypoints[i].latitude, waypoints[i].longitude,
                waypoints[i + 1].latitude, waypoints[i + 1].longitude
            )
        }
        return total
    }

    fun horizontalSpeed(vNorth: Float, vEast: Float): Float = hypot(vNorth, vEast)
}
