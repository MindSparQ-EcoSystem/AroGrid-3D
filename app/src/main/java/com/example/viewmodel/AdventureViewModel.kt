package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AdventureSaveEntity
import com.example.data.AeroGridDatabase
import com.example.data.FlightRepository
import com.mindsparq.agame.core.GameEvent
import com.mindsparq.agame.core.GameSessionEngine
import com.mindsparq.agame.core.GameState
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameSessionState
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.PlayerSnapshot
import com.mindsparq.agame.physics.FlightInput
import com.mindsparq.agame.physics.FlightPhysics
import com.mindsparq.agame.physics.LandingSequence
import com.mindsparq.agame.world.TrainingValleyWorld
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AdventureUiState(
    val session: GameSessionState = GameSessionState(worldId = "", seed = 0L),
    val worldName: String = "Training Valley",
    val statusMessage: String = "Ready. Start the mission to begin.",
    val controlX: Float = 0f,
    val controlY: Float = 0f,
    val throttleY: Float = 0f, // -1 descend, +1 climb
    val visibleCollectibles: Int = 0,
    val totalCollectibles: Int = 0,
    val currentObjective: String = "Press Start",
    val landingGuidance: String? = null
)

/**
 * App-layer adapter for the pure Kotlin Adventure core.
 * No GPS, no MapLibre, no drone simulator/flight-controller APIs.
 */
class AdventureViewModel(application: Application) : AndroidViewModel(application) {
    private val world = TrainingValleyWorld.build(TrainingValleyWorld.DEFAULT_SEED)
    private val engine = GameSessionEngine(world)
    private val repository = FlightRepository(AeroGridDatabase.getInstance(application).droneDao())

    private val _uiState = MutableStateFlow(
        AdventureUiState(
            session = engine.state.value,
            visibleCollectibles = world.collectibles.size,
            totalCollectibles = world.collectibles.size,
            currentObjective = objectiveFor(engine.state.value)
        )
    )
    val uiState: StateFlow<AdventureUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null
    private var lastSaveMs: Long = 0L

    init {
        viewModelScope.launch {
            engine.state.collectLatest { session ->
                _uiState.value = _uiState.value.copy(
                    session = session,
                    visibleCollectibles = world.collectibles.count { it.id !in session.collectedIds },
                    totalCollectibles = world.collectibles.size,
                    currentObjective = objectiveFor(session),
                    landingGuidance = landingGuidanceFor(session)
                )
                maybeAutosave(session)
            }
        }
        viewModelScope.launch {
            engine.events.collectLatest { event ->
                val message = when (event) {
                    is GameEvent.SessionStarted -> "Mission started: Training Valley"
                    is GameEvent.Paused -> "Paused"
                    is GameEvent.Resumed -> "Resumed"
                    is GameEvent.CheckpointReached -> "Checkpoint complete (+${event.scoreAwarded})"
                    is GameEvent.CollectiblePickedUp -> "Collected item (+${event.scoreAwarded})"
                    is GameEvent.TaskMarkedComplete -> "Task complete: ${event.taskId}"
                    is GameEvent.LivesChanged -> "Lives: ${event.lives}"
                    is GameEvent.LevelCompleted -> "Level complete! Score ${event.score}"
                    is GameEvent.LevelFailed -> "Mission failed: ${event.reason}"
                    is GameEvent.Tick -> return@collectLatest
                }
                _uiState.value = _uiState.value.copy(statusMessage = message)
                if (event is GameEvent.LevelCompleted || event is GameEvent.LevelFailed || event is GameEvent.Paused) {
                    saveNow(engine.state.value)
                }
            }
        }
        loadSavedGame()
    }

    fun startOrRestart() {
        _uiState.value = _uiState.value.copy(controlX = 0f, controlY = 0f, throttleY = 0f)
        engine.start()
        ensureTicker()
    }

    fun pause() {
        engine.pause()
    }

    fun resume() {
        engine.resume()
        ensureTicker()
    }

    fun togglePause() {
        when (_uiState.value.session.status) {
            GameState.RUNNING -> pause()
            GameState.PAUSED -> resume()
            else -> startOrRestart()
        }
    }

    fun reset() {
        stopTicker()
        engine.reset()
        _uiState.value = _uiState.value.copy(
            controlX = 0f,
            controlY = 0f,
            throttleY = 0f,
            statusMessage = "Reset. Press Start to play."
        )
        viewModelScope.launch { repository.deleteAdventureSave(world.id) }
    }

    fun saveNow() {
        saveNow(engine.state.value)
    }

    private fun maybeAutosave(session: GameSessionState) {
        if (session.status != GameState.RUNNING) return
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < 3000L) return
        lastSaveMs = now
        saveNow(session)
    }

    private fun saveNow(session: GameSessionState) {
        if (session.worldId.isBlank()) return
        val entity = AdventureSaveEntity(
            worldId = session.worldId,
            seed = session.seed,
            status = session.status.name,
            playerX = session.player.position.xMeters,
            playerY = session.player.position.yMeters,
            playerSpeedMps = session.player.speedMps,
            playerHeadingDeg = session.player.headingDeg,
            checkpointIndex = session.checkpointIndex,
            completedCheckpointIdsCsv = session.completedCheckpointIds.joinToString(","),
            completedTaskIdsCsv = session.completedTaskIds.joinToString(","),
            collectedIdsCsv = session.collectedIds.joinToString(","),
            score = session.score,
            lives = session.lives,
            elapsedMs = session.elapsedMs,
            tickCount = session.tickCount
        )
        viewModelScope.launch { runCatching { repository.upsertAdventureSave(entity) } }
    }

    private fun loadSavedGame() {
        viewModelScope.launch {
            val save = runCatching { repository.getAdventureSave(world.id) }.getOrNull() ?: return@launch
            val status = runCatching { GameState.valueOf(save.status) }.getOrDefault(GameState.MENU)
            val safeStatus = if (status == GameState.RUNNING) GameState.PAUSED else status
            val restored = GameSessionState(
                worldId = save.worldId,
                seed = save.seed,
                status = safeStatus,
                player = PlayerSnapshot(position = GameVec2(save.playerX, save.playerY), speedMps = save.playerSpeedMps, headingDeg = save.playerHeadingDeg),
                checkpointIndex = save.checkpointIndex,
                completedCheckpointIds = save.completedCheckpointIdsCsv.split(',').filter { it.isNotBlank() }.toSet(),
                completedTaskIds = save.completedTaskIdsCsv.split(',').filter { it.isNotBlank() }.toSet(),
                collectedIds = save.collectedIdsCsv.split(',').filter { it.isNotBlank() }.toSet(),
                enemies = emptyList(),
                score = save.score,
                lives = save.lives,
                elapsedMs = save.elapsedMs,
                tickCount = save.tickCount
            )
            engine.restore(restored)
            _uiState.value = _uiState.value.copy(
                statusMessage = if (safeStatus == GameState.PAUSED) "Loaded saved progress. Resume when ready." else "Loaded saved progress."
            )
        }
    }

    fun setControl(x: Float, y: Float) {
        _uiState.value = _uiState.value.copy(
            controlX = x.coerceIn(-1f, 1f),
            controlY = y.coerceIn(-1f, 1f)
        )
    }

    fun setThrottle(y: Float) {
        _uiState.value = _uiState.value.copy(throttleY = y.coerceIn(-1f, 1f))
    }

    fun completeCurrentTask() {
        val checkpoint = world.checkpoints.getOrNull(_uiState.value.session.checkpointIndex) ?: return
        val taskId = checkpoint.taskId ?: return
        engine.completeTask(taskId)
    }

    fun fire() {
        engine.fireProjectile()
    }

    private fun ensureTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = viewModelScope.launch {
            var last = System.nanoTime()
            while (isActive) {
                delay(16L)
                val now = System.nanoTime()
                val dtMs = ((now - last) / 1_000_000L).coerceAtLeast(1L)
                last = now
                val session = engine.state.value
                if (session.status != GameState.RUNNING) continue

                val input = FlightInput(
                    x = _uiState.value.controlX,
                    y = _uiState.value.controlY,
                    throttle = _uiState.value.throttleY
                )
                val moved = FlightPhysics.step(
                    current = session.player,
                    input = input,
                    dtSec = dtMs / 1000f,
                    boundsMeters = world.boundsMeters
                )
                engine.updatePlayer(
                    position = moved.position,
                    speedMps = moved.speedMps,
                    headingDeg = moved.headingDeg,
                    altitudeMeters = moved.altitudeMeters,
                    verticalSpeedMps = moved.verticalSpeedMps,
                    landingPhase = moved.landingPhase
                )
                engine.tick(dtMs)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun landingGuidanceFor(session: GameSessionState): String? {
        if (session.status != GameState.RUNNING) return null
        val checkpoint = world.checkpoints.getOrNull(session.checkpointIndex) ?: return null
        if (checkpoint.type != GameCheckpointType.LANDING) return null
        return LandingSequence.guidance(checkpoint, session.player)
    }

    private fun objectiveFor(session: GameSessionState): String {
        return when (session.status) {
            GameState.MENU -> "Press Start to enter Training Valley"
            GameState.PAUSED -> "Paused"
            GameState.VICTORY -> "All checkpoints complete"
            GameState.DEFEAT -> "Mission failed - restart"
            GameState.RUNNING -> {
                val checkpoint = world.checkpoints.getOrNull(session.checkpointIndex)
                    ?: return "Fly to finish"
                when (checkpoint.type) {
                    GameCheckpointType.LANDING -> "Land gently at ${checkpoint.name} (<= ${checkpoint.maxSpeedMps} m/s, near ground)"
                    GameCheckpointType.TASK -> {
                        val taskId = checkpoint.taskId
                        if (taskId != null && taskId !in session.completedTaskIds) {
                            "Reach ${checkpoint.name} and complete task: $taskId"
                        } else {
                            "Fly into ${checkpoint.name}"
                        }
                    }
                    GameCheckpointType.COLLECTION -> "Collect required items then reach ${checkpoint.name}"
                    GameCheckpointType.REPAIR -> "Reach ${checkpoint.name} for repair"
                    else -> "Fly to ${checkpoint.name}"
                }
            }
        }
    }

    fun world() = world

    override fun onCleared() {
        stopTicker()
        super.onCleared()
    }
}
