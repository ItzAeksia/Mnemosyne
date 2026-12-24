package io.github.itzaeksia.mnemosyne.core

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.File
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class Part { PICTURE, WORDS, BOTH, PIECES }

class ModelFile(val part: Part, val link: String, val sha256: String)

/** A model that puts pictures and words on the same map, so "dog on a beach" lands near pictures of one. */
class ModelKind(
    val id: String,
    val name: String,
    val size: Int,
    /** Cuts out the middle square. Otherwise the whole picture is squashed into one. */
    val crop: Boolean,
    val mean: FloatArray,
    val spread: FloatArray,
    val words: Int,
    val files: List<ModelFile>,
)

object Models {
    private val HALF = floatArrayOf(0.5f, 0.5f, 0.5f)
    private val CLIP_MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
    private val CLIP_SPREAD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

    /** models.txt lists each file's model, its part, the code that proves it's complete, and where to get it. */
    private val files = Models::class.java.getResourceAsStream("/models.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        .map { it.split(' ') }.groupBy({ it[0] }, { ModelFile(Part.valueOf(it[1]), it[3], it[2]) })

    val all = listOf(
        ModelKind("small", "Small (PE-Core S16)", 384, false, HALF, HALF, 32, files.getValue("small")),
        ModelKind("standard", "Standard (SigLIP 2)", 224, false, HALF, HALF, 64, files.getValue("standard")),
        ModelKind("tiny", "Tiny (TinyCLIP)", 224, true, CLIP_MEAN, CLIP_SPREAD, 77, files.getValue("tiny")),
        ModelKind("backup", "Backup (OpenCLIP)", 224, true, CLIP_MEAN, CLIP_SPREAD, 77, files.getValue("backup")),
    )
}

/** Runs one model. [file] gives the place of each of its files. */
class MeaningModel(private val kind: ModelKind, private val file: (Part) -> File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val together = kind.files.any { it.part == Part.BOTH }
    private var pictures: OrtSession? = null
    private var words: OrtSession? = null
    private val tokeniser: Tokeniser by lazy { if (kind.files.any { it.part == Part.PIECES }) PieceTokeniser(file(Part.PIECES).readBytes()) else ClipTokeniser.fromResources() }

    private fun open(part: Part): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
        // Otherwise it goes by the end of the file's name, and these are kept under names of our own.
        if (kind.files.first { it.part == part }.link.endsWith(".ort")) options.addConfigEntry("session.load_model_format", "ORT")
        env.createSession(file(part).path, options)
    }

    /** Only one half is kept open at a time, because the bigger models need a lot of memory. */
    private fun pictureHalf(): OrtSession {
        if (together) return pictures ?: open(Part.BOTH).also { pictures = it }
        words?.close(); words = null
        return pictures ?: open(Part.PICTURE).also { pictures = it }
    }

    private fun wordHalf(): OrtSession {
        if (together) return pictureHalf()
        pictures?.close(); pictures = null
        return words ?: open(Part.WORDS).also { words = it }
    }

    override fun close() {
        pictures?.close(); pictures = null
        words?.close(); words = null
    }

    fun of(picture: Picture): FloatArray = run(pictureHalf(), prepare(picture), tokensOf("a photo"), PICTURE_ANSWERS)

    fun of(text: String): FloatArray = run(wordHalf(), FloatArray(if (together) 3 * kind.size * kind.size else 0), tokensOf(text), WORD_ANSWERS)

    fun tokensOf(text: String) = tokeniser.encode(text, kind.words)

    private fun prepare(picture: Picture): FloatArray {
        val s = kind.size
        val scale = s / min(picture.width, picture.height).toFloat()
        val w = if (kind.crop) max(s, (picture.width * scale).roundToInt()) else s
        val h = if (kind.crop) max(s, (picture.height * scale).roundToInt()) else s
        val small = picture.shrunk(w, h)
        val left = (w - s) / 2
        val top = (h - s) / 2
        val out = FloatArray(3 * s * s)
        for (c in 0..2) for (y in 0 until s) for (x in 0 until s) {
            out[(c * s + y) * s + x] = (small[c][(y + top) * w + x + left] / 255f - kind.mean[c]) / kind.spread[c]
        }
        return out
    }

    private fun run(session: OrtSession, pixels: FloatArray, tokens: LongArray, answers: List<String>): FloatArray {
        val made = mutableListOf<OnnxTensor>()
        try {
            val inputs = session.inputInfo.mapValues { (name, node) ->
                when {
                    name.contains("pixel") || name.contains("image") -> OnnxTensor.createTensor(env, FloatBuffer.wrap(pixels), longArrayOf(1, 3, kind.size.toLong(), kind.size.toLong()))
                    else -> {
                        val finish = tokens.indexOfFirst { it == ClipTokeniser.FINISH.toLong() }
                        val numbers = if (name.contains("mask")) LongArray(tokens.size) { if (finish < 0 || it <= finish) 1 else 0 } else tokens
                        val shape = longArrayOf(1, tokens.size.toLong())
                        if ((node.info as TensorInfo).type == OnnxJavaType.INT32) OnnxTensor.createTensor(env, IntBuffer.wrap(IntArray(numbers.size) { numbers[it].toInt() }), shape)
                        else OnnxTensor.createTensor(env, LongBuffer.wrap(numbers), shape)
                    }
                }.also { made += it }
            }
            val wanted = answers.firstOrNull { it in session.outputNames } ?: throw IllegalStateException("No answer among ${session.outputNames}")
            session.run(inputs, setOf(wanted)).use { result ->
                val buffer = (result.get(0) as OnnxTensor).floatBuffer
                val vector = FloatArray(buffer.remaining()).also { buffer.get(it) }
                val length = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
                check(length.isFinite() && length > 0f) { "The model gave no answer" }
                return FloatArray(vector.size) { vector[it] / length }
            }
        } finally {
            made.forEach { it.close() }
        }
    }

    private companion object {
        val PICTURE_ANSWERS = listOf("embedding", "image_embeds", "pooler_output")
        val WORD_ANSWERS = listOf("embedding", "text_embeds", "pooler_output")
    }
}

fun alike(a: FloatArray, b: FloatArray): Float {
    var sum = 0f
    for (i in a.indices) sum += a[i] * b[i]
    return sum
}
