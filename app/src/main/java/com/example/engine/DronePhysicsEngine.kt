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
 * Pure-Pursuit Waypoint Autopilot, Copernicus DEM Terrain-Following Controller,
 * Geofence Enforcer, RTH Safety System, and guided checkpoint house landing.
 */
class DronePhysicsEngine {

    private enum class PrecisionLandingPhase { IDLE, ALIGN, DESCEND }

    private var activeMissionWaypoints: List<WaypointDraft> = emptyList()
    private var rthClimbingPhase: Boolean = false
    private var usedAutoMissionInSession: Boolean = false
    private var usedManualInSession: Boolean = false
    private var armHoldSeconds: Float = 0f
    private var precisionLandingTarget: PrecisionLandingTarget? = null
    private var precisionLandingPhase: PrecisionLandingPhase = PrecisionLandingPhase.IDLE
    private var landingYawHoldDeg: Float = 0f

    fun startTakeoff(current: DroneTelemetry): DroneTelemetry {
        if (current.batteryPercent <= 5f) return current
        clearPrecisionLanding()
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
        clearPrecisionLanding()
        return current.copy(
            flightState = FlightState.LANDING,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f
        )
    }

    fun startRth(current: DroneTelemetry, settings: FlightSettings, dueToLowBattery: Boolean = false): DroneTelemetry {
        if (!current.flightState.isAirborne) return current
        clearPrecisionLanding()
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
        clearPrecisionLanding()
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
        clearPrecisionLanding()
        return current.copy(
            flightState = FlightState.DISARMED,
            altitudeMeters = 0f,
            altitudeMsl = current.groundElevationMsl,
            velocityNorth = 0f,
            velocityEast = 0f,
            velocityUp = 0f,
            groundSpeedMs = 0f,
            pitchDeg = 0f,
            rollDeg = 0f,
            rotorRpmFactor = 0f,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f,
            terrainClearanceWarning = false
        )
    }

    /**
     * Guide the drone horizontally to the house pad, then descend all the way to
     * the ground. Unlike [startLanding] this does not land at the current position.
     */
    fun startPrecisionLanding(
        current: DroneTelemetry,
        target: PrecisionLandingTarget
    ): DroneTelemetry {
        if (!current.flightState.isAirborne) return current
        precisionLandingTarget = target
        precisionLandingPhase = PrecisionLandingPhase.ALIGN
        landingYawHoldDeg = current.yawDeg
        activeMissionWaypoints = emptyList()
        usedAutoMissionInSession = true
        return current.copy(
            flightState = FlightState.LANDING,
            activeWaypointIndex = -1,
            activeWaypointHoverRemaining = 0f
        )
    }

    fun cancelPrecisionLanding() = clearPrecisionLanding()

    private fun clearPrecisionLanding() {
        precisionLandingTarget = null
        precisionLandingPhase = PrecisionLandingPhase.IDLE
    }

    fun getSessionModeSummary(): String = when {
        usedAutoMissionInSession && usedManualInSession -> "Hybrid (Manual M2 + Auto Mission)"
        usedAutoMissionInSession -> "Auto Terrain-Aware Mission"
        else -> "Manual Mode 2 Flight"
    }

    fun step(
        current: DroneTelemetry,
        joystick: JoystickInput,
        settings: FlightSettings,
        dtRawSec: Float,
        sampleGroundElevationMsl: (Double, Double) -> Float
    ): Pair<DroneTelemetry, Boolean> {
        val dt = dtRawSec.coerceIn(0.001f, 0.05f)

        val curvedThrottle = JoystickInput.applyCurve(joystick.throttle)
        val curvedYaw = JoystickInput.applyCurve(joystick.yaw)
        val curvedPitch = JoystickInput.applyCurve(joystick.pitch)
        val curvedRoll = JoystickInput.applyCurve(joystick.roll)

        var state = current
        var justArmedManually = false

        if (state.flightState == FlightState.DISARMED) {
            val gnd = sampleGroundElevationMsl(state.latitude, state.longitude)
            if (state.batteryPercent > 8f && joystick.throttle >= 0.55f) {
                armHoldSeconds += dt
                val progress = (armHoldSeconds / 0.65f).coerceIn(0f, 1f)
                if (armHoldSeconds >= 0.65f) {
                    armHoldSeconds = 0f
                    usedAutoMissionInSession = false
                    usedManualInSession = true
                    justArmedManually = true
                    state = state.copy(
                        flightState = FlightState.MANUAL,
                        altitudeMeters = 0.25f,
                        groundElevationMsl = gnd,
                        altitudeMsl = gnd + 0.25f,
                        rotorRpmFactor = 0.75f,
                        armingProgress = 0f,
                        lowBatteryRthTriggered = false,
                        flightDurationSeconds = 0f,
                        sessionMaxAltitudeMeters = 0.25f,
                        sessionMaxSpeedMs = 0f,
                        sessionDistanceFlownMeters = 0.0
                    )
                } else {
                    val spinRpm = progress * 0.45f
                    val spinPhase = ((state.rotorPhaseRad + spinRpm * 46f * dt) % (2f * PI.toFloat()))
                    return state.copy(
                        groundElevationMsl = gnd,
                        altitudeMsl = gnd,
                        rotorRpmFactor = spinRpm,
                        rotorPhaseRad = spinPhase,
                        armingProgress = progress,
                        pitchDeg = lerp(state.pitchDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                        rollDeg = lerp(state.rollDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                        groundSpeedMs = 0f,
                        terrainClearanceWarning = false
                    ) to false
                }
            } else {
                armHoldSeconds = 0f
                val rpm = lerp(state.rotorRpmFactor, 0f, (dt * 6f).coerceAtMost(1f))
                val rotorPhase = ((state.rotorPhaseRad + rpm * 46f * dt) % (2f * PI.toFloat()))
                return state.copy(
                    groundElevationMsl = gnd,
                    altitudeMsl = gnd,
                    rotorRpmFactor = rpm,
                    rotorPhaseRad = rotorPhase,
                    armingProgress = 0f,
                    pitchDeg = lerp(state.pitchDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                    rollDeg = lerp(state.rollDeg, 0f, (dt * 8f).coerceAtMost(1f)),
                    groundSpeedMs = 0f,
                    terrainClearanceWarning = false
                ) to false
            }
        } else {
            armHoldSeconds = 0f
        }

        val targetRpm = when (state.flightState) {
            FlightState.DISARMED -> 0f
            FlightState.ARMED -> 0.4f
            FlightState.LANDING -> 0.72f
            else -> 1.0f
        }
        val rpm = lerp(state.rotorRpmFactor, targetRpm, (dt * 6f).coerceAtMost(1f))
        val rotorPhase = ((state.rotorPhaseRad + rpm * 46f * dt) % (2f * PI.toFloat()))

        // Manual stick override if pilot grabs controls during Auto Mission or RTH
        if (!justArmedManually && joystick.hasManualDeflection &&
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

        if (state.flightState.isAirborne &&
            state.flightState != FlightState.RTH &&
            state.flightState != FlightState.LANDING &&
            state.batteryPercent <= 15f &&
            !state.lowBatteryRthTriggered
        ) {
            state = startRth(state, settings, dueToLowBattery = true)
        }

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
                val takeoffTargetAlt = 18f
                val altErr = takeoffTargetAlt - state.altitudeMeters
                val boostMultV = if (joystick.boostActive) 1.65f else 1f
                targetVU = (altErr * 1.8f).coerceIn(2.0f, settings.maxVerticalSpeedMs * boostMultV * 0.9f)

                val yawRateDegPerSec = settings.speedMode.yawRateDegPerSec
                newYaw = GeodeticMath.normalizeHeading(state.yawDeg + curvedYaw * yawRateDegPerSec * dt)
                val headingRad = Math.toRadians(newYaw.toDouble())
                val boostMultH = if (joystick.boostActive) 1.85f else 1f
                val forwardSpeed = curvedPitch * settings.maxHorizontalSpeedMs * boostMultH
                val strafeSpeed = curvedRoll * settings.maxHorizontalSpeedMs * boostMultH
                targetVN = (forwardSpeed * cos(headingRad) - strafeSpeed * sin(headingRad)).toFloat()
                targetVE = (forwardSpeed * sin(headingRad) + strafeSpeed * cos(headingRad)).toFloat()

                if (abs(joystick.pitch) > 0.15f || abs(joystick.roll) > 0.15f || abs(joystick.yaw) > 0.15f) {
                    usedManualInSession = true
                }
                if (abs(joystick.throttle) > 0.25f && state.altitudeMeters >= 1.2f) {
                    usedManualInSession = true
                    nextFlightState = FlightState.MANUAL
                    targetVU = curvedThrottle * settings.maxVerticalSpeedMs * boostMultV
                } else if (altErr <= 0.35f) {
                    nextFlightState = FlightState.HOVER
                    targetVU = 0f
                }
            }

            FlightState.HOVER, FlightState.MANUAL -> {
                val yawRateDegPerSec = settings.speedMode.yawRateDegPerSec
                newYaw = GeodeticMath.normalizeHeading(state.yawDeg + curvedYaw * yawRateDegPerSec * dt)

                val headingRad = Math.toRadians(newYaw.toDouble())
                val boostMultH = if (joystick.boostActive) 1.85f else 1f
                val boostMultV = if (joystick.boostActive) 1.65f else 1f
                val forwardSpeed = curvedPitch * settings.maxHorizontalSpeedMs * boostMultH
                val strafeSpeed = curvedRoll * settings.maxHorizontalSpeedMs * boostMultH

                targetVN = (forwardSpeed * cos(headingRad) - strafeSpeed * sin(headingRad)).toFloat()
                targetVE = (forwardSpeed * sin(headingRad) + strafeSpeed * cos(headingRad)).toFloat()
                targetVU = curvedThrottle * settings.maxVerticalSpeedMs * boostMultV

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
                        MissionFinishAction.RTH -> startRth(state, settings).flightState
                    }
                    wpIndex = -1
                } else {
                    val wp = activeMissionWaypoints[wpIndex]
                    val (dNorth, dEast) = GeodeticMath.enuDeltaMeters(
                        state.latitude, state.longitude, wp.latitude, wp.longitude
                    )
                    val horizDist = hypot(dNorth, dEast)

                    // Target altitude: Terrain-Following uses AGL directly; Barometric uses Home MSL + target
                    val desiredAgl = if (settings.terrainFollowingEnabled) {
                        wp.altitudeMeters.coerceIn(settings.minTerrainClearanceMeters, settings.maxAltitudeMeters)
                    } else {
                        val targetMsl = state.homeGroundElevationMsl + wp.altitudeMeters
                        (targetMsl - state.groundElevationMsl).coerceIn(3f, settings.maxAltitudeMeters)
                    }
                    val altErr = desiredAgl - state.altitudeMeters

                    if (state.altitudeMeters < 8f && horizDist > 5.0) {
                        targetVU = settings.maxVerticalSpeedMs * 0.85f
                    } else if (horizDist <= 2.2 && abs(altErr) <= 1.5f) {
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
                                    MissionFinishAction.RTH -> startRth(state, settings).flightState
                                }
                            }
                        }
                    } else {
                        val desiredBearing = GeodeticMath.normalizeHeading(Math.toDegrees(atan2(dEast, dNorth)).toFloat())
                        val yawDelta = GeodeticMath.shortestAngleDeltaDeg(state.yawDeg, desiredBearing)
                        newYaw = GeodeticMath.normalizeHeading(
                            state.yawDeg + yawDelta.coerceIn(-110f * dt, 110f * dt)
                        )
                        val cruiseSpeed = wp.speedMs.coerceIn(3f, settings.maxHorizontalSpeedMs)
                        val desiredSpeed = min(cruiseSpeed, (horizDist.toFloat() * 0.85f).coerceAtLeast(1.2f))
                        if (horizDist > 0.2) {
                            targetVN = (dNorth / horizDist * desiredSpeed).toFloat()
                            targetVE = (dEast / horizDist * desiredSpeed).toFloat()
                        }
                        targetVU = (altErr * 1.1f).coerceIn(-settings.maxVerticalSpeedMs, settings.maxVerticalSpeedMs)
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
                    if (altErr <= 1.0f) rthClimbingPhase = false
                } else if (horizDist > 1.8) {
                    val desiredBearing = GeodeticMath.normalizeHeading(Math.toDegrees(atan2(dEast, dNorth)).toFloat())
                    val yawDelta = GeodeticMath.shortestAngleDeltaDeg(state.yawDeg, desiredBearing)
                    newYaw = GeodeticMath.normalizeHeading(
                        state.yawDeg + yawDelta.coerceIn(-110f * dt, 110f * dt)
                    )
                    val speed = min(settings.maxHorizontalSpeedMs * 0.82f, (horizDist.toFloat() * 0.8f).coerceAtLeast(1.2f))
                    targetVN = (dNorth / horizDist * speed).toFloat()
                    targetVE = (dEast / horizDist * speed).toFloat()
                    targetVU = ((safeAlt - state.altitudeMeters) * 0.7f).coerceIn(-2.5f, 3.5f)
                } else {
                    nextFlightState = FlightState.LANDING
                }
            }

            FlightState.LANDING -> {
                val target = precisionLandingTarget
                if (joystick.hasManualDeflection) {
                    // Pilot input always wins: release the guide and hand control back.
                    clearPrecisionLanding()
                    usedManualInSession = true
                    nextFlightState = FlightState.MANUAL
                } else if (target == null) {
                    val descentSpeed = if (state.altitudeMeters > 5f) -3.2f else -1.35f
                    targetVU = descentSpeed
                } else {
                    val (dNorth, dEast) = GeodeticMath.enuDeltaMeters(
                        state.latitude, state.longitude, target.latitude, target.longitude
                    )
                    val horizDist = hypot(dNorth, dEast)
                    val padRadius = target.radiusMeters.coerceAtLeast(2f)

                    // Turn gently toward the pad while lining up; hold heading on final.
                    if (horizDist > padRadius) {
                        val desiredBearing = GeodeticMath.normalizeHeading(
                            Math.toDegrees(atan2(dEast, dNorth)).toFloat()
                        )
                        val yawDelta = GeodeticMath.shortestAngleDeltaDeg(landingYawHoldDeg, desiredBearing)
                        landingYawHoldDeg = GeodeticMath.normalizeHeading(
                            landingYawHoldDeg + yawDelta.coerceIn(-55f * dt, 55f * dt)
                        )
                        newYaw = landingYawHoldDeg
                        precisionLandingPhase = PrecisionLandingPhase.ALIGN
                    } else {
                        precisionLandingPhase = PrecisionLandingPhase.DESCEND
                    }

                    // Always keep a small horizontal correction so wind cannot drift
                    // the drone off the house pad during the descent.
                    if (horizDist > 0.12) {
                        val correctionSpeed = min(2.4f, (horizDist * 0.55f).toFloat())
                        targetVN = (dNorth / horizDist * correctionSpeed).toFloat()
                        targetVE = (dEast / horizDist * correctionSpeed).toFloat()
                    }

                    if (horizDist > padRadius || state.altitudeMeters > target.approachAltitudeMeters + 1f) {
                        val altErr = target.approachAltitudeMeters - state.altitudeMeters
                        targetVU = altErr.coerceIn(-2.5f, 3f)
                    } else {
                        targetVU = if (state.altitudeMeters > 5f) -2.0f else -0.95f
                    }

                    if (state.altitudeMeters <= 0.15f && horizDist <= maxOf(padRadius, 4f)) {
                        clearPrecisionLanding()
                        nextFlightState = FlightState.DISARMED
                        justLanded = true
                    }
                }
            }

            FlightState.DISARMED -> Unit
        }

        val windRad = Math.toRadians(settings.windDirectionDeg.toDouble())
        val isGpsHoverHold = nextFlightState == FlightState.HOVER && !joystick.hasManualDeflection
        val windGustN = if (!isGpsHoverHold && state.altitudeMeters > 2f) (cos(windRad) * settings.windSpeedMs * 0.14).toFloat() else 0f
        val windGustE = if (!isGpsHoverHold && state.altitudeMeters > 2f) (sin(windRad) * settings.windSpeedMs * 0.14).toFloat() else 0f

        val horizAccel = settings.speedMode.accelGain.coerceAtLeast(10f)
        val brakeGain = 13.5f
        val vnGain = if (abs(targetVN) < abs(state.velocityNorth) * 0.5f) brakeGain else horizAccel
        val veGain = if (abs(targetVE) < abs(state.velocityEast) * 0.5f) brakeGain else horizAccel
        val vuGain = if (abs(targetVU) < abs(state.velocityUp) * 0.5f) 11.5f else 7.5f

        var newVN = lerp(state.velocityNorth, targetVN + windGustN, (dt * vnGain).coerceAtMost(1f))
        var newVE = lerp(state.velocityEast, targetVE + windGustE, (dt * veGain).coerceAtMost(1f))
        var newVU = lerp(state.velocityUp, targetVU, (dt * vuGain).coerceAtMost(1f))
        if (isGpsHoverHold && hypot(newVN, newVE) < 0.18f && abs(newVU) < 0.14f) {
            newVN = 0f
            newVE = 0f
            newVU = 0f
        }

        val stepNorth = (newVN * dt).toDouble()
        val stepEast = (newVE * dt).toDouble()
        var nextPos = GeodeticMath.offsetByEnuMeters(state.latitude, state.longitude, stepNorth, stepEast)

        // Sample real Copernicus/Local DEM terrain elevation at the new horizontal coordinate
        val nextGroundMsl = sampleGroundElevationMsl(nextPos.latitude, nextPos.longitude)
        val terrainDeltaM = nextGroundMsl - state.groundElevationMsl

        // Compute new AGL: in Terrain-Following mode, flight controller compensates slope automatically;
        // in fixed barometric mode, rising hills reduce AGL clearance realistically!
        var newAltAgl = if (settings.terrainFollowingEnabled && nextFlightState != FlightState.LANDING) {
            (state.altitudeMeters + newVU * dt).coerceIn(0f, settings.maxAltitudeMeters)
        } else {
            (state.altitudeMeters + newVU * dt - terrainDeltaM).coerceIn(0f, settings.maxAltitudeMeters)
        }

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

        if (justLanded) newAltAgl = 0f

        val terrainWarning = nextFlightState.isAirborne &&
            nextFlightState != FlightState.TAKING_OFF &&
            nextFlightState != FlightState.LANDING &&
            newAltAgl < settings.minTerrainClearanceMeters

        val headingRad = Math.toRadians(newYaw.toDouble())
        val bodyForwardVel = (newVN * cos(headingRad) + newVE * sin(headingRad)).toFloat()
        val bodyRightVel = (-newVN * sin(headingRad) + newVE * cos(headingRad)).toFloat()

        val effectiveHorizMax = (settings.maxHorizontalSpeedMs * if (joystick.boostActive) 1.85f else 1f).coerceAtLeast(1f)
        val maxTiltDeg = settings.speedMode.maxTiltDeg
        val bodyForwardTarget = (targetVN * cos(headingRad) + targetVE * sin(headingRad)).toFloat()
        val isBraking = abs(bodyForwardTarget) < 1f && abs(bodyForwardVel) > 3f
        val brakeFlareDeg = if (isBraking) (bodyForwardVel / effectiveHorizMax) * 10f else 0f
        val desiredPitchDeg = (-(bodyForwardVel / effectiveHorizMax) * maxTiltDeg + brakeFlareDeg)
            .coerceIn(-maxTiltDeg, maxTiltDeg)
        val turnBankDeg = curvedYaw * 11f * (0.4f + 0.6f * abs(curvedPitch))
        val desiredRollDeg = (((bodyRightVel / effectiveHorizMax) * maxTiltDeg) + turnBankDeg)
            .coerceIn(-maxTiltDeg, maxTiltDeg)

        val newPitch = if (justLanded) 0f else lerp(state.pitchDeg, desiredPitchDeg, (dt * 9.5f).coerceAtMost(1f))
        val newRoll = if (justLanded) 0f else lerp(state.rollDeg, desiredRollDeg, (dt * 9.5f).coerceAtMost(1f))

        val groundSpeed = if (justLanded) 0f else GeodeticMath.horizontalSpeed(newVN, newVE)
        val stepDist = hypot(stepNorth, stepEast)

        val thrustLoad = 1f + (groundSpeed / settings.maxHorizontalSpeedMs) * 0.45f + (newVU.coerceAtLeast(0f) / 6f) * 0.6f
        val drainPerSec = if (nextFlightState.isAirborne) 0.14f * thrustLoad else 0.01f
        val newBattery = (state.batteryPercent - drainPerSec * dt).coerceIn(0f, 100f)

        if (newBattery <= 3f && nextFlightState.isAirborne) {
            nextFlightState = FlightState.LANDING
        }

        val bearingHome = GeodeticMath.bearingDegrees(
            nextPos.latitude, nextPos.longitude, state.homeLatitude, state.homeLongitude
        )

        val updated = state.copy(
            latitude = nextPos.latitude,
            longitude = nextPos.longitude,
            altitudeMeters = newAltAgl,
            groundElevationMsl = nextGroundMsl,
            altitudeMsl = nextGroundMsl + newAltAgl,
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
            terrainClearanceWarning = terrainWarning,
            armingProgress = 0f,
            flightDurationSeconds = state.flightDurationSeconds + dt,
            sessionMaxAltitudeMeters = maxOf(state.sessionMaxAltitudeMeters, newAltAgl),
            sessionMaxSpeedMs = maxOf(state.sessionMaxSpeedMs, groundSpeed),
            sessionDistanceFlownMeters = state.sessionDistanceFlownMeters + stepDist
        )

        return updated to (justLanded && updated.flightDurationSeconds > 2f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
