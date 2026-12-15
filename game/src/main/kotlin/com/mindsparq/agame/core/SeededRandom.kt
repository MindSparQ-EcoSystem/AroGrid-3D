package com.mindsparq.agame.core

import kotlin.random.Random

/** All gameplay randomness goes through this wrapper so levels are reproducible in tests. */
class SeededRandom(seed: Long) {
    private val delegate: Random = Random(seed)

    fun nextInt(until: Int): Int = delegate.nextInt(until)

    fun nextInt(from: Int, until: Int): Int = delegate.nextInt(from, until)

    fun nextFloat(): Float = delegate.nextFloat()

    fun <T> shuffled(items: Iterable<T>): List<T> = items.shuffled(delegate)
}
