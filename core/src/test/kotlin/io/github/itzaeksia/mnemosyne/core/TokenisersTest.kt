package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The expected numbers come from CLIP's original tokeniser. */
class TokenisersTest {
    private val clip = ClipTokeniser.fromResources()

    private fun check(text: String, vararg expected: Long) = assertEquals(text, expected.toList(), clip.encode(text, 32).dropLastWhile { it == 0L }.drop(1).dropLast(1))

    @Test
    fun matchesTheOriginal() {
        check("a dog on a beach", 320, 1929, 525, 320, 2117)
        check("Receipt from Tesco £5.65", 30479, 633, 15434, 1950, 276, 269, 277, 276)
        check("my sister's birthday cake, 2 candles!", 607, 3677, 568, 1166, 2972, 267, 273, 15472, 256)
        check("café crème Zürich naïve", 15304, 1075, 12138, 614, 89, 6522, 4021, 1097, 35689, 563)
        check("dog 🐶 park", 1929, 10631, 1452)
        check("supercalifragilisticexpialidocious photographs", 1642, 2857, 13093, 2076, 5868, 26850, 835, 639, 38466, 15759)
    }

    @Test
    fun longTextIsCutButStillEnds() {
        val codes = clip.encode("dog ".repeat(100), 32)
        assertEquals(32, codes.size)
        assertEquals(ClipTokeniser.START.toLong(), codes.first())
        assertEquals(ClipTokeniser.FINISH.toLong(), codes.last())
    }
}
