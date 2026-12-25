package io.github.itzaeksia.mnemosyne.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Red, green and blue, shrunk by blending every dot that falls under each new one, so fine detail doesn't sparkle. */
fun Picture.shrunk(w: Int, h: Int): Array<FloatArray> {
    val across = weights(width, w)
    val down = weights(height, h)
    val used = BooleanArray(height)
    down.forEach { (first, share) -> for (i in share.indices) used[first + i] = true }
    val rows = Array(3) { FloatArray(w * height) }
    for (y in 0 until height) if (used[y]) for (x in 0 until w) {
        val (first, share) = across[x]
        var r = 0f; var g = 0f; var b = 0f
        for (i in share.indices) {
            val p = pixels[y * width + first + i]
            r += (p shr 16 and 0xFF) * share[i]; g += (p shr 8 and 0xFF) * share[i]; b += (p and 0xFF) * share[i]
        }
        rows[0][y * w + x] = r; rows[1][y * w + x] = g; rows[2][y * w + x] = b
    }
    return Array(3) { c ->
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val (first, share) = down[y]
            for (i in share.indices) { val row = (first + i) * w; for (x in 0 until w) out[y * w + x] += rows[c][row + x] * share[i] }
        }
        out
    }
}

private fun weights(from: Int, to: Int): Array<Pair<Int, FloatArray>> {
    val scale = from.toDouble() / to
    val reach = max(1.0, scale)
    return Array(to) { i ->
        val centre = (i + 0.5) * scale
        val first = max(0, floor(centre - reach).toInt())
        val last = min(from, ceil(centre + reach).toInt())
        val share = FloatArray(last - first) { max(0.0, 1 - abs(first + it + 0.5 - centre) / reach).toFloat() }
        val sum = share.sum()
        first to FloatArray(share.size) { share[it] / sum }
    }
}
