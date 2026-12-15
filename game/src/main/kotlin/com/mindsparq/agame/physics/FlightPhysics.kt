package com.mindsparq.agame.physics

import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.PlayerSnapshot
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/** Neutral stick/throttle command. +y is forward, throttle +1 climbs and -1 descends. */
data class FlightInput(
    val x: Float = 0f,
    val y: Float = 0f,
    val throttle: Float = 0f
) {
    companion object {
        val NEUTRAL = FlightInput()
    }
}

/**
 * Pure, frame-rate independent drone movement for adventure mode.
 * No Android, map, simulator or hardware dependencies.
 */
object FlightPhysics {
    const val MAX_SPEED_MPS = 18f
    const val MAX_VERTICAL_SPEED_MPS = 6f
    const val MAX_ALTITUDE_METERS = 80f

    private const val HORIZONTAL_RESPONSE_SEC = 0.16f
    private const val VERTICAL_RESPONSE_SEC = 0.22f

    /**
     * Smoothly accelerates towards the commanded velocity so releasing the stick
     * coasts to a stop instead of snapping to zero.
     */
    fun step(
        current: PlayerSnapshot,
        input: FlightInput,
        dtSec: Float,
        boundsMeters: Float,
        maxSpeedMps: Float = MAX_SPEED_MPS,
        maxAltitudeMeters: Float = MAX_ALTITUDE_METERS
    ): PlayerSnapshot {
        val dt = dtSec.coerceIn(0f, 0.1f)
        val magnitude = hypot(input.x.toDouble(), input.y.toDouble()).toFloat().coerceAtMost(1f)
        val targetSpeed = maxSpeedMps.coerceAtLeast(0f) * magnitude
        val dirX = if (magnitude > 0.001f) input.x / magnitude else 0f
        val dirY = if (magnitude > 0.001f) input.y / magnitude else 0f

        val horizontalBlend = 1f - exp(-dt / HORIZONTAL_RESPONSE_SEC)
        val speed = current.speedMps + (targetSpeed - current.speedMps) * horizontalBlend
        val limit = boundsMeters.coerceAtLeast(0f)
        val nextX = (current.position.xMeters + dirX * speed * dt).coerceIn(-limit, limit)
        val nextY = (current.position.yMeters + dirY * speed * dt).coerceIn(-limit, limit)

        val heading = if (magnitude > 0.02f) {
            ((Math.toDegrees(atan2(input.x.toDouble(), input.y.toDouble())) + 360.0) % 360.0).toFloat()
        } else {
            current.headingDeg
        }

        val targetVertical = input.throttle.coerceIn(-1f, 1f) * MAX_VERTICAL_SPEED_MPS
        val verticalBlend = 1f - exp(-dt / VERTICAL_RESPONSE_SEC)
        val verticalSpeed = current.verticalSpeedMps + (targetVertical - current.verticalSpeedMps) * verticalBlend
        val altitude = (current.altitudeMeters + verticalSpeed * dt).coerceIn(0f, maxAltitudeMeters.coerceAtLeast(0f))
        val settledVerticalSpeed = when {
            altitude <= 0f && verticalSpeed < 0f -> 0f
            altitude >= maxAltitudeMeters && verticalSpeed > 0f -> 0f
            else -> verticalSpeed
        }

        return PlayerSnapshot(
            position = GameVec2(nextX, nextY),
            altitudeMeters = altitude,
            verticalSpeedMps = settledVerticalSpeed,
            speedMps = speed,
            headingDeg = heading,
            landingPhase = current.landingPhase
        )
    }
}
