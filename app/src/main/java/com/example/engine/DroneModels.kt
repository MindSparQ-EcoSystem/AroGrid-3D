package com.example.engine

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

enum class FlightSpeedMode(
    val label: String,
    val horizontalSpeedMs: Float,
    val verticalSpeedMs: Float,
    val maxTiltDeg: Float,
    val yawRateDegPerSec: Float,
    val accelGain: Float
) {
    CINE("CINE", 18f, 8f, 18f, 85f, 6.5f),
    SPORT("SPORT", 48f, 18f, 28f, 120f, 9.0f),
    TURBO("TURBO", 110f, 35f, 36f, 145f, 11.0f),
    HYPER("HYPER", 220f, 55f, 42f, 165f, 13.0f)
}

enum class CameraFollowMode(
    val label: String,
    val shortLabel: String,
    val defaultTilt: Float,
    val defaultZoom: Float
) {
    CHASE_3D("Chase 3D", "CHASE", 60f, 16.7f),
    FPV_COCKPIT("FPV Cockpit", "FPV", 60f, 17.3f),
    ORBIT_3D("Orbit 3D", "ORBIT", 54f, 16.4f),
    TOP_DOWN("Top-Down", "TOP", 0f, 16.3f),
    /** Clean online live mode: follows the phone/controller fix with a calm 3D tilt. */
    LIVE_3D("Live 3D", "LIVE", 58f, 17.2f),
    MOBILE_FOLLOW_3D("Mobile Follow 3D", "MOBILE", 60f, 17f),
    MOBILE_TOP_DOWN("Mobile 2D", "M-2D", 0f, 17f),
    FREE_CAM("Free Cam", "FREE", 52f, 16.0f)
}

enum class MapStyleMode(
    val label: String,
    val styleUrl: String?,
    val enableDemHillshade: Boolean
) {
    SATELLITE_HYBRID_3D(
        label = "Satellite 3D",
        styleUrl = "asset://hybrid_satellite_3d.json",
        enableDemHillshade = false
    ),
    MAPLIBRE_LIBERTY(
        label = "OpenFreeMap 3D",
        styleUrl = "https://tiles.openfreemap.org/styles/liberty",
        enableDemHillshade = true
    ),
    MAPLIBRE_TERRAIN_DEM(
        label = "OpenFreeMap Dark 3D",
        styleUrl = "https://tiles.openfreemap.org/styles/dark",
        enableDemHillshade = true
    ),
    MAPLIBRE_BRIGHT(
        label = "OSM Bright",
        styleUrl = "https://tiles.openfreemap.org/styles/bright",
        enableDemHillshade = true
    ),
    OFFLINE_PACKAGE(
        label = "Local Archive",
        styleUrl = null,
        enableDemHillshade = false
    )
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
    val roll: Float = 0f,     // Right Stick X: -1 (left) .. +1 (right)
    val boostActive: Boolean = false
) {
    val hasManualDeflection: Boolean
        get() = kotlin.math.abs(throttle) > 0.05f ||
            kotlin.math.abs(yaw) > 0.05f ||
            kotlin.math.abs(pitch) > 0.05f ||
            kotlin.math.abs(roll) > 0.05f

    companion object {
        fun applyCurve(raw: Float, deadzone: Float = 0.04f, expo: Float = 0.12f): Float {
            val absVal = kotlin.math.abs(raw)
            if (absVal <= deadzone) return 0f
            val norm = ((absVal - deadzone) / (1f - deadzone)).coerceIn(0f, 1f)
            val curved = norm * (1f - expo) + (norm * norm * norm) * expo
            return if (raw >= 0f) curved else -curved
        }
    }
}

data class WaypointDraft(
    val id: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Float = 40f, // Target AGL altitude
    val speedMs: Float = 11f,
    val hoverSeconds: Int = 2
)

/** Guided precision landing target used by the checkpoint house-landing game. */
data class PrecisionLandingTarget(
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Float = 4f,
    val approachAltitudeMeters: Float = 12f
)

data class AerialRingGate(
    val index: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeAgl: Float,
    val headingDeg: Float,
    val passed: Boolean = false
)

/** ------ Checkpoint / House-Landing / Pickup game system (free open source) ------ */

enum class PickupType(val label: String, val points: Int, val color: String) {
    GIFT("गिफ्ट / Gift", 150, "#FFD700"),      // gold
    FRUIT("फलफूल / Fruit", 100, "#2ECC71"),   // emerald
    ITEM("वस्तु / Item", 75, "#3498DB")        // azure
}

data class PickupItem(
    val id: String,
    val type: PickupType = PickupType.GIFT,
    val latitude: Double,
    val longitude: Double,
    val label: String = "",
    val collected: Boolean = false,
    val collectedAtEpochMs: Long = 0L
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
}

enum class CheckpointStatus(val label: String) {
    LOCKED("लक / Locked"),
    ACTIVE("सक्रिय / Active"),
    COMPLETED("पुगेको / Completed")
}

data class CheckpointHouse(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val label: String = "घर / House",
    val hasPickup: Boolean = false,
    val landingBonus: Int = 50
)

data class Checkpoint(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val name: String,
    val radiusMeters: Float = 120f,
    val status: CheckpointStatus = CheckpointStatus.LOCKED,
    val houses: List<CheckpointHouse> = emptyList(),
    val items: List<PickupItem> = emptyList(),
    val enteredAtEpochMs: Long = 0L,
    val completedAtEpochMs: Long = 0L,
    val arrivalBonus: Int = 200,
    /** Set when the drone is being guided down onto a specific house. */
    val landingTargetHouseId: String? = null,
    /** True while autopilot is descending onto the house pad. */
    val precisionLandingActive: Boolean = false
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
    val isActive: Boolean get() = status == CheckpointStatus.ACTIVE
    val isCompleted: Boolean get() = status == CheckpointStatus.COMPLETED
    val pickupCount: Int get() = items.count { it.collected }
    val totalPickups: Int get() = items.size
    val landingTargetHouse: CheckpointHouse?
        get() = houses.firstOrNull { it.id == landingTargetHouseId }
}

/** Current checkpoint-game session state. */
data class CheckpointGameState(
    val isActive: Boolean = false,
    val checkpoints: List<Checkpoint> = emptyList(),
    val activeCheckpointIndex: Int = -1,
    val collectedPickupIds: List<String> = emptyList(),
    val score: Int = 0,
    val landedHouseId: String? = null,        // house the drone is currently landed on
    val landingsCompleted: Int = 0,
    val pickupsCollected: Int = 0,
    val checkpointsCompleted: Int = 0,
    /** True while the guided landing is flying to / descending onto a house. */
    val isPrecisionLanding: Boolean = false,
    /** Stable id of the house being targeted, used for map/UI highlighting. */
    val precisionLandingHouseId: String? = null
) {
    val activeCheckpoint: Checkpoint?
        get() = checkpoints.getOrNull(activeCheckpointIndex)
}

data class FlightSettings(
    val speedMode: FlightSpeedMode = FlightSpeedMode.SPORT,
    val maxAltitudeMeters: Float = 1500f,
    val maxHorizontalSpeedMs: Float = 48f,
    val maxVerticalSpeedMs: Float = 18f,
    val geofenceRadiusMeters: Float = 15000f,
    val rthAltitudeMeters: Float = 65f,
    val windSpeedMs: Float = 0.5f,
    val windDirectionDeg: Float = 245f,
    val terrainFollowingEnabled: Boolean = true,
    val terrainExaggeration: Float = 1.6f,
    val minTerrainClearanceMeters: Float = 15f,
    val missionFinishAction: MissionFinishAction = MissionFinishAction.RTH
)

data class DroneTelemetry(
    val latitude: Double = DEFAULT_HOME_LAT,
    val longitude: Double = DEFAULT_HOME_LNG,
    val altitudeMeters: Float = 0f,          // AGL (Above Ground Level)
    val groundElevationMsl: Float = 152f,    // Copernicus/Local DEM Ground Elevation MSL
    val altitudeMsl: Float = 152f,           // True MSL = groundElevationMsl + altitudeMeters
    val homeLatitude: Double = DEFAULT_HOME_LAT,
    val homeLongitude: Double = DEFAULT_HOME_LNG,
    val homeGroundElevationMsl: Float = 152f,
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val rotorPhaseRad: Float = 0f,
    val rotorRpmFactor: Float = 0f,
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
    val terrainClearanceWarning: Boolean = false,
    val outsideOfflineBoundsWarning: Boolean = false,
    val lowBatteryRthTriggered: Boolean = false,
    val armingProgress: Float = 0f,
    val flightDurationSeconds: Float = 0f,
    val sessionMaxAltitudeMeters: Float = 0f,
    val sessionMaxSpeedMs: Float = 0f,
    val sessionDistanceFlownMeters: Double = 0.0
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
    val homePosition: GeoPoint get() = GeoPoint(homeLatitude, homeLongitude)

    companion object {
        // Default Nepal Sector: Butwal Traffic Chowk / City Core & Chure Foothills
        const val DEFAULT_HOME_LAT = 27.6998
        const val DEFAULT_HOME_LNG = 83.4652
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
