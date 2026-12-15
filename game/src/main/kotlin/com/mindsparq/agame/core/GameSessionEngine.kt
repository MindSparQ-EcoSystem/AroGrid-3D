package com.mindsparq.agame.core

import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameCollectible
import com.mindsparq.agame.model.EnemyRuntimeState
import com.mindsparq.agame.model.GameSessionState
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.GameWorld
import com.mindsparq.agame.model.LandingPhase
import com.mindsparq.agame.model.PlayerSnapshot
import com.mindsparq.agame.model.ProjectileState
import com.mindsparq.agame.physics.LandingSequence
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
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
        enemies = world.enemies.map { EnemyRuntimeState(id = it.id, position = it.position, hp = it.hp) },
        projectiles = emptyList(),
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

    /** Restore a previously saved session (e.g. from Room). Keeps world definition authoritative. */
    fun restore(saved: GameSessionState) {
        clock.reset()
        val safeIndex = saved.checkpointIndex.coerceIn(0, world.checkpoints.size)
        val restored = saved.copy(
            worldId = world.id,
            seed = world.seed,
            checkpointIndex = safeIndex,
            collectedIds = saved.collectedIds.filter { id -> world.collectibles.any { it.id == id } }.toSet(),
            completedCheckpointIds = saved.completedCheckpointIds.filter { id -> world.checkpoints.any { it.id == id } }.toSet(),
            enemies = world.enemies.map { def ->
                saved.enemies.firstOrNull { it.id == def.id } ?: com.mindsparq.agame.model.EnemyRuntimeState(def.id, def.position, hp = def.hp)
            },
            projectiles = emptyList(),
            status = when (saved.status) {
                GameState.VICTORY, GameState.DEFEAT, GameState.PAUSED, GameState.MENU, GameState.RUNNING -> saved.status
            }
        )
        _state.value = restored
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

    fun updatePlayer(
        position: GameVec2,
        speedMps: Float,
        headingDeg: Float = _state.value.player.headingDeg,
        altitudeMeters: Float = _state.value.player.altitudeMeters,
        verticalSpeedMps: Float = _state.value.player.verticalSpeedMps,
        landingPhase: LandingPhase = _state.value.player.landingPhase
    ) {
        if (_state.value.status != GameState.RUNNING) return
        val candidate = PlayerSnapshot(
            position = position,
            altitudeMeters = altitudeMeters.coerceAtLeast(0f),
            verticalSpeedMps = verticalSpeedMps,
            speedMps = speedMps.coerceAtLeast(0f),
            headingDeg = headingDeg,
            landingPhase = landingPhase
        )
        // The engine owns landing state; the adapter's phase hint is ignored.
        val authoritativePhase = currentCheckpoint()
            ?.takeIf { it.type == GameCheckpointType.LANDING }
            ?.let { LandingSequence.evaluate(it, candidate) }
            ?: LandingPhase.NONE
        _state.value = _state.value.copy(player = candidate.copy(landingPhase = authoritativePhase))
        evaluateProximity()
    }

    fun tick(dtMs: Long) {
        if (_state.value.status != GameState.RUNNING) return
        val steps = clock.consume(dtMs)
        if (steps == 0) return

        var next = _state.value
        repeat(steps) {
            if (next.status != GameState.RUNNING) return@repeat
            next = next.copy(
                elapsedMs = next.elapsedMs + clock.fixedStepMs,
                tickCount = next.tickCount + 1L
            )
            next = advanceProjectiles(next, clock.fixedStepMs)
            next = advanceEnemies(next, clock.fixedStepMs)
        }
        _state.value = next
        if (next.status == GameState.RUNNING) {
            emit(GameEvent.Tick(next.elapsedMs, next.tickCount))
            evaluateProximity()
        }
    }

    fun fireProjectile() {
        val current = _state.value
        if (current.status != GameState.RUNNING) return
        // headingDeg: 0=north(+y), 90=east(+x)
        val headingRad = Math.toRadians(current.player.headingDeg.toDouble())
        val speed = 42f
        val vel = GameVec2((sin(headingRad) * speed).toFloat(), (cos(headingRad) * speed).toFloat())
        val start = GameVec2(
            current.player.position.xMeters + vel.xMeters * 0.05f,
            current.player.position.yMeters + vel.yMeters * 0.05f
        )
        val projectile = ProjectileState(
            id = (current.tickCount % 100000).toInt() + current.projectiles.size + 1,
            position = start,
            velocity = vel,
            ttlMs = 1200L
        )
        _state.value = current.copy(projectiles = (current.projectiles + projectile).takeLast(12))
    }

    private fun advanceProjectiles(state: GameSessionState, stepMs: Long): GameSessionState {
        if (state.projectiles.isEmpty()) return state
        val dtSec = stepMs / 1000f
        val moved = state.projectiles.mapNotNull { p ->
            val ttl = p.ttlMs - stepMs
            if (ttl <= 0) return@mapNotNull null
            val nx = p.position.xMeters + p.velocity.xMeters * dtSec
            val ny = p.position.yMeters + p.velocity.yMeters * dtSec
            if (kotlin.math.abs(nx) > world.boundsMeters + 30f || kotlin.math.abs(ny) > world.boundsMeters + 30f) return@mapNotNull null
            p.copy(position = GameVec2(nx, ny), ttlMs = ttl)
        }.toMutableList()

        var enemies = state.enemies
        var score = state.score
        val survivors = mutableListOf<ProjectileState>()
        for (p in moved) {
            var hit = false
            enemies = enemies.map { e ->
                if (hit || e.defeated) return@map e
                if (p.position.distanceTo(e.position) <= 9f) {
                    hit = true
                    val hp = (e.hp - 1).coerceAtLeast(0)
                    if (hp == 0) {
                        score += 75
                        e.copy(hp = 0, defeated = true)
                    } else {
                        e.copy(hp = hp)
                    }
                } else e
            }
            if (!hit) survivors += p
        }
        return state.copy(projectiles = survivors, enemies = enemies, score = score)
    }

    private fun advanceEnemies(state: GameSessionState, stepMs: Long): GameSessionState {
        if (state.status != GameState.RUNNING || world.enemies.isEmpty()) return state
        val dtSec = stepMs / 1000f
        var nextState = state
        val updated = world.enemies.map { def ->
            val runtime = nextState.enemies.firstOrNull { it.id == def.id } ?: EnemyRuntimeState(def.id, def.position, hp = def.hp)
            if (runtime.defeated) return@map runtime
            // simple patrol around spawn, chase a bit when player is near
            val target = if (state.player.position.distanceTo(runtime.position) < def.patrolRadiusMeters * 1.5f) {
                state.player.position
            } else {
                val angle = (state.elapsedMs / 700.0) + def.id.hashCode() * 0.1
                GameVec2(
                    def.position.xMeters + cos(angle).toFloat() * def.patrolRadiusMeters,
                    def.position.yMeters + sin(angle).toFloat() * def.patrolRadiusMeters
                )
            }
            val dx = target.xMeters - runtime.position.xMeters
            val dy = target.yMeters - runtime.position.yMeters
            val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            val move = (def.speedMps * dtSec).coerceAtMost(dist)
            val nx = if (dist > 0.001f) runtime.position.xMeters + (dx / dist) * move else runtime.position.xMeters
            val ny = if (dist > 0.001f) runtime.position.yMeters + (dy / dist) * move else runtime.position.yMeters
            val heading = if (dist > 0.001f) ((Math.toDegrees(atan2(dx.toDouble(), dy.toDouble())) + 360.0) % 360.0).toFloat() else runtime.headingDeg
            val moved = runtime.copy(position = GameVec2(nx, ny), headingDeg = heading)
            // collision with player
            val hitRadius = 7f
            if (nextState.status == GameState.RUNNING && moved.position.distanceTo(nextState.player.position) <= hitRadius) {
                val lives = (nextState.lives - def.damage).coerceAtLeast(0)
                nextState = nextState.copy(lives = lives)
                emit(GameEvent.LivesChanged(lives))
                if (lives == 0) {
                    nextState = nextState.copy(status = GameState.DEFEAT)
                    emit(GameEvent.LevelFailed(world.id, "enemy_${def.id}", nextState.elapsedMs))
                }
                return@map moved.copy(hp = def.hp, position = def.position) // hit: player damaged, enemy resets to spawn
            }
            moved
        }
        return nextState.copy(enemies = updated)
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
                if (!LandingSequence.canLand(checkpoint, current.player)) return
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
