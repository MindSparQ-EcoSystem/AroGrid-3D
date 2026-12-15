package com.mindsparq.agame.core

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class GameEngineTest {
    @Test
    fun `start creates running session and emits event`() = runTest {
        val engine = GameEngine(fixedStepMs = 16L)

        engine.start("training_valley", 4242L)

        val session = engine.snapshot.value.session
        assertEquals("training_valley", session.levelId)
        assertEquals(4242L, session.seed)
        assertEquals(GameState.RUNNING, session.state)

        val event = engine.events.first { it is GameEvent.SessionStarted } as GameEvent.SessionStarted
        assertEquals("training_valley", event.levelId)
        assertEquals(4242L, event.seed)
    }

    @Test
    fun `tick advances elapsed time in fixed steps`() {
        val engine = GameEngine(fixedStepMs = 16L)
        engine.start("training_valley", 4242L)

        engine.tick(32L)

        val session = engine.snapshot.value.session
        assertEquals(2L, session.tickCount)
        assertEquals(32L, session.elapsedMs)
    }

    @Test
    fun `pause freezes simulation and resume continues`() {
        val engine = GameEngine(fixedStepMs = 16L)
        engine.start("training_valley", 4242L)
        engine.tick(16L)

        engine.pause()
        engine.tick(160L)
        assertEquals(GameState.PAUSED, engine.snapshot.value.state)
        assertEquals(1L, engine.snapshot.value.tickCount)

        engine.resume()
        engine.tick(16L)
        assertEquals(GameState.RUNNING, engine.snapshot.value.state)
        assertEquals(2L, engine.snapshot.value.tickCount)
    }

    @Test
    fun `same seed and dt sequence produce identical snapshots`() {
        val dtSequence = listOf(16L, 8L, 40L, 16L)
        val a = GameEngine(fixedStepMs = 16L)
        val b = GameEngine(fixedStepMs = 16L)

        a.start("training_valley", 99L)
        b.start("training_valley", 99L)
        dtSequence.forEach { dt ->
            a.tick(dt)
            b.tick(dt)
        }

        assertEquals(a.snapshot.value, b.snapshot.value)
    }

    @Test
    fun `completion and failure are terminal states`() {
        val complete = GameEngine(fixedStepMs = 16L)
        complete.start("training_valley", 1L)
        complete.completeLevel()
        complete.tick(160L)
        assertEquals(GameState.VICTORY, complete.snapshot.value.state)
        assertEquals(100, complete.snapshot.value.session.score)

        val failed = GameEngine(fixedStepMs = 16L)
        failed.start("training_valley", 1L)
        failed.failLevel("test")
        failed.tick(160L)
        assertEquals(GameState.DEFEAT, failed.snapshot.value.state)
    }
}
