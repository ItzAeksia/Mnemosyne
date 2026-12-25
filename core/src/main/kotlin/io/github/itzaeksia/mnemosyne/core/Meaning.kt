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
import kotlin.math.min
import kotlin.math.sqrt

enum class Part { PICTURE, WORDS, PIECES }

class ModelFile(val part: Part, val link: String, val sha256: String)

/** A model that puts pictures and words on the same map, so "dog on a beach" lands near pictures of one. */
class ModelKind(
    val id: String,
    val name: String,
    /** What it was made as, for the credits. */
    val made: String,
    /** How wide and tall a picture is squashed to before the model sees it. */
    val size: Int,
    /** How many word pieces it reads. */
    val words: Int,
    /** This copy was shrunk for the processors phones use, and gives poor answers on any other. */
    val armOnly: Boolean,
    /** The least a picture may score to be shown, and the least it may score next to the best one. Measured on 640 labelled pictures. */
    val floor: Float,
    val share: Float,
    val files: List<ModelFile>,
)

object Models {
    /** models.txt lists each file's model, its part, the code that proves it's complete, and where it came from. */
    private val files = Models::class.java.getResourceAsStream("/models.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() }
        .map { it.split(' ') }.groupBy({ it[0] }, { ModelFile(Part.valueOf(it[1]), it[3], it[2]) })

    val small = ModelKind("small", "Small", "PE-Core S16 by Meta", 384, 32, true, 0.22f, 0.74f, files.getValue("small"))
    val standard = ModelKind("standard", "Standard", "SigLIP 2 by Google", 224, 64, false, 0.06f, 0.6f, files.getValue("standard"))
    val all = listOf(small, standard)

    fun named(id: String?) = all.firstOrNull { it.id == id }
}

/** Runs one model. [file] gives the place of each of its files. */
class MeaningModel(private val kind: ModelKind, private val threads: Int = 4, private val file: (Part) -> File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private var pictures: OrtSession? = null
    private var words: OrtSession? = null
    private val tokeniser: Tokeniser by lazy { if (kind.files.any { it.part == Part.PIECES }) PieceTokeniser(file(Part.PIECES).readBytes()) else ClipTokeniser.fromResources() }

    private fun open(part: Part): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(min(threads, Runtime.getRuntime().availableProcessors()))
        // Otherwise it goes by the end of the file's name, and these are kept under names of our own.
        if (kind.files.first { it.part == part }.link.endsWith(".ort")) options.addConfigEntry("session.load_model_format", "ORT")
        env.createSession(file(part).path, options)
    }

    /** Only one half is kept open at a time, because they need a lot of memory. */
    private fun pictureHalf(): OrtSession {
        words?.close(); words = null
        return pictures ?: open(Part.PICTURE).also { pictures = it }
    }

    private fun wordHalf(): OrtSession {
        pictures?.close(); pictures = null
        return words ?: open(Part.WORDS).also { words = it }
    }

    override fun close() {
        pictures?.close(); pictures = null
        words?.close(); words = null
    }

    fun of(picture: Picture): FloatArray = run(pictureHalf(), prepare(picture), null)

    fun of(text: String): FloatArray = run(wordHalf(), null, tokeniser.encode(text, kind.words))

    private fun prepare(picture: Picture): FloatArray {
        val s = kind.size
        val small = picture.shrunk(s, s)
        // Both models were taught with every dot between -1 and 1.
        return FloatArray(3 * s * s) { small[it / (s * s)][it % (s * s)] / 127.5f - 1f }
    }

    private fun run(session: OrtSession, pixels: FloatArray?, tokens: LongArray?): FloatArray {
        val side = kind.size.toLong()
        val (name, node) = session.inputInfo.entries.first()
        val shape = longArrayOf(1, tokens?.size?.toLong() ?: 3, side, side)
        val input = when {
            pixels != null -> OnnxTensor.createTensor(env, FloatBuffer.wrap(pixels), shape)
            (node.info as TensorInfo).type == OnnxJavaType.INT32 -> OnnxTensor.createTensor(env, IntBuffer.wrap(IntArray(tokens!!.size) { tokens[it].toInt() }), shape.copyOf(2))
            else -> OnnxTensor.createTensor(env, LongBuffer.wrap(tokens!!), shape.copyOf(2))
        }
        input.use {
            val wanted = ANSWERS.firstOrNull { it in session.outputNames } ?: throw IllegalStateException("No answer among ${session.outputNames}")
            session.run(mapOf(name to input), setOf(wanted)).use { result ->
                val buffer = (result.get(0) as OnnxTensor).floatBuffer
                val vector = FloatArray(buffer.remaining()).also { buffer.get(it) }
                val length = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
                check(length.isFinite() && length > 0f) { "The model gave no answer" }
                return FloatArray(vector.size) { vector[it] / length }
            }
        }
    }

    private companion object { val ANSWERS = listOf("embedding", "pooler_output") }
}

fun alike(a: FloatArray, b: FloatArray): Float {
    var sum = 0f
    for (i in a.indices) sum += a[i] * b[i]
    return sum
}
