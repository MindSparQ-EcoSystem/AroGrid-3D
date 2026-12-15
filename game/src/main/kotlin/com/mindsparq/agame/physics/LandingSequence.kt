package com.mindsparq.agame.physics

import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.LandingPhase
import com.mindsparq.agame.model.PlayerSnapshot
import kotlin.math.abs

/**
 * Authoritative landing sequence and validation for landing checkpoints.
 * Pure game rules: approach -> align -> hover -> descend -> touchdown -> landed.
 */
object LandingSequence {
    const val MAX_TOUCHDOWN_ALTITUDE_METERS = 2.5f
    const val MAX_TOUCHDOWN_VERTICAL_SPEED_MPS = 1.2f
    const val HOVER_ALTITUDE_METERS = 6f
    const val APPROACH_ALTITUDE_METERS = 8f

    /** A player must be inside this fraction of the pad radius before descending. */
    const val ALIGN_RADIUS_FRACTION = 0.6f

    fun alignRadius(checkpoint: GameCheckpoint): Float = checkpoint.radiusMeters * ALIGN_RADIUS_FRACTION

    fun evaluate(checkpoint: GameCheckpoint, player: PlayerSnapshot): LandingPhase {
        val distance = player.position.distanceTo(checkpoint.position)
        val aligned = distance <= alignRadius(checkpoint) && player.speedMps <= checkpoint.maxSpeedMps

        if (distance > checkpoint.radiusMeters || player.altitudeMeters > APPROACH_ALTITUDE_METERS) {
            return LandingPhase.APPROACH
        }
        if (!aligned) {
            return if (player.speedMps > checkpoint.maxSpeedMps) LandingPhase.FAILED else LandingPhase.ALIGN
        }
        if (abs(player.verticalSpeedMps) > MAX_TOUCHDOWN_VERTICAL_SPEED_MPS) {
            return LandingPhase.FAILED
        }
        if (player.altitudeMeters <= 0.2f) return LandingPhase.LANDED
        if (player.altitudeMeters <= MAX_TOUCHDOWN_ALTITUDE_METERS) return LandingPhase.TOUCHDOWN
        if (player.altitudeMeters <= HOVER_ALTITUDE_METERS) return LandingPhase.DESCEND
        return LandingPhase.HOVER
    }

    fun canLand(checkpoint: GameCheckpoint, player: PlayerSnapshot): Boolean =
        evaluate(checkpoint, player) in setOf(LandingPhase.TOUCHDOWN, LandingPhase.LANDED)

    fun guidance(checkpoint: GameCheckpoint, player: PlayerSnapshot): String =
        when (evaluate(checkpoint, player)) {
            LandingPhase.APPROACH -> "Fly to the pad and slow to ${checkpoint.maxSpeedMps} m/s."
            LandingPhase.FAILED -> "Abort: reduce horizontal/vertical speed or re-align with the pad."
            LandingPhase.HOVER -> "Stable above pad. Ease the throttle down."
            LandingPhase.DESCEND -> "Descend gently (vertical speed <= $MAX_TOUCHDOWN_VERTICAL_SPEED_MPS m/s)."
            LandingPhase.TOUCHDOWN -> "Almost there - hold steady for touchdown."
            LandingPhase.LANDED -> "Touchdown complete."
            else -> "Fly to the landing pad."
        }
}
