package com.mindsparq.agame.core

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns Adventure gameplay state only. It has no dependency on Android, GPS, MapLibre,
 * the simulator physics engine, or any flight-controller/hardware API.
 */
class GameEngine(
    fixedStepMs: Long = 16L,
    maxStepsPerTick: Int = 8
) {
    private val clock = GameClock(fixedStepMs, maxStepsPerTick)

    private val _snapshot = MutableStateFlow(GameSnapshot(GameSession(levelId = "", seed = 0L)))
    val snapshot: StateFlow<GameSnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<GameEvent>(replay = 1, extraBufferCapacity = 64)
    val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    fun start(levelId: String, seed: Long) {
        clock.reset()
        val session = GameSession(levelId = levelId, seed = seed, state = GameState.RUNNING)
        _snapshot.value = GameSnapshot(session)
        emit(GameEvent.SessionStarted(levelId, seed))
    }

    fun pause() {
        val current = _snapshot.value.session
        if (current.state != GameState.RUNNING) return
        clock.reset()
        _snapshot.value = GameSnapshot(current.copy(state = GameState.PAUSED))
        emit(GameEvent.Paused)
    }

    fun resume() {
        val current = _snapshot.value.session
        if (current.state != GameState.PAUSED) return
        clock.reset()
        _snapshot.value = GameSnapshot(current.copy(state = GameState.RUNNING))
        emit(GameEvent.Resumed)
    }

    fun tick(dtMs: Long) {
        val current = _snapshot.value.session
        if (current.state != GameState.RUNNING) return
        val steps = clock.consume(dtMs)
        if (steps == 0) return

        var next = current
        repeat(steps) {
            next = next.copy(
                elapsedMs = next.elapsedMs + clock.fixedStepMs,
                tickCount = next.tickCount + 1L
            )
        }
        _snapshot.value = GameSnapshot(next)
        emit(GameEvent.Tick(next.elapsedMs, next.tickCount))
    }

    fun completeLevel() {
        val current = _snapshot.value.session
        if (current.state != GameState.RUNNING) return
        val completed = current.copy(state = GameState.VICTORY, score = current.score + 100)
        _snapshot.value = GameSnapshot(completed)
        emit(GameEvent.LevelCompleted(completed.levelId, completed.score))
    }

    fun failLevel(reason: String) {
        val current = _snapshot.value.session
        if (current.state != GameState.RUNNING) return
        _snapshot.value = GameSnapshot(current.copy(state = GameState.DEFEAT))
        emit(GameEvent.LevelFailed(current.levelId, reason))
    }

    private fun emit(event: GameEvent) {
        _events.tryEmit(event)
    }
}
