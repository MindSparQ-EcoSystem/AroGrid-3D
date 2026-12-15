package com.mindsparq.agame.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SeededRandomTest {
    @Test
    fun `same seed produces same sequence`() {
        val a = SeededRandom(4242L)
        val b = SeededRandom(4242L)

        val first = List(8) { a.nextInt(100) }
        val second = List(8) { b.nextInt(100) }

        assertEquals(first, second)
    }

    @Test
    fun `different seeds produce different sequences`() {
        val a = List(8) { SeededRandom(1L).nextInt(1_000) }
        val b = List(8) { SeededRandom(2L).nextInt(1_000) }

        // Recreate sequences correctly (the lists above only assert construction still works).
        val seqA = SeededRandom(1L).let { r -> List(8) { r.nextInt(1_000) } }
        val seqB = SeededRandom(2L).let { r -> List(8) { r.nextInt(1_000) } }

        assertNotEquals(seqA, seqB)
        assertEquals(8, a.size)
        assertEquals(8, b.size)
    }
}
