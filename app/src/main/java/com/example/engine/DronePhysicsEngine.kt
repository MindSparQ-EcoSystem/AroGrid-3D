package com.example.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Kotlin 6-DoF Drone Kinematics, Mode 2 Input Mixer, Aerodynamic Drag/Wind Model,
 * Pure-Pursuit Waypoint Autopilot, Geofence Enforcer, and RTH Safety Controller.
 */
class DronePhysicsEngine {

    private var activeMissionWaypoints: List<WaypointDraft> = emptyList()
    private var rthClimbingPhase: Boolean = false
    private var usedAutoMissionInSession: Boolean = false
    private var usedManualInSession: Boolean = false

    fun loadMissionWaypoints(waypoints: List<WaypointDraft>) {
        activeMissionWaypoints = waypoints
    }

    fun startTakeoff(current: DroneTelemetry): DroneTelemetry {
        if (current.batteryPercent <= 5f) return current
        usedAutoMissionInSession = false
        usedManualInSession = false
        return current.copy(
            flightState = FlightState.TAKING_OFF,
            lowBatteryRthTriggered = false,
            flightDurationSeconds = if (!current.flightState.isAirborne) 0f else current.flightDurationSeconds,
            sessionMaxAltitudeMeters = if (!current.flightState.isAirborne) 0f else current.sessionMaxAltitudeMeters,
            sessionMaxSpeedMs = if (!current.flightState.isAirborne) 0f else current.sessionMaxSpeedMs,
            sessionDistanceFlownMeters = if (!current.flightState.isAirborne) 0.0 else current.sessionDistanceFlownMeters
        )
    }

    fun startLanding(current: DroneTelemetry): DroneTelemetry {
        if (!current.flightState.isAirborne && current.flightState != FlightState.ARMED) return current
        return current.copy(
            flightState = FlightState.LANDING,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f
        )
    }

    fun startRth(current: DroneTelemetry, settings: FlightSettings, dueToLowBattery: Boolean = false): DroneTelemetry {
        if (!current.flightState.isAirborne) return current
        val distHome = GeodeticMath.distanceMeters(
            current.latitude, current.longitude,
            current.homeLatitude, current.homeLongitude
        )
        rthClimbingPhase = distHome > 8.0 && current.altitudeMeters < settings.rthAltitudeMeters - 1.5f
        return current.copy(
            flightState = FlightState.RTH,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f,
            lowBatteryRthTriggered = current.lowBatteryRthTriggered || dueToLowBattery
        )
    }

    fun startMission(current: DroneTelemetry, waypoints: List<WaypointDraft>): DroneTelemetry {
        if (waypoints.isEmpty() || current.batteryPercent <= 12f) return current
        activeMissionWaypoints = waypoints
        usedAutoMissionInSession = true
        val startState = if (!current.flightState.isAirborne) {
            current.copy(
                flightDurationSeconds = 0f,
                sessionMaxAltitudeMeters = 0f,
                sessionMaxSpeedMs = 0f,
                sessionDistanceFlownMeters = 0.0
            )
        } else {
            current
        }
        return startState.copy(
            flightState = FlightState.AUTO_MISSION,
            activeWaypointIndex = 0,
            activeWaypointHoverRemaining = 0f,
            lowBatteryRthTriggered = false
        )
    }

    fun emergencyStop(current: DroneTelemetry): DroneTelemetry {
        return current.copy(
            flightState = FlightState.DISARMED,
            altitudeMeters = 0f,
            velocityNorth = 0f,
            velocityEast = 0f,
            velocityUp = 0f,
            groundSpeedMs = 0f,
            pitchDeg = 0f,
            rollDeg = 0f,
            rotorRpmFactor = 0f,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f
        )
    }

    fun getSessionModeSummary(): String = when {
        usedAutoMissionInSession && usedManualInSession -> "Hybrid (Manual M2 + Auto Mission)"
        usedAutoMissionInSession -> "Auto Waypoint Mission"
        else -> "Manual Mode 2 Flight"
    }

    /**
     * Advances drone 6-DoF state by dtSec (clamped to <= 0.05s for numerical stability).
     * Returns pair of (updatedTelemetry, justLandedForLog).
     */
    fun step(
        current: DroneTelemetry,
        joystick: JoystickInput,
        settings: FlightSettings,
        dtRawSec: Float
    ): Pair<DroneTelemetry, Boolean> {
        val dt = dtRawSec.coerceIn(0.001f, 0.05f)

        // Spin rotors smoothly
        val targetRpm = when (current.flightState) {
            FlightState.DISARMED -> 0f
            FlightState.ARMED -> 0.4f
            FlightState.LANDING -> 0.72f
            else -> 1.0f
        }
        val rpm = lerp(current.rotorRpmFactor, targetRpm, (dt * 6f).coerceAtMost(1f))
        val rotorPhase = ((current.rotorPhaseRad + rpm * 46f * dt) % (2f * PI.toFloat()))

        if (current.flightState == FlightState.DISARMED) {
            return current.copy(
                rotorRpmFactor = rpm,
                rotorPhaseRad = rotorPhase,
                pitchDeg = lerp(current.pitchDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                rollDeg = lerp(current.rollDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                groundSpeedMs = 0f
            ) to false
        }

        // Manual stick override if pilot grabs controls during Auto Mission or RTH
        var state = current
        if (joystick.hasManualDeflection &&
            (state.flightState == FlightState.AUTO_MISSION ||
                state.flightState == FlightState.RTH ||
                state.flightState == FlightState.HOVER)
        ) {
            usedManualInSession = true
            state = state.copy(
                flightState = FlightState.MANUAL,
                activeWaypointIndex = -1,
                activeWaypointHoverRemaining = 0f
            )
        } else if (state.flightState == FlightState.MANUAL && !joystick.hasManualDeflection &&
            state.groundSpeedMs < 0.25f && abs(state.velocityUp) < 0.15f
        ) {
            state = state.copy(flightState = FlightState.HOVER)
        }

        // Low-battery automatic RTH safety trigger
        if (state.flightState.isAirborne &&
            state.flightState != FlightState.RTH &&
            state.flightState != FlightState.LANDING &&
            state.batteryPercent <= 15f &&
            !state.lowBatteryRthTriggered
        ) {
            state = startRth(state, settings, dueToLowBattery = true)
        }

        // Desired world velocities (ENU) + yaw rate depending on flight mode
        var targetVN = 0f
        var targetVE = 0f
        var targetVU = 0f
        var newYaw = state.yawDeg
        var nextFlightState = state.flightState
        var wpIndex = state.activeWaypointIndex
        var wpHoverRem = state.activeWaypointHoverRemaining
        var justLanded = false

        when (state.flightState) {
            FlightState.ARMED -> {
                if (joystick.throttle > 0.2f) {
                    nextFlightState = FlightState.MANUAL
                    usedManualInSession = true
                }
            }

            FlightState.TAKING_OFF -> {
                val takeoffTargetAlt = 15f
                val altErr = takeoffTargetAlt - state.altitudeMeters
                targetVU = (altErr * 1.4f).coerceIn(0.8f, settings.maxVerticalSpeedMs * 0.8f)
                if (altErr <= 0.35f) {
                    nextFlightState = FlightState.HOVER
                    targetVU = 0f
                }
            }

            FlightState.HOVER, FlightState.MANUAL -> {
                // Standard Mode 2 Controls:
                // Left stick X -> Yaw rate, Left stick Y -> Climb/Descend
                // Right stick Y -> Forward/Backward (body X), Right stick X -> Strafe Right/Left (body Y)
                val yawRateDegPerSec = 95f
                newYaw = GeodeticMath.normalizeHeading(state.yawDeg + joystick.yaw * yawRateDegPerSec * dt)

                val headingRad = Math.toRadians(newYaw.toDouble())
                val forwardSpeed = joystick.pitch * settings.maxHorizontalSpeedMs
                val strafeSpeed = joystick.roll * settings.maxHorizontalSpeedMs * 0.85f

                // Body-to-ENU rotation (Heading 0° = North, 90° = East)
                targetVN = (forwardSpeed * cos(headingRad) - strafeSpeed * sin(headingRad)).toFloat()
                targetVE = (forwardSpeed * sin(headingRad) + strafeSpeed * cos(headingRad)).toFloat()
                targetVU = joystick.throttle * settings.maxVerticalSpeedMs

                // Touchdown landing when pilot holds full down throttle near ground
                if (state.altitudeMeters <= 0.3f && joystick.throttle < -0.55f) {
                    nextFlightState = FlightState.DISARMED
                    justLanded = true
                }
            }

            FlightState.AUTO_MISSION -> {
                if (wpIndex !in activeMissionWaypoints.indices) {
                    nextFlightState = when (settings.missionFinishAction) {
                        MissionFinishAction.HOVER -> FlightState.HOVER
                        MissionFinishAction.LAND -> FlightState.LANDING
                        MissionFinishAction.RTH -> {
                            val rth = startRth(state, settings)
                            rth.flightState
                        }
                    }
                    wpIndex = -1
                } else {
                    val wp = activeMissionWaypoints[wpIndex]
                    val (dNorth, dEast) = GeodeticMath.enuDeltaMeters(
                        state.latitude, state.longitude, wp.latitude, wp.longitude
                    )
                    val horizDist = hypot(dNorth, dEast)
                    val altErr = wp.altitudeMeters.coerceIn(5f, settings.maxAltitudeMeters) - state.altitudeMeters

                    // First climb to safe clearance if starting from ground
                    if (state.altitudeMeters < 8f && horizDist > 5.0) {
                        targetVU = settings.maxVerticalSpeedMs * 0.8f
                    } else if (horizDist <= 2.2 && abs(altErr) <= 1.2f) {
                        // Arrived at waypoint: hover for configured hoverSeconds
                        if (wpHoverRem <= 0f && wp.hoverSeconds > 0) {
                            wpHoverRem = wp.hoverSeconds.toFloat()
                        }
                        wpHoverRem -= dt
                        if (wpHoverRem <= 0f) {
                            wpHoverRem = 0f
                            wpIndex += 1
                            if (wpIndex >= activeMissionWaypoints.size) {
                                wpIndex = -1
                                nextFlightState = when (settings.missionFinishAction) {
                                    MissionFinishAction.HOVER -> FlightState.HOVER
                                    MissionFinishAction.LAND -> FlightState.LANDING
                                    MissionFinishAction.RTH -> {
                                        val rth = startRth(state, settings)
                                        rth.flightState
                                    }
                                }
                            }
                        }
                    } else {
                        // Pure Pursuit guidance toward active waypoint
                        val desiredBearing = Math.toDegrees(atan2(dEast, dNorth)).toFloat().let {
                            GeodeticMath.normalizeHeading(it)
                        }
                        val yawDelta = GeodeticMath.shortestAngleDeltaDeg(state.yawDeg, desiredBearing)
                        newYaw = GeodeticMath.normalizeHeading(
                            state.yawDeg + yawDelta.coerceIn(-110f * dt, 110f * dt)
                        )

                        val cruiseSpeed = wp.speedMs.coerceIn(3f, settings.maxHorizontalSpeedMs)
                        // Smooth braking curve within 16m of waypoint
                        val desiredSpeed = min(cruiseSpeed, (horizDist.toFloat() * 0.85f).coerceAtLeast(1.2f))
                        if (horizDist > 0.2) {
                            targetVN = (dNorth / horizDist * desiredSpeed).toFloat()
                            targetVE = (dEast / horizDist * desiredSpeed).toFloat()
                        }
                        targetVU = (altErr * 0.9f).coerceIn(-settings.maxVerticalSpeedMs, settings.maxVerticalSpeedMs)
                    }
                }
            }

            FlightState.RTH -> {
                val (dNorth, dEast) = GeodeticMath.enuDeltaMeters(
                    state.latitude, state.longitude, state.homeLatitude, state.homeLongitude
                )
                val horizDist = hypot(dNorth, dEast)
                val safeAlt = settings.rthAltitudeMeters.coerceIn(15f, settings.maxAltitudeMeters)

                if (rthClimbingPhase) {
                    val altErr = safeAlt - state.altitudeMeters
                    targetVU = (altErr * 1.1f).coerceIn(1.0f, settings.maxVerticalSpeedMs)
                    if (altErr <= 1.0f) {
                        rthClimbingPhase = false
                    }
                } else if (horizDist > 1.8) {
                    val desiredBearing = GeodeticMath.normalizeHeading(Math.toDegrees(atan2(dEast, dNorth)).toFloat())
                    val yawDelta = GeodeticMath.shortestAngleDeltaDeg(state.yawDeg, desiredBearing)
                    newYaw = GeodeticMath.normalizeHeading(
                        state.yawDeg + yawDelta.coerceIn(-110f * dt, 110f * dt)
                    )
                    val speed = min(settings.maxHorizontalSpeedMs * 0.82f, (horizDist.toFloat() * 0.8f).coerceAtLeast(1.2f))
                    targetVN = (dNorth / horizDist * speed).toFloat()
                    targetVE = (dEast / horizDist * speed).toFloat()
                    targetVU = ((safeAlt - state.altitudeMeters) * 0.5f).coerceIn(-2f, 2f)
                } else {
                    nextFlightState = FlightState.LANDING
                }
            }

            FlightState.LANDING -> {
                // Smooth precision descent curve (slows down below 5m AGL)
                val descentSpeed = if (state.altitudeMeters > 5f) -3.2f else -1.35f
                targetVU = descentSpeed
                if (state.altitudeMeters <= 0.15f) {
                    nextFlightState = FlightState.DISARMED
                    justLanded = true
                }
            }

            FlightState.DISARMED -> Unit
        }

        // Apply wind disturbance when airborne (pilot & autopilot counteract it with realistic subtle drift)
        val windRad = Math.toRadians(settings.windDirectionDeg.toDouble())
        val windGustN = if (state.altitudeMeters > 2f) (cos(windRad) * settings.windSpeedMs * 0.14).toFloat() else 0f
        val windGustE = if (state.altitudeMeters > 2f) (sin(windRad) * settings.windSpeedMs * 0.14).toFloat() else 0f

        // Smooth aerodynamic inertia & damping
        val accelResponse = 3.8f
        val verticalResponse = 4.6f
        val newVN = lerp(state.velocityNorth, targetVN + windGustN, (dt * accelResponse).coerceAtMost(1f))
        val newVE = lerp(state.velocityEast, targetVE + windGustE, (dt * accelResponse).coerceAtMost(1f))
        val newVU = lerp(state.velocityUp, targetVU, (dt * verticalResponse).coerceAtMost(1f))

        // Integrate ENU displacement into WGS-84 Lat/Lng
        val stepNorth = (newVN * dt).toDouble()
        val stepEast = (newVE * dt).toDouble()
        var nextPos = GeodeticMath.offsetByEnuMeters(state.latitude, state.longitude, stepNorth, stepEast)
        var newAlt = (state.altitudeMeters + newVU * dt).coerceIn(0f, settings.maxAltitudeMeters)

        // Enforce horizontal Geofence safety boundary
        var distFromHome = GeodeticMath.distanceMeters(
            state.homeLatitude, state.homeLongitude, nextPos.latitude, nextPos.longitude
        )
        var geofenceWarning = false
        if (distFromHome > settings.geofenceRadiusMeters) {
            geofenceWarning = true
            val (homeToDroneN, homeToDroneE) = GeodeticMath.enuDeltaMeters(
                state.homeLatitude, state.homeLongitude, nextPos.latitude, nextPos.longitude
            )
            val scale = settings.geofenceRadiusMeters / distFromHome
            nextPos = GeodeticMath.offsetByEnuMeters(
                state.homeLatitude, state.homeLongitude, homeToDroneN * scale, homeToDroneE * scale
            )
            distFromHome = settings.geofenceRadiusMeters.toDouble()
        }

        if (justLanded) {
            newAlt = 0f
        }

        // Compute realistic 3D body pitch & roll tilt angles from body-frame velocity & acceleration
        val headingRad = Math.toRadians(newYaw.toDouble())
        val bodyForwardVel = (newVN * cos(headingRad) + newVE * sin(headingRad)).toFloat()
        val bodyRightVel = (-newVN * sin(headingRad) + newVE * cos(headingRad)).toFloat()

        val maxTiltDeg = 24f
        val desiredPitchDeg = (-(bodyForwardVel / settings.maxHorizontalSpeedMs.coerceAtLeast(1f)) * maxTiltDeg)
            .coerceIn(-maxTiltDeg, maxTiltDeg)
        val desiredRollDeg = ((bodyRightVel / settings.maxHorizontalSpeedMs.coerceAtLeast(1f)) * maxTiltDeg)
            .coerceIn(-maxTiltDeg, maxTiltDeg)

        val newPitch = if (justLanded) 0f else lerp(state.pitchDeg, desiredPitchDeg, (dt * 7f).coerceAtMost(1f))
        val newRoll = if (justLanded) 0f else lerp(state.rollDeg, desiredRollDeg, (dt * 7f).coerceAtMost(1f))

        val groundSpeed = if (justLanded) 0f else GeodeticMath.horizontalSpeed(newVN, newVE)
        val stepDist = hypot(stepNorth, stepEast)

        // Realistic battery consumption model (hover base + climb & speed power factor)
        val thrustLoad = 1f + (groundSpeed / settings.maxHorizontalSpeedMs) * 0.45f + (newVU.coerceAtLeast(0f) / 6f) * 0.6f
        val drainPerSec = if (nextFlightState.isAirborne) 0.14f * thrustLoad else 0.01f
        val newBattery = (state.batteryPercent - drainPerSec * dt).coerceIn(0f, 100f)

        // Force auto-land if battery hits critical 3%
        if (newBattery <= 3f && nextFlightState.isAirborne) {
            nextFlightState = FlightState.LANDING
        }

        val bearingHome = GeodeticMath.bearingDegrees(
            nextPos.latitude, nextPos.longitude, state.homeLatitude, state.homeLongitude
        )

        val updated = state.copy(
            latitude = nextPos.latitude,
            longitude = nextPos.longitude,
            altitudeMeters = newAlt,
            yawDeg = newYaw,
            pitchDeg = newPitch,
            rollDeg = newRoll,
            rotorPhaseRad = rotorPhase,
            rotorRpmFactor = if (justLanded) 0f else rpm,
            velocityNorth = if (justLanded) 0f else newVN,
            velocityEast = if (justLanded) 0f else newVE,
            velocityUp = if (justLanded) 0f else newVU,
            groundSpeedMs = groundSpeed,
            distanceFromHomeMeters = distFromHome,
            bearingToHomeDeg = bearingHome,
            flightState = nextFlightState,
            batteryPercent = newBattery,
            activeWaypointIndex = if (justLanded) -1 else wpIndex,
            activeWaypointHoverRemaining = if (justLanded) 0f else wpHoverRem,
            geofenceWarning = geofenceWarning,
            flightDurationSeconds = state.flightDurationSeconds + dt,
            sessionMaxAltitudeMeters = maxOf(state.sessionMaxAltitudeMeters, newAlt),
            sessionMaxSpeedMs = maxOf(state.sessionMaxSpeedMs, groundSpeed),
            sessionDistanceFlownMeters = state.sessionDistanceFlownMeters + stepDist
        )

        return updated to (justLanded && updated.flightDurationSeconds > 2f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
