package com.mindsparq.agame.core

/** Immutable state handed to the UI adapter. Renderer interpolation reads this, never mutates it. */
data class GameSnapshot(
    val session: GameSession,
    val state: GameState = session.state,
    val elapsedMs: Long = session.elapsedMs,
    val tickCount: Long = session.tickCount
)
