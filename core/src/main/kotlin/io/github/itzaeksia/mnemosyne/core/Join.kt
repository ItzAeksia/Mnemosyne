package io.github.itzaeksia.mnemosyne.core

/** Puts what was found by its words and what was found by its looks into one list. */
object Join {
    /**
     * Each list is best first. A place near the top of any list counts for a lot, and a picture in more than one
     * gets both, so a photo of a passport with "passport" printed on it comes before anything that's only one of them.
     */
    fun mix(exact: List<Long>, near: List<Long>, loose: List<Long>, looks: List<Long>): List<Long> {
        val scores = LinkedHashMap<Long, Double>()
        fun add(list: List<Long>, worth: Double) = list.forEachIndexed { i, id -> scores[id] = (scores[id] ?: 0.0) + worth / (SOFTEN + i) }
        add(exact, 1.0)
        add(looks, 1.0)
        add(near, 0.6)
        add(loose, 0.3)
        return scores.entries.sortedByDescending { it.value }.map { it.key }
    }

    /** Codes, prices and numbers are only ever words. No picture looks like "482913". */
    fun hasLooks(typed: String): Boolean = NearWords.split(typed).any { word -> word.length > 1 && word.none { it.isDigit() } }

    private const val SOFTEN = 6.0
}

/** Shrinks a model's answer to a quarter of the size. What's lost is far too small to change an order. */
object Packed {
    fun pack(vector: FloatArray): ByteArray {
        val most = vector.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1e-9f)
        val scale = most / 127f
        val bits = scale.toRawBits()
        return ByteArray(vector.size + 4) { i -> if (i < 4) (bits shr (8 * i)).toByte() else Math.round(vector[i - 4] / scale).toByte() }
    }

    fun alike(packed: ByteArray, vector: FloatArray): Float {
        if (packed.size != vector.size + 4) return -1f
        var bits = 0
        for (i in 0..3) bits = bits or ((packed[i].toInt() and 0xFF) shl (8 * i))
        var sum = 0f
        for (i in vector.indices) sum += packed[i + 4] * vector[i]
        return sum * Float.fromBits(bits)
    }
}
