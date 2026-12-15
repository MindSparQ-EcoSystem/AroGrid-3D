package com.mindsparq.agame.model

import com.mindsparq.agame.core.GameState
import kotlin.math.hypot

/** Local game-space position in meters. +x is east/right, +y is north/forward. */
data class GameVec2(val xMeters: Float, val yMeters: Float) {
    fun distanceTo(other: GameVec2): Float = hypot(
        (xMeters - other.xMeters).toDouble(),
        (yMeters - other.yMeters).toDouble()
    ).toFloat()
}

enum class GameCheckpointType {
    GATE,
    LANDING,
    TASK,
    COLLECTION,
    COMBAT,
    REPAIR,
    BONUS,
    FINAL
}

/**
 * One ordered objective in a level. A trigger only fires for the current checkpoint,
 * so a completed checkpoint can never fire again.
 */
data class GameCheckpoint(
    val id: String,
    val name: String,
    val position: GameVec2,
    val radiusMeters: Float,
    val type: GameCheckpointType,
    val maxSpeedMps: Float = Float.MAX_VALUE,
    val taskId: String? = null,
    val requiredCollectibleIds: Set<String> = emptySet(),
    val rewardScore: Int = 100
)

enum class GameCollectibleType {
    FRUIT,
    GOLDEN_FRUIT,
    ENERGY_CRYSTAL,
    BLUE_ORB,
    LIGHTNING,
    REPAIR_KIT,
    MAGNET,
    STAR
}

enum class EnemyBehavior { PATROL, CHASE }

data class EnemyDefinition(
    val id: String,
    val name: String,
    val position: GameVec2,
    val patrolRadiusMeters: Float = 24f,
    val speedMps: Float = 4f,
    val damage: Int = 1,
    val hp: Int = 2,
    val behavior: EnemyBehavior = EnemyBehavior.PATROL
)

data class EnemyRuntimeState(
    val id: String,
    val position: GameVec2,
    val headingDeg: Float = 0f,
    val hp: Int = 2,
    val defeated: Boolean = false
)

data class ProjectileState(
    val id: Int,
    val position: GameVec2,
    val velocity: GameVec2,
    val ttlMs: Long = 1200L
)

data class GameCollectible(
    val id: String,
    val type: GameCollectibleType,
    val position: GameVec2,
    val radiusMeters: Float = 8f,
    val score: Int = 100
)

enum class LandingPhase { NONE, APPROACH, ALIGN, HOVER, DESCEND, TOUCHDOWN, LANDED, FAILED }

data class PlayerSnapshot(
    val position: GameVec2 = GameVec2(0f, 0f),
    val altitudeMeters: Float = 0f,
    val verticalSpeedMps: Float = 0f,
    val speedMps: Float = 0f,
    val headingDeg: Float = 0f,
    val landingPhase: LandingPhase = LandingPhase.NONE
)

/** Pure data definition for one level. No map, GPS, or hardware references. */
data class GameWorld(
    val id: String,
    val seed: Long,
    val checkpoints: List<GameCheckpoint>,
    val collectibles: List<GameCollectible>,
    val enemies: List<EnemyDefinition> = emptyList(),
    val boundsMeters: Float = 320f
)

/** Immutable snapshot consumed by the Compose adapter and renderer. */
data class GameSessionState(
    val worldId: String,
    val seed: Long,
    val status: GameState = GameState.MENU,
    val player: PlayerSnapshot = PlayerSnapshot(),
    val checkpointIndex: Int = 0,
    val completedCheckpointIds: Set<String> = emptySet(),
    val completedTaskIds: Set<String> = emptySet(),
    val collectedIds: Set<String> = emptySet(),
    val enemies: List<EnemyRuntimeState> = emptyList(),
    val projectiles: List<ProjectileState> = emptyList(),
    val score: Int = 0,
    val lives: Int = 3,
    val elapsedMs: Long = 0L,
    val tickCount: Long = 0L
)
