package com.mindsparq.agame.core

import com.mindsparq.agame.model.GameCheckpoint
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameCollectible
import com.mindsparq.agame.model.GameCollectibleType
import com.mindsparq.agame.model.GameVec2
import com.mindsparq.agame.model.GameWorld
import com.mindsparq.agame.world.TrainingValleyWorld
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameSessionEngineTest {
    private fun world(vararg checkpoints: GameCheckpoint, collectibles: List<GameCollectible> = emptyList()) =
        GameWorld("test_world", 7L, checkpoints.toList(), collectibles)

    @Test
    fun `gate checkpoint fires once and advances without replaying`() {
        val gate = GameCheckpoint("gate_1", "Gate", GameVec2(0f, 0f), 10f, GameCheckpointType.GATE, rewardScore = 100)
        val farGate = GameCheckpoint("gate_2", "Far", GameVec2(500f, 500f), 10f, GameCheckpointType.GATE)
        val engine = GameSessionEngine(world(gate, farGate))

        engine.start()
        engine.updatePlayer(GameVec2(2f, 1f), 5f)
        engine.tick(16L)
        engine.updatePlayer(GameVec2(-2f, 0f), 4f)
        engine.tick(160L)

        val state = engine.state.value
        assertEquals(1, state.checkpointIndex)
        assertEquals(setOf("gate_1"), state.completedCheckpointIds)
        assertEquals(100, state.score)
        assertEquals(GameState.RUNNING, state.status)
        assertEquals(0.5f, engine.currentProgress())
    }

    @Test
    fun `landing checkpoint requires speed altitude and vertical speed`() {
        val pad = GameCheckpoint(
            id = "pad",
            name = "Landing Pad",
            position = GameVec2(0f, 0f),
            radiusMeters = 12f,
            type = GameCheckpointType.LANDING,
            maxSpeedMps = 2f,
            rewardScore = 150
        )
        val engine = GameSessionEngine(world(pad))

        engine.start()
        // too fast horizontally
        engine.updatePlayer(GameVec2(0f, 0f), speedMps = 9f, altitudeMeters = 0f, verticalSpeedMps = 0f)
        engine.tick(16L)
        assertEquals(0, engine.state.value.checkpointIndex)

        // slow but still in air
        engine.updatePlayer(GameVec2(0f, 0f), speedMps = 1.0f, altitudeMeters = 10f, verticalSpeedMps = -0.2f)
        engine.tick(16L)
        assertEquals(0, engine.state.value.checkpointIndex)

        // safe touchdown
        engine.updatePlayer(GameVec2(0f, 0f), speedMps = 1.0f, altitudeMeters = 1.0f, verticalSpeedMps = -0.3f)
        engine.tick(16L)
        assertEquals(1, engine.state.value.checkpointIndex)
        assertEquals(GameState.VICTORY, engine.state.value.status)
        assertEquals(150, engine.state.value.score)
    }

    @Test
    fun `task checkpoint stays locked until task is complete`() {
        val task = GameCheckpoint(
            id = "relay",
            name = "Relay",
            position = GameVec2(0f, 0f),
            radiusMeters = 12f,
            type = GameCheckpointType.TASK,
            taskId = "relay_power",
            rewardScore = 200
        )
        val engine = GameSessionEngine(world(task))

        engine.start()
        engine.updatePlayer(GameVec2(0f, 0f), 0f)
        engine.tick(16L)
        assertEquals(0, engine.state.value.checkpointIndex)

        engine.completeTask("relay_power")
        assertEquals(1, engine.state.value.checkpointIndex)
        assertTrue("relay_power" in engine.state.value.completedTaskIds)
        assertEquals(GameState.VICTORY, engine.state.value.status)
    }

    @Test
    fun `collectible is scored only once`() {
        val apple = GameCollectible("apple_1", GameCollectibleType.FRUIT, GameVec2(0f, 0f), 9f, 100)
        val farGate = GameCheckpoint("far", "Far", GameVec2(500f, 500f), 10f, GameCheckpointType.GATE)
        val engine = GameSessionEngine(world(farGate, collectibles = listOf(apple)))

        engine.start()
        engine.updatePlayer(GameVec2(1f, 1f), 3f)
        engine.tick(16L)
        engine.updatePlayer(GameVec2(-1f, 0f), 2f)
        engine.tick(160L)

        assertEquals(setOf("apple_1"), engine.state.value.collectedIds)
        assertEquals(100, engine.state.value.score)
    }

    @Test
    fun `collection checkpoint requires its collectibles`() {
        val crystal = GameCollectible("crystal_1", GameCollectibleType.ENERGY_CRYSTAL, GameVec2(50f, 0f), 8f, 120)
        val collection = GameCheckpoint(
            id = "cache",
            name = "Cache",
            position = GameVec2(0f, 0f),
            radiusMeters = 10f,
            type = GameCheckpointType.COLLECTION,
            requiredCollectibleIds = setOf("crystal_1"),
            rewardScore = 150
        )
        val engine = GameSessionEngine(world(collection, collectibles = listOf(crystal)))

        engine.start()
        engine.updatePlayer(GameVec2(0f, 0f), 0f)
        engine.tick(16L)
        assertEquals(0, engine.state.value.checkpointIndex)

        engine.collect("crystal_1")
        engine.tick(16L)
        assertEquals(1, engine.state.value.checkpointIndex)
        assertEquals(270, engine.state.value.score)
    }

    @Test
    fun `pause freezes time and lives exhaustion fails the level`() {
        val farGate = GameCheckpoint("far", "Far", GameVec2(500f, 500f), 10f, GameCheckpointType.GATE)
        val engine = GameSessionEngine(world(farGate), maxLives = 3)

        engine.start()
        engine.tick(16L)
        engine.pause()
        val pausedElapsed = engine.state.value.elapsedMs
        engine.tick(160L)
        assertEquals(pausedElapsed, engine.state.value.elapsedMs)

        engine.resume()
        engine.tick(16L)
        assertTrue(engine.state.value.elapsedMs > pausedElapsed)
        assertFalse(engine.state.value.lives == 0)

        engine.applyDamage(1)
        engine.applyDamage(1)
        assertEquals(1, engine.state.value.lives)
        engine.applyDamage(2)
        assertEquals(0, engine.state.value.lives)
        assertEquals(GameState.DEFEAT, engine.state.value.status)
    }

    @Test
    fun `all checkpoints completed means level complete with summed score`() {
        val a = GameCheckpoint("a", "A", GameVec2(0f, 0f), 10f, GameCheckpointType.GATE, rewardScore = 100)
        val b = GameCheckpoint("b", "B", GameVec2(0f, 0f), 10f, GameCheckpointType.FINAL, rewardScore = 250)
        val engine = GameSessionEngine(world(a, b))

        engine.start()
        engine.updatePlayer(GameVec2(0f, 0f), 0f)
        assertEquals(1, engine.state.value.checkpointIndex)
        assertEquals(GameState.RUNNING, engine.state.value.status)

        engine.tick(16L)
        assertEquals(2, engine.state.value.checkpointIndex)
        assertEquals(350, engine.state.value.score)
        assertEquals(GameState.VICTORY, engine.state.value.status)
    }

    @Test
    fun `training valley layout is deterministic for the same seed`() = runTest {
        val first = TrainingValleyWorld.build(99L)
        val second = TrainingValleyWorld.build(99L)

        assertEquals(first, second)
        assertEquals(5, first.checkpoints.size)
        assertEquals(3, first.collectibles.size)
        assertEquals(2, first.enemies.size)

        val engine = GameSessionEngine(first)
        engine.start()
        val started = engine.events.first { it is GameEvent.SessionStarted }
        assertTrue(started is GameEvent.SessionStarted)
        assertEquals(99L, (started as GameEvent.SessionStarted).seed)
    }

    @Test
    fun `enemy collision damages player and can defeat`() {
        val enemy = com.mindsparq.agame.model.EnemyDefinition(
            id = "e1",
            name = "Scout",
            position = GameVec2(0f, 0f),
            patrolRadiusMeters = 1f,
            speedMps = 0f,
            damage = 1
        )
        val w = GameWorld(
            id = "enemy_world",
            seed = 1L,
            checkpoints = listOf(GameCheckpoint("g", "G", GameVec2(500f, 500f), 10f, GameCheckpointType.GATE)),
            collectibles = emptyList(),
            enemies = listOf(enemy),
            boundsMeters = 500f
        )
        val engine = GameSessionEngine(w, maxLives = 1)
        engine.start()
        engine.updatePlayer(GameVec2(0f, 0f), 0f)
        engine.tick(16L)
        val state = engine.state.value
        assertEquals(0, state.lives)
        assertEquals(GameState.DEFEAT, state.status)
    }

    @Test
    fun `projectile can defeat enemy and award score`() {
        val enemy = com.mindsparq.agame.model.EnemyDefinition(
            id = "e1",
            name = "Scout",
            position = GameVec2(0f, 20f),
            patrolRadiusMeters = 0f,
            speedMps = 0f,
            damage = 1,
            hp = 1
        )
        val w = GameWorld(
            id = "proj_world",
            seed = 1L,
            checkpoints = listOf(GameCheckpoint("g", "G", GameVec2(500f, 500f), 10f, GameCheckpointType.GATE)),
            collectibles = emptyList(),
            enemies = listOf(enemy),
            boundsMeters = 500f
        )
        val engine = GameSessionEngine(w)
        engine.start()
        engine.updatePlayer(GameVec2(0f, 0f), 0f) // facing north (+y)
        engine.fireProjectile()
        // advance ticks so projectile reaches enemy
        repeat(60) { engine.tick(16L) }
        val state = engine.state.value
        assertTrue(state.enemies.first().defeated)
        assertTrue(state.score >= 75)
    }
}
