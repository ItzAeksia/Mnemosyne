package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val near = NearWords(listOf("receipt", "recipe", "boarding", "naive", "cat", "car"))

    @Test
    fun oneSlipIsForgiven() {
        for (typed in listOf("reciept", "receit", "receiptt", "receapt")) assertEquals(typed, listOf("receipt"), near.near(typed))
        assertEquals(listOf("boarding"), near.near("oarding"))
        assertEquals(listOf("boarding"), near.near("boardin"))
    }

    @Test
    fun twoSlipsAndShortWordsAreNot() {
        assertFalse(NearWords.oneSlip("receipt", "recipes"))
        assertEquals(emptyList<String>(), near.near("cat"))
    }

    @Test
    fun wordsAreSplitLikeTheIndex() {
        assertEquals(listOf("naive", "cafe", "5", "65"), NearWords.split("Naïve CAFÉ, £5.65!"))
        assertEquals("", NearWords.query("!!! \"", near))
        assertTrue(NearWords.query("reciept 07", near) == "(\"reciept\"* OR \"receipt\") AND (\"07\"*)")
    }

    @Test
    fun everyLineOfATallPictureBelongsToOneSlice() {
        for ((width, height) in listOf(1440 to 3120, 1440 to 3460, 1440 to 16_000, 1080 to 4321, 720 to 40_000)) {
            val slices = Slices.of(width, height)
            for (y in 0 until height) assertEquals("$width x $height at $y", 1, slices.count { y >= it.from && y < it.to && y >= it.top && y < it.bottom })
        }
    }

    @Test
    fun shrinkingKeepsTheColour() {
        val grey = Picture(1000, 700, IntArray(700_000) { 0x336699 })
        val small = grey.shrunk(224, 224)
        for ((c, value) in listOf(0x33, 0x66, 0x99).withIndex()) small[c].forEach { assertEquals(value.toFloat(), it, 0.05f) }
        grey.shrunk(1200, 900)[0].forEach { assertEquals(0x33.toFloat(), it, 0.05f) }
    }
}
