package io.github.itzaeksia.mnemosyne.core

/** Finds words one slip away from what was typed: a wrong, missing, extra or swapped letter. */
class NearWords(words: Collection<String>) {
    private val all = words.toTypedArray()
    private val pairs = HashMap<String, MutableList<Int>>()

    init {
        all.forEachIndexed { i, word -> chunks(word).forEach { pairs.getOrPut(it) { mutableListOf() } += i } }
    }

    private fun chunks(word: String) = "^$word$".windowed(2).toSet()

    fun near(typed: String): List<String> {
        // A code or a price with one digit changed is a different code or price.
        if (typed.length < 4 || typed.any { it.isDigit() }) return emptyList()
        val shared = HashMap<Int, Int>()
        chunks(typed).forEach { chunk -> pairs[chunk]?.forEach { shared.merge(it, 1, Int::plus) } }
        return shared.filter { it.value >= typed.length - 3 }.map { all[it.key] }.filter { it != typed && oneSlip(typed, it) }
    }

    companion object {
        fun oneSlip(a: String, b: String): Boolean {
            if (kotlin.math.abs(a.length - b.length) > 1) return false
            var i = 0
            while (i < minOf(a.length, b.length) && a[i] == b[i]) i++
            val x = a.substring(i)
            val y = b.substring(i)
            return x.drop(1) == y.drop(1) || x.drop(1) == y || x == y.drop(1) ||
                (x.length > 1 && y.length > 1 && x[0] == y[1] && x[1] == y[0] && x.drop(2) == y.drop(2))
        }

        private val ACCENTS = Regex("\\p{Mn}+")
        private val BREAKS = Regex("[^\\p{L}\\p{N}]+")

        /** The same way the index splits words: small letters, no accents, no punctuation. */
        fun split(text: String) = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(ACCENTS, "").split(BREAKS).filter { it.isNotEmpty() }

        /** A search for the index: every typed word, or anything starting with it, or one slip away. */
        fun query(typed: String, near: NearWords, all: Boolean = true): String = split(typed).distinct().take(12).joinToString(if (all) " AND " else " OR ") { word ->
            "(" + (listOf("\"$word\"*") + near.near(word).take(20).map { "\"$it\"" }).joinToString(" OR ") + ")"
        }
    }
}
