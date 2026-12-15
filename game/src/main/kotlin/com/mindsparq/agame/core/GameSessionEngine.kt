package com.mindsparq.agame.core

import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameCollectible
import com.mindsparq.agame.model.GameSessionState
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.GameWorld
import com.mindsparq.agame.model.PlayerSnapshot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Adventure session rules: ordered checkpoints, one-shot collectibles, tasks, lives,
 * score and pause/resume. Pure Kotlin; no Android/GPS/MapLibre/hardware dependency.
 */
class GameSessionEngine(
    private val world: GameWorld,
    fixedStepMs: Long = 16L,
    maxStepsPerTick: Int = 8,
    private val maxLives: Int = 3
) {
    private val clock = GameClock(fixedStepMs, maxStepsPerTick)

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<GameSessionState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<GameEvent>(replay = 1, extraBufferCapacity = 64)
    val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    private fun initialState(status: GameState = GameState.MENU) = GameSessionState(
        worldId = world.id,
        seed = world.seed,
        status = status,
        player = PlayerSnapshot(),
        checkpointIndex = 0,
        completedCheckpointIds = emptySet(),
        completedTaskIds = emptySet(),
        collectedIds = emptySet(),
        score = 0,
        lives = maxLives.coerceAtLeast(1),
        elapsedMs = 0L,
        tickCount = 0L
    )

    fun currentCheckpoint(): GameCheckpoint? = world.checkpoints.getOrNull(_state.value.checkpointIndex)

    fun currentProgress(): Float {
        if (world.checkpoints.isEmpty()) return 1f
        return _state.value.checkpointIndex.toFloat() / world.checkpoints.size.toFloat()
    }

    fun start() {
        clock.reset()
        _state.value = initialState(GameState.RUNNING)
        emit(GameEvent.SessionStarted(world.id, world.seed))
    }

    fun reset() {
        clock.reset()
        _state.value = initialState()
    }

    fun pause() {
        if (_state.value.status != GameState.RUNNING) return
        clock.reset()
        _state.value = _state.value.copy(status = GameState.PAUSED)
        emit(GameEvent.Paused)
    }

    fun resume() {
        if (_state.value.status != GameState.PAUSED) return
        clock.reset()
        _state.value = _state.value.copy(status = GameState.RUNNING)
        emit(GameEvent.Resumed)
    }

    fun updatePlayer(position: GameVec2, speedMps: Float, headingDeg: Float = _state.value.player.headingDeg) {
        if (_state.value.status != GameState.RUNNING) return
        _state.value = _state.value.copy(
            player = PlayerSnapshot(position, speedMps.coerceAtLeast(0f), headingDeg)
        )
        evaluateProximity()
    }

    fun tick(dtMs: Long) {
        if (_state.value.status != GameState.RUNNING) return
        val steps = clock.consume(dtMs)
        if (steps == 0) return

        var next = _state.value
        repeat(steps) {
            next = next.copy(
                elapsedMs = next.elapsedMs + clock.fixedStepMs,
                tickCount = next.tickCount + 1L
            )
        }
        _state.value = next
        emit(GameEvent.Tick(next.elapsedMs, next.tickCount))
        evaluateProximity()
    }

    fun completeTask(taskId: String) {
        val current = _state.value
        if (current.status != GameState.RUNNING || taskId in current.completedTaskIds) return
        _state.value = current.copy(completedTaskIds = current.completedTaskIds + taskId)
        emit(GameEvent.TaskMarkedComplete(taskId))
        evaluateProximity()
    }

    fun collect(collectibleId: String) {
        val item = world.collectibles.firstOrNull { it.id == collectibleId } ?: return
        collect(listOf(item))
    }

    fun applyDamage(amount: Int = 1) {
        val current = _state.value
        if (current.status != GameState.RUNNING || amount <= 0) return
        val nextLives = (current.lives - amount).coerceAtLeast(0)
        _state.value = current.copy(lives = nextLives)
        emit(GameEvent.LivesChanged(nextLives))
        if (nextLives == 0) failLevel("lives_exhausted")
    }

    fun failLevel(reason: String) {
        val current = _state.value
        if (current.status != GameState.RUNNING) return
        _state.value = current.copy(status = GameState.DEFEAT)
        emit(GameEvent.LevelFailed(world.id, reason, current.elapsedMs))
    }

    private fun completeLevel() {
        val current = _state.value
        if (current.status != GameState.RUNNING) return
        _state.value = current.copy(status = GameState.VICTORY)
        emit(GameEvent.LevelCompleted(world.id, current.score, current.elapsedMs))
    }

    private fun evaluateProximity() {
        val snapshot = _state.value
        if (snapshot.status != GameState.RUNNING) return

        val pickups = world.collectibles.filter {
            it.id !in snapshot.collectedIds &&
                it.score > 0 &&
                snapshot.player.position.distanceTo(it.position) <= it.radiusMeters
        }
        if (pickups.isNotEmpty()) collect(pickups)

        val current = _state.value
        if (current.status != GameState.RUNNING) return
        val checkpoint = world.checkpoints.getOrNull(current.checkpointIndex)
        if (checkpoint == null) {
            completeLevel()
            return
        }
        if (current.player.position.distanceTo(checkpoint.position) > checkpoint.radiusMeters) return

        when (checkpoint.type) {
            GameCheckpointType.LANDING -> {
                if (current.player.speedMps > checkpoint.maxSpeedMps) return
            }
            GameCheckpointType.TASK, GameCheckpointType.COMBAT -> {
                val taskId = checkpoint.taskId
                if (taskId != null && taskId !in current.completedTaskIds) return
            }
            GameCheckpointType.COLLECTION -> {
                if (!checkpoint.requiredCollectibleIds.all { it in current.collectedIds }) return
            }
            else -> Unit
        }

        completeCheckpoint(checkpoint)
    }

    private fun collect(items: List<GameCollectible>) {
        val current = _state.value
        if (current.status != GameState.RUNNING || items.isEmpty()) return
        val fresh = items.filter { it.id !in current.collectedIds }
        if (fresh.isEmpty()) return

        val nextScore = current.score + fresh.sumOf { it.score }
        _state.value = current.copy(
            collectedIds = current.collectedIds + fresh.map { it.id },
            score = nextScore
        )
        fresh.forEach { emit(GameEvent.CollectiblePickedUp(it.id, it.score)) }
    }

    private fun completeCheckpoint(checkpoint: GameCheckpoint) {
        val current = _state.value
        var nextLives = current.lives
        if (checkpoint.type == GameCheckpointType.REPAIR && nextLives < maxLives) {
            nextLives += 1
        }

        val nextIndex = current.checkpointIndex + 1
        _state.value = current.copy(
            checkpointIndex = nextIndex,
            completedCheckpointIds = current.completedCheckpointIds + checkpoint.id,
            score = current.score + checkpoint.rewardScore,
            lives = nextLives
        )
        emit(GameEvent.CheckpointReached(checkpoint.id, checkpoint.type.name, checkpoint.rewardScore))
        if (nextLives != current.lives) emit(GameEvent.LivesChanged(nextLives))
        if (nextIndex >= world.checkpoints.size) completeLevel()
    }

    private fun emit(event: GameEvent) {
        _events.tryEmit(event)
    }
}
