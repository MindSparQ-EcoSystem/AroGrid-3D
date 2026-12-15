package com.mindsparq.agame.world

import com.mindsparq.agame.core.SeededRandom
import com.mindsparq.agame.model.EnemyBehavior
import com.mindsparq.agame.model.EnemyDefinition
import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameCollectible
import com.mindsparq.agame.model.GameCollectibleType
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.GameWorld

/** Original, Nepal-inspired fictional Training Valley. Same seed => same level. */
object TrainingValleyWorld {
    const val LEVEL_ID: String = "training_valley"
    const val DEFAULT_SEED: Long = 4242L

    fun build(seed: Long = DEFAULT_SEED): GameWorld {
        val random = SeededRandom(seed)
        fun jitter(x: Float, y: Float, spread: Float = 8f): GameVec2 = GameVec2(
            x + (random.nextFloat() - 0.5f) * spread,
            y + (random.nextFloat() - 0.5f) * spread
        )

        val checkpoints = listOf(
            GameCheckpoint(
                id = "gate_1",
                name = "Wind Gate",
                position = jitter(0f, 60f),
                radiusMeters = 14f,
                type = GameCheckpointType.GATE,
                rewardScore = 100
            ),
            GameCheckpoint(
                id = "landing_1",
                name = "Valley Pad",
                position = jitter(45f, 120f),
                radiusMeters = 13f,
                type = GameCheckpointType.LANDING,
                maxSpeedMps = 2.5f,
                rewardScore = 150
            ),
            GameCheckpoint(
                id = "collection_1",
                name = "Orchard Cache",
                position = jitter(-35f, 175f),
                radiusMeters = 16f,
                type = GameCheckpointType.COLLECTION,
                requiredCollectibleIds = setOf("apple_1", "crystal_1"),
                rewardScore = 150
            ),
            GameCheckpoint(
                id = "task_1",
                name = "Relay Station",
                position = jitter(20f, 230f),
                radiusMeters = 15f,
                type = GameCheckpointType.TASK,
                taskId = "relay_power",
                rewardScore = 200
            ),
            GameCheckpoint(
                id = "final_1",
                name = "Valley Exit",
                position = jitter(0f, 290f),
                radiusMeters = 18f,
                type = GameCheckpointType.FINAL,
                rewardScore = 250
            )
        )

        val collectibles = listOf(
            GameCollectible(
                id = "apple_1",
                type = GameCollectibleType.FRUIT,
                position = jitter(-10f, 82f),
                radiusMeters = 9f,
                score = 100
            ),
            GameCollectible(
                id = "crystal_1",
                type = GameCollectibleType.ENERGY_CRYSTAL,
                position = jitter(-30f, 158f),
                radiusMeters = 9f,
                score = 120
            ),
            GameCollectible(
                id = "orb_1",
                type = GameCollectibleType.BLUE_ORB,
                position = jitter(35f, 205f),
                radiusMeters = 9f,
                score = 140
            )
        )

        val enemies = listOf(
            EnemyDefinition(
                id = "drone_patrol_1",
                name = "Scout Drone",
                position = jitter(20f, 145f),
                patrolRadiusMeters = 26f,
                speedMps = 5.5f,
                damage = 1,
                behavior = EnemyBehavior.PATROL
            ),
            EnemyDefinition(
                id = "drone_patrol_2",
                name = "Scout Drone",
                position = jitter(-15f, 255f),
                patrolRadiusMeters = 22f,
                speedMps = 6.0f,
                damage = 1,
                behavior = EnemyBehavior.CHASE
            )
        )

        return GameWorld(
            id = LEVEL_ID,
            seed = seed,
            checkpoints = checkpoints,
            collectibles = collectibles,
            enemies = enemies,
            boundsMeters = 340f
        )
    }
}
