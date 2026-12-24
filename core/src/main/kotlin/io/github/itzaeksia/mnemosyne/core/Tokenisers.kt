package io.github.itzaeksia.mnemosyne.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Turns words into the numbers a meaning model was taught with. */
interface Tokeniser {
    fun encode(text: String, length: Int): LongArray
}

/** CLIP's own word pieces. Used by PE-Core, OpenCLIP and TinyCLIP. */
class ClipTokeniser(merges: List<String>) : Tokeniser {
    private val letters: Array<String>
    private val codes = HashMap<String, Int>()
    private val ranks = HashMap<String, Int>()

    init {
        // CLIP writes every byte as a visible letter. Bytes that aren't visible get letters of their own.
        val visible = (33..126) + (161..172) + (174..255)
        val order = visible.toMutableList()
        val map = arrayOfNulls<String>(256)
        visible.forEach { map[it] = it.toChar().toString() }
        var extra = 0
        for (b in 0..255) if (map[b] == null) {
            map[b] = (256 + extra++).toChar().toString()
            order += b
        }
        letters = map.requireNoNulls()
        val pieces = order.map { letters[it] }
        pieces.forEach { codes[it] = codes.size }
        pieces.forEach { codes[it + END] = codes.size }
        merges.forEachIndexed { rank, line ->
            ranks[line] = rank
            codes[line.replace(" ", "")] = 512 + rank
        }
    }

    override fun encode(text: String, length: Int): LongArray {
        val out = mutableListOf(START)
        for (word in WORDS.findAll(text.lowercase().replace(SPACES, " ").trim())) {
            val bytes = word.value.toByteArray(Charsets.UTF_8).map { letters[it.toInt() and 0xFF] }.toMutableList()
            bytes[bytes.size - 1] += END
            while (bytes.size > 1) {
                val at = (0 until bytes.size - 1).minByOrNull { ranks["${bytes[it]} ${bytes[it + 1]}"] ?: Int.MAX_VALUE }!!
                val pair = "${bytes[at]} ${bytes[at + 1]}"
                if (pair !in ranks) break
                bytes[at] = bytes[at] + bytes.removeAt(at + 1)
            }
            bytes.forEach { out += codes.getValue(it) }
        }
        val kept = out.take(length - 1) + FINISH
        return LongArray(length) { kept.getOrElse(it) { 0 }.toLong() }
    }

    companion object {
        private const val END = "</w>"
        const val START = 49_406
        const val FINISH = 49_407
        private val SPACES = Regex("\\s+")
        private val WORDS = Regex("'s|'t|'re|'ve|'m|'ll|'d|\\p{L}+|\\p{N}|[^\\s\\p{L}\\p{N}]+")

        fun fromResources() = ClipTokeniser(ClipTokeniser::class.java.getResourceAsStream("/clip-merges.txt")!!.bufferedReader().readLines().filter { it.isNotEmpty() })
    }
}

/** SigLIP 2's word pieces, read straight from its tokenizer.model file. */
class PieceTokeniser(file: ByteArray) : Tokeniser {
    private val codes = HashMap<String, Int>()
    private val scores: FloatArray

    init {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
        val found = mutableListOf<Float>()
        while (buffer.hasRemaining()) {
            val tag = buffer.number()
            if (tag != 10L) { buffer.skip(tag); continue }
            val end = buffer.number().toInt() + buffer.position()
            var piece = ""
            var score = 0f
            while (buffer.position() < end) when (val inner = buffer.number()) {
                10L -> piece = ByteArray(buffer.number().toInt()).also { buffer.get(it) }.toString(Charsets.UTF_8)
                21L -> score = buffer.float
                else -> buffer.skip(inner)
            }
            codes[piece] = found.size
            found += score
        }
        require(found.size > 1000) { "Not a word piece file" }
        scores = found.toFloatArray()
    }

    override fun encode(text: String, length: Int): LongArray {
        val parts = text.lowercase().replace(' ', '\u2581').codePoints().toArray().map { String(Character.toChars(it)) }.toMutableList()
        while (parts.size > 1) {
            var best = -1
            var score = Float.NEGATIVE_INFINITY
            for (i in 0 until parts.size - 1) {
                val code = codes[parts[i] + parts[i + 1]] ?: continue
                if (scores[code] > score) { score = scores[code]; best = i }
            }
            if (best < 0) break
            parts[best] = parts[best] + parts.removeAt(best + 1)
        }
        val out = parts.flatMap { part -> codes[part]?.let { listOf(it) } ?: part.toByteArray(Charsets.UTF_8).map { codes["<0x%02X>".format(it.toInt() and 0xFF)] ?: UNKNOWN } }
        val kept = out.take(length - 1) + FINISH
        return LongArray(length) { kept.getOrElse(it) { 0 }.toLong() }
    }

    private fun ByteBuffer.number(): Long {
        var value = 0L
        var shift = 0
        while (true) {
            val b = get().toLong()
            value = value or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0L) return value
            shift += 7
        }
    }

    private fun ByteBuffer.skip(tag: Long) {
        when ((tag and 7).toInt()) {
            0 -> number()
            1 -> position(position() + 8)
            2 -> { val size = number().toInt(); position(position() + size) }
            5 -> position(position() + 4)
            else -> throw IllegalArgumentException("Not a word piece file")
        }
    }

    private companion object {
        const val FINISH = 1
        const val UNKNOWN = 3
    }
}
