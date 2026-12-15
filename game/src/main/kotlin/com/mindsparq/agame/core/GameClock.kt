package com.mindsparq.agame.core

/**
 * Fixed-step accumulator. Drops excess time instead of accumulating debt after a long stall,
 * so returning from background never produces a burst of simulation steps.
 */
class GameClock(
    val fixedStepMs: Long = 16L,
    private val maxStepsPerTick: Int = 8
) {
    init {
        require(fixedStepMs > 0) { "fixedStepMs must be positive" }
        require(maxStepsPerTick > 0) { "maxStepsPerTick must be positive" }
    }

    private val maxBufferedMs: Long = fixedStepMs * maxStepsPerTick.toLong()
    private var accumulatorMs: Long = 0L

    val pendingMs: Long get() = accumulatorMs

    fun reset() {
        accumulatorMs = 0L
    }

    fun consume(dtMs: Long): Int {
        if (dtMs <= 0L) return 0
        accumulatorMs = (accumulatorMs + dtMs.coerceAtMost(maxBufferedMs)).coerceAtMost(maxBufferedMs)
        val steps = (accumulatorMs / fixedStepMs).toInt()
        accumulatorMs -= steps * fixedStepMs
        return steps
    }
}
