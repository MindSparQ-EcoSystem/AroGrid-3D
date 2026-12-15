package com.mindsparq.agame.physics

import com.mindsparq.agame.model.PlayerSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightPhysicsTest {
    @Test
    fun `forward input accelerates with inertia then coasts down`() {
        var player = PlayerSnapshot()
        repeat(60) {
            player = FlightPhysics.step(player, FlightInput(y = 1f), 1f / 60f, boundsMeters = 320f)
        }
        assertTrue(player.speedMps > 15f)
        assertTrue(player.position.yMeters > 10f)
        assertEquals(0f, player.position.xMeters, 0.001f)

        val speedBeforeRelease = player.speedMps
        player = FlightPhysics.step(player, FlightInput.NEUTRAL, 1f / 60f, boundsMeters = 320f)
        assertTrue(player.speedMps < speedBeforeRelease)
        assertTrue(player.speedMps > 0f)
    }

    @Test
    fun `throttle changes altitude and settles at the ground`() {
        var player = PlayerSnapshot()
        repeat(30) {
            player = FlightPhysics.step(player, FlightInput(throttle = -1f), 1f / 60f, boundsMeters = 320f)
        }
        assertEquals(0f, player.altitudeMeters, 0.001f)
        assertEquals(0f, player.verticalSpeedMps, 0.001f)

        repeat(30) {
            player = FlightPhysics.step(player, FlightInput(throttle = 1f), 1f / 60f, boundsMeters = 320f)
        }
        assertTrue(player.altitudeMeters > 1f)
        assertEquals(0f, player.headingDeg, 0f)
    }

    @Test
    fun `position and altitude stay inside world limits`() {
        var player = PlayerSnapshot()
        repeat(1200) {
            player = FlightPhysics.step(
                player,
                FlightInput(x = 1f, y = 1f, throttle = 1f),
                1f / 60f,
                boundsMeters = 100f
            )
        }
        assertEquals(100f, player.position.xMeters, 0.001f)
        assertEquals(100f, player.position.yMeters, 0.001f)
        assertEquals(FlightPhysics.MAX_ALTITUDE_METERS, player.altitudeMeters, 0.001f)
        assertEquals(0f, player.verticalSpeedMps, 0.001f)
    }

    @Test
    fun `movement is approximately frame-rate independent`() {
        var fine = PlayerSnapshot()
        repeat(160) {
            fine = FlightPhysics.step(fine, FlightInput(y = 1f), 0.01f, boundsMeters = 320f)
        }
        var coarse = PlayerSnapshot()
        repeat(80) {
            coarse = FlightPhysics.step(coarse, FlightInput(y = 1f), 0.02f, boundsMeters = 320f)
        }
        assertEquals(fine.position.yMeters, coarse.position.yMeters, 0.5f)
        assertEquals(fine.speedMps, coarse.speedMps, 0.1f)
    }
}
