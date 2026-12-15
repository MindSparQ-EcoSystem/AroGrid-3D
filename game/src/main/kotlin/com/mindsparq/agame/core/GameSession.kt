package com.mindsparq.agame.core

data class GameSession(
    val levelId: String,
    val seed: Long,
    val elapsedMs: Long = 0L,
    val tickCount: Long = 0L,
    val score: Int = 0,
    val state: GameState = GameState.MENU
)
