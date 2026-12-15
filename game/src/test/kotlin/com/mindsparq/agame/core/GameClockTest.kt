package com.mindsparq.agame.core

import org.junit.Assert.assertEquals
import org.junit.Test

class GameClockTest {
    @Test
    fun `consumes whole fixed steps and keeps remainder`() {
        val clock = GameClock(fixedStepMs = 16L, maxStepsPerTick = 8)

        assertEquals(0, clock.consume(8L))
        assertEquals(8L, clock.pendingMs)

        assertEquals(1, clock.consume(8L))
        assertEquals(0L, clock.pendingMs)
    }

    @Test
    fun `drops time debt after long stall`() {
        val clock = GameClock(fixedStepMs = 16L, maxStepsPerTick = 8)

        assertEquals(8, clock.consume(5_000L))
        assertEquals(0L, clock.pendingMs)

        assertEquals(8, clock.consume(1_000L))
        assertEquals(0L, clock.pendingMs)
    }

    @Test
    fun `reset clears pending time`() {
        val clock = GameClock(fixedStepMs = 16L)
        clock.consume(7L)
        assertEquals(7L, clock.pendingMs)

        clock.reset()
        assertEquals(0L, clock.pendingMs)
    }
}
