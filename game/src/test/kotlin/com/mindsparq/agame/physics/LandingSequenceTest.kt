package com.mindsparq.agame.physics

import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.LandingPhase
import com.mindsparq.agame.model.PlayerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LandingSequenceTest {
    private val pad = GameCheckpoint(
        id = "pad",
        name = "Landing Pad",
        position = GameVec2(0f, 0f),
        radiusMeters = 12f,
        type = GameCheckpointType.LANDING,
        maxSpeedMps = 2f
    )

    @Test
    fun `phases progress from approach to touchdown`() {
        assertEquals(LandingPhase.APPROACH, LandingSequence.evaluate(pad, PlayerSnapshot(position = GameVec2(40f, 0f), altitudeMeters = 1f)))
        assertEquals(LandingPhase.HOVER, LandingSequence.evaluate(pad, PlayerSnapshot(altitudeMeters = 7f)))
        assertEquals(LandingPhase.DESCEND, LandingSequence.evaluate(pad, PlayerSnapshot(altitudeMeters = 4f, verticalSpeedMps = -0.5f)))
        assertEquals(LandingPhase.TOUCHDOWN, LandingSequence.evaluate(pad, PlayerSnapshot(altitudeMeters = 1f, speedMps = 1f, verticalSpeedMps = -0.5f)))
        assertEquals(LandingPhase.LANDED, LandingSequence.evaluate(pad, PlayerSnapshot(altitudeMeters = 0.1f, speedMps = 0.2f)))
    }

    @Test
    fun `unsafe or misaligned approaches are rejected`() {
        assertEquals(LandingPhase.FAILED, LandingSequence.evaluate(pad, PlayerSnapshot(speedMps = 9f)))
        assertEquals(LandingPhase.FAILED, LandingSequence.evaluate(pad, PlayerSnapshot(altitudeMeters = 1f, verticalSpeedMps = -4f)))
        assertEquals(LandingPhase.ALIGN, LandingSequence.evaluate(pad, PlayerSnapshot(position = GameVec2(10f, 0f), altitudeMeters = 1f)))

        assertFalse(LandingSequence.canLand(pad, PlayerSnapshot(position = GameVec2(10f, 0f), altitudeMeters = 1f)))
        assertFalse(LandingSequence.canLand(pad, PlayerSnapshot(altitudeMeters = 1f, verticalSpeedMps = -4f)))
        assertTrue(LandingSequence.canLand(pad, PlayerSnapshot(altitudeMeters = 1f, speedMps = 1f, verticalSpeedMps = -0.5f)))
        assertTrue(LandingSequence.canLand(pad, PlayerSnapshot(altitudeMeters = 0.1f, speedMps = 0.2f)))
    }

    @Test
    fun `guidance describes the current phase`() {
        assertTrue(LandingSequence.guidance(pad, PlayerSnapshot(position = GameVec2(40f, 0f))).contains("Fly to the pad"))
        assertTrue(LandingSequence.guidance(pad, PlayerSnapshot(altitudeMeters = 7f)).contains("throttle"))
        assertTrue(LandingSequence.guidance(pad, PlayerSnapshot(altitudeMeters = 1f, verticalSpeedMps = -4f)).contains("Abort"))
    }
}
