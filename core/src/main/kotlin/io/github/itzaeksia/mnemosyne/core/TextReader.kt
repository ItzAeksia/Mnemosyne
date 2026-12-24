package io.github.itzaeksia.mnemosyne.core

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A picture as plain numbers, so the reader works the same on a phone and in tests. Pixels are 0xRRGGBB. */
class Picture(val width: Int, val height: Int, val pixels: IntArray) {
    /** Quarter turns clockwise. */
    fun turned(quarters: Int): Picture {
        var picture = this
        repeat(Math.floorMod(quarters, 4)) {
            val from = picture
            val out = IntArray(from.pixels.size)
            for (y in 0 until from.height) for (x in 0 until from.width) out[x * from.height + (from.height - 1 - y)] = from.pixels[y * from.width + x]
            picture = Picture(from.height, from.width, out)
        }
        return picture
    }

    /** Blends the four pixels around a point, and puts red, green and blue in [into]. */
    fun sample(x: Float, y: Float, into: FloatArray) {
        val cx = x.coerceIn(0f, width - 1f)
        val cy = y.coerceIn(0f, height - 1f)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = min(x0 + 1, width - 1)
        val y1 = min(y0 + 1, height - 1)
        val fx = cx - x0
        val fy = cy - y0
        val a = pixels[y0 * width + x0]
        val b = pixels[y0 * width + x1]
        val c = pixels[y1 * width + x0]
        val d = pixels[y1 * width + x1]
        for (channel in 0..2) {
            val shift = 16 - channel * 8
            val top = (a shr shift and 0xFF) * (1 - fx) + (b shr shift and 0xFF) * fx
            val bottom = (c shr shift and 0xFF) * (1 - fx) + (d shr shift and 0xFF) * fx
            into[channel] = top * (1 - fy) + bottom * fy
        }
    }
}

/** A run of text found on a picture, with its place in dots. */
data class Snippet(val text: String, val centreX: Float, val centreY: Float, val width: Float, val height: Float, val confidence: Float)

/** The files the reader needs: one network that finds lines, one that reads them, and the letters it may use. */
class ReaderFiles(val find: ByteArray, val read: ByteArray, val letters: String)

/**
 * Reads text in a photo with PaddleOCR's networks, entirely on the device.
 *
 * Taken from Plutus and changed for galleries: lines are looked for on a small copy and then read from the
 * full-size picture, which is much quicker for photos and no less accurate.
 *
 * Every line is taken to face the same way. Guessing each line separately flips short prices: "£8.96" is
 * also "96.83" upside down.
 */
class TextReader(files: ReaderFiles) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val find: OrtSession
    private val read: OrtSession

    /** Only Latin letters, digits and signs. The network knows thousands more, which are just wrong answers here. */
    private val codes: IntArray
    private val letters: CharArray

    init {
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
        find = env.createSession(files.find, options)
        read = env.createSession(files.read, options)
        val lines = files.letters.split('\n').filter { it.isNotEmpty() }
        codes = IntArray(lines.size) { lines[it].substringBefore(' ').toInt() }
        letters = CharArray(lines.size) { lines[it].substringAfter(' ')[0] }
    }

    override fun close() {
        find.close()
        read.close()
    }

    /**
     * Reads a picture. [mayBeTurned] is for photos: a screenshot is always the right way up. [stillWanted] lets
     * a long read be given up. Places are always on the picture as it was given, even when it had to be turned.
     */
    fun read(picture: Picture, mayBeTurned: Boolean, stillWanted: () -> Boolean = { true }): List<Snippet> {
        var boxes = findLines(picture)
        if (!mayBeTurned || boxes.isEmpty()) return readAll(picture, boxes, stillWanted)
        var upright = picture
        var back: (Snippet) -> Snippet = { it }
        if (boxes.count { it.height > it.width * 1.5f } > boxes.size * 0.6 && boxes.size >= 4) {
            // Sideways lines are found, but badly, so they're looked for again.
            upright = picture.turned(1)
            boxes = findLines(upright)
            back = { it.copy(centreX = it.centreY, centreY = picture.height - 1 - it.centreX, width = it.height, height = it.width) }
        }
        // A few long lines are enough to tell which way up it is.
        val trust = readAll(upright, boxes.longest(), stillWanted).trust()
        if (trust <= 0.75) {
            val flipped = upright.turned(2)
            // Finding lines is the slow part, and upside down they're in the same places.
            val turned = boxes.map { Tilted(upright.width - 1 - it.x, upright.height - 1 - it.y, it.width, it.height, it.cos, it.sin) }
            if (readAll(flipped, turned.longest(), stillWanted).trust() > trust) {
                return readAll(flipped, turned, stillWanted).map { back(it.copy(centreX = upright.width - 1 - it.centreX, centreY = upright.height - 1 - it.centreY)) }
            }
        }
        return readAll(upright, boxes, stillWanted).map(back)
    }

    private fun List<Tilted>.longest() = sortedByDescending { it.width }.take(8)

    private fun List<Snippet>.trust() = if (isEmpty()) 0.0 else sumOf { (it.confidence * it.text.length).toDouble() } / sumOf { it.text.length }

    private fun readAll(picture: Picture, boxes: List<Tilted>, stillWanted: () -> Boolean): List<Snippet> = boxes.mapNotNull { box ->
        if (!stillWanted()) return emptyList()
        val (text, confidence) = readLine(picture, box) ?: return@mapNotNull null
        Snippet(text, box.x, box.y, box.width, box.height, confidence)
    }

    /** A box that may lean, as a centre, a size and a direction. */
    private class Tilted(val x: Float, val y: Float, val width: Float, val height: Float, val cos: Float, val sin: Float)

    // ---- Finding lines ----

    private fun findLines(picture: Picture): List<Tilted> {
        val scale = SHORT_SIDE / min(picture.width, picture.height).toFloat()
        val w = max(32, (picture.width * scale / 32).roundToInt() * 32)
        val h = max(32, (picture.height * scale / 32).roundToInt() * 32)
        val input = FloatArray(3 * w * h)
        val rgb = FloatArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            picture.sample((x + 0.5f) * picture.width / w - 0.5f, (y + 0.5f) * picture.height / h - 0.5f, rgb)
            // Blue first, which is how the network was taught.
            for (c in 0..2) input[c * w * h + y * w + x] = (rgb[2 - c] / 255f - FIND_MEAN[c]) / FIND_SPREAD[c]
        }
        val heat = FloatArray(w * h)
        run(find, input, longArrayOf(1, 3, h.toLong(), w.toLong())) { it.get(heat) }
        return shapes(heat, w, h).map { box ->
            // Back to the photo's own size. The two scales differ slightly because sizes are rounded to 32.
            val sx = picture.width.toFloat() / w
            val sy = picture.height.toFloat() / h
            val dx = box.cos * box.width * sx
            val dy = box.sin * box.width * sy
            val length = hypot(dx, dy)
            Tilted(box.x * sx, box.y * sy, length, box.height * sy, dx / length, dy / length)
        }
    }

    /** Joins up the bright patches of the network's answer and fits a leaning box round each. */
    private fun shapes(heat: FloatArray, w: Int, h: Int): List<Tilted> {
        val on = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) if (heat[y * w + x] > 0.3f) {
            on[y * w + x] = true
            // Thickened by a pixel, which closes hairline gaps.
            if (x > 0) on[y * w + x - 1] = true
            if (y > 0) on[(y - 1) * w + x] = true
            if (x > 0 && y > 0) on[(y - 1) * w + x - 1] = true
        }
        val found = mutableListOf<Tilted>()
        val queue = IntArray(w * h)
        for (start in on.indices) {
            if (!on[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            on[start] = false
            while (head < tail) {
                val at = queue[head++]
                val cx = at % w
                val cy = at / w
                for (ny in max(0, cy - 1)..min(h - 1, cy + 1)) for (nx in max(0, cx - 1)..min(w - 1, cx + 1)) {
                    val next = ny * w + nx
                    if (on[next]) {
                        on[next] = false
                        queue[tail++] = next
                    }
                }
            }
            // The ends of each row are enough to find the outline.
            val rows = HashMap<Int, IntArray>()
            for (i in 0 until tail) {
                val x = queue[i] % w
                val ends = rows.getOrPut(queue[i] / w) { intArrayOf(x, x) }
                ends[0] = min(ends[0], x)
                ends[1] = max(ends[1], x)
            }
            val box = tightest(hull(rows.flatMap { (y, ends) -> listOf(ends[0] to y, ends[1] to y) }))
            if (min(box.width, box.height) < 3) continue
            if (brightness(heat, w, h, box) < 0.5f) continue
            // The network marks the middle of a line, so the box is grown back to its full size.
            val grow = box.width * box.height * 1.6f / (2 * (box.width + box.height))
            found += Tilted(box.x, box.y, box.width + 2 * grow, box.height + 2 * grow, box.cos, box.sin)
        }
        return found
    }

    private fun hull(points: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
        val sorted = points.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        if (sorted.size < 3) return sorted
        fun half(order: List<Pair<Int, Int>>): List<Pair<Int, Int>> {
            val out = mutableListOf<Pair<Int, Int>>()
            for (p in order) {
                while (out.size >= 2) {
                    val a = out[out.size - 2]
                    val b = out[out.size - 1]
                    if ((b.first - a.first).toLong() * (p.second - a.second) - (b.second - a.second).toLong() * (p.first - a.first) > 0) break
                    out.removeAt(out.size - 1)
                }
                out += p
            }
            return out.dropLast(1)
        }
        return half(sorted) + half(sorted.reversed())
    }

    /** The smallest box round a shape has a side along one of the shape's own edges, so each is tried. */
    private fun tightest(points: List<Pair<Int, Int>>): Tilted {
        var best: Tilted? = null
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val length = hypot((b.first - a.first).toFloat(), (b.second - a.second).toFloat())
            var cos = if (length == 0f) 1f else (b.first - a.first) / length
            var sin = if (length == 0f) 0f else (b.second - a.second) / length
            // Text runs mostly left to right, so the direction is kept within 45 degrees of level.
            if (abs(sin) > abs(cos)) cos = -sin.also { sin = cos }
            if (cos < 0) { cos = -cos; sin = -sin }
            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE
            for ((x, y) in points) {
                val u = x * cos + y * sin
                val v = -x * sin + y * cos
                minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
            }
            val width = maxU - minU
            val height = maxV - minV
            if (best == null || width * height < best.width * best.height) {
                val u = (minU + maxU) / 2
                val v = (minV + maxV) / 2
                best = Tilted(u * cos - v * sin, u * sin + v * cos, width, height, cos, sin)
            }
        }
        return best ?: Tilted(0f, 0f, 0f, 0f, 1f, 0f)
    }

    private fun brightness(heat: FloatArray, w: Int, h: Int, box: Tilted): Float {
        var sum = 0f
        var count = 0
        for (v in 0..box.height.toInt()) for (u in 0..box.width.toInt()) {
            val du = u - box.width / 2
            val dv = v - box.height / 2
            val x = (box.x + du * box.cos - dv * box.sin).roundToInt()
            val y = (box.y + du * box.sin + dv * box.cos).roundToInt()
            if (x in 0 until w && y in 0 until h) {
                sum += heat[y * w + x]
                count++
            }
        }
        return if (count == 0) 0f else sum / count
    }

    // ---- Reading a line ----

    private fun readLine(picture: Picture, box: Tilted): Pair<String, Float>? {
        if (box.height < 4 || box.width < 4) return null
        val used = ceil(LINE * box.width / box.height).toInt().coerceIn(8, 3200)
        val w = max(320, used)
        val input = FloatArray(3 * LINE * w)
        val rgb = FloatArray(3)
        val step = box.height / LINE
        // Big text is averaged on the way down, or thin strokes would fall between the samples.
        val fine = ceil(step / 1.5f).toInt().coerceIn(1, 4)
        for (y in 0 until LINE) for (x in 0 until used) {
            var r = 0f
            var g = 0f
            var b = 0f
            for (j in 0 until fine) for (i in 0 until fine) {
                val du = (x + (i + 0.5f) / fine) * box.width / used - box.width / 2
                val dv = (y + (j + 0.5f) / fine) * step - box.height / 2
                picture.sample(box.x + du * box.cos - dv * box.sin, box.y + du * box.sin + dv * box.cos, rgb)
                r += rgb[0]; g += rgb[1]; b += rgb[2]
            }
            val share = 1f / (fine * fine * 127.5f)
            input[y * w + x] = b * share - 1
            input[LINE * w + y * w + x] = g * share - 1
            input[2 * LINE * w + y * w + x] = r * share - 1
        }
        val text = StringBuilder()
        var sum = 0f
        run(read, input, longArrayOf(1, 3, LINE.toLong(), w.toLong())) { out ->
            val size = out.remaining()
            val classes = CLASSES
            var last = 0
            for (t in 0 until size / classes) {
                var best = -1
                var sureness = out.get(t * classes)
                for (i in codes.indices) {
                    val p = out.get(t * classes + codes[i])
                    if (p > sureness) { sureness = p; best = i }
                }
                val code = if (best < 0) 0 else codes[best]
                // The same letter twice running is one letter, unless there's a blank between.
                if (code != 0 && code != last) {
                    text.append(letters[best])
                    sum += sureness
                }
                last = code
            }
        }
        val line = text.trim().toString()
        if (line.isEmpty()) return null
        val confidence = sum / text.length
        return if (confidence < 0.5f) null else Pair(line, confidence)
    }

    private fun run(session: OrtSession, input: FloatArray, shape: LongArray, use: (FloatBuffer) -> Unit) {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape).use { tensor ->
            session.run(mapOf(session.inputNames.first() to tensor)).use { result -> use((result.get(0) as OnnxTensor).floatBuffer) }
        }
    }

    private companion object {
        const val SHORT_SIDE = 736
        const val LINE = 48
        const val CLASSES = 18_710
        val FIND_MEAN = floatArrayOf(0.5f, 0.5f, 0.5f)
        val FIND_SPREAD = floatArrayOf(0.5f, 0.5f, 0.5f)
    }
}
