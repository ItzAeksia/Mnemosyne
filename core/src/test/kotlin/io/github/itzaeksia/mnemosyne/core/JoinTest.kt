package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

class JoinTest {
    @Test
    fun aPictureFoundBothWaysComesFirst() {
        assertEquals(3L, Join.mix(exact = listOf(1, 2, 3), near = emptyList(), loose = emptyList(), looks = listOf(7, 3, 8)).first())
        assertEquals("Neither way buries the other", setOf(1L, 7L), Join.mix(listOf(1, 2), emptyList(), emptyList(), listOf(7, 8)).take(2).toSet())
        assertEquals("As typed, then a slip away, then only some of the words", listOf(1L, 2L, 3L), Join.mix(listOf(1), listOf(2), listOf(3), emptyList()))
        assertEquals(emptyList<Long>(), Join.mix(emptyList(), emptyList(), emptyList(), emptyList()))
    }

    @Test
    fun numbersHaveNoLooks() {
        for (typed in listOf("482913", "£5.65", "14:30", "A1B3C", "", "!")) assertFalse(typed, Join.hasLooks(typed))
        for (typed in listOf("passport", "2 cats", "iPhone 12 box")) assertTrue(typed, Join.hasLooks(typed))
    }

    @Test
    fun packingBarelyChangesAnything() {
        val random = Random(1)
        fun vector() = FloatArray(512) { random.nextFloat() - 0.5f }.let { v -> val l = sqrt(v.sumOf { (it * it).toDouble() }).toFloat(); FloatArray(512) { v[it] / l } }
        repeat(50) {
            val a = vector()
            val b = vector()
            assertEquals(alike(a, b), Packed.alike(Packed.pack(a), b), 0.002f)
        }
        assertEquals("Another model's answer is never compared", -1f, Packed.alike(ByteArray(10), vector()), 0f)
    }
}
