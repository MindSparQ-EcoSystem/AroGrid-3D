package com.mindsparq.agame.core

/** One-way notifications for UI/audio/save adapters. Never commands to hardware. */
sealed interface GameEvent {
    data class SessionStarted(val levelId: String, val seed: Long) : GameEvent
    data object Paused : GameEvent
    data object Resumed : GameEvent
    data class Tick(val elapsedMs: Long, val tickCount: Long) : GameEvent
    data class CheckpointReached(
        val checkpointId: String,
        val checkpointType: String,
        val scoreAwarded: Int
    ) : GameEvent
    data class CollectiblePickedUp(val collectibleId: String, val scoreAwarded: Int) : GameEvent
    data class TaskMarkedComplete(val taskId: String) : GameEvent
    data class LivesChanged(val lives: Int) : GameEvent
    data class LevelCompleted(
        val levelId: String,
        val score: Int,
        val elapsedMs: Long = 0L
    ) : GameEvent
    data class LevelFailed(
        val levelId: String,
        val reason: String,
        val elapsedMs: Long = 0L
    ) : GameEvent
}
