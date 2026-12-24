package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import javax.imageio.ImageIO

/**
 * Each model must match real photos to the right words. Only runs where the build has downloaded them, on an
 * ARM machine: Small and Backup were shrunk for ARM and give poor answers elsewhere.
 */
class MeaningTest {
    private val models = File(System.getenv("MODELS") ?: "none")

    private val photos = mapOf(
        "000000039769" to "two cats asleep on a sofa",
        "000000000285" to "a bear in the grass",
        "000000000724" to "a stop sign by the road",
        "000000000776" to "teddy bears",
        "000000000802" to "a kitchen with a fridge and oven",
        "000000000139" to "a living room with a dining table",
    )

    private fun test(id: String, needed: Int) {
        assumeTrue(models.isDirectory)
        val kind = Models.all.first { it.id == id }
        for (file in kind.files) assertEquals("$id ${file.part}", file.sha256, sha(File(models, "$id-${file.part}")))
        MeaningModel(kind) { File(models, "$id-$it") }.use { model ->
            val seen = photos.keys.map { name ->
                val image = ImageIO.read(File(models, "$name.jpg"))
                val started = System.nanoTime()
                model.of(Picture(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))).also { println("$id picture ${(System.nanoTime() - started) / 1_000_000} ms, ${it.size} numbers") }
            }
            val right = photos.values.withIndex().count { (i, words) ->
                val wanted = model.of(words)
                val scores = seen.map { alike(it, wanted) }
                println("$id \"$words\": ${scores.joinToString { "%.3f".format(it) }}")
                scores.indexOf(scores.max()) == i
            }
            println("$id matched $right of ${photos.size}")
            assertTrue("$id matched only $right", right >= needed)
        }
    }

    private fun sha(file: File) = MessageDigest.getInstance("SHA-256").let { hash ->
        file.inputStream().use { input -> val buffer = ByteArray(1 shl 20); while (true) { val n = input.read(buffer); if (n < 0) break; hash.update(buffer, 0, n) } }
        hash.digest().joinToString("") { "%02x".format(it) }
    }

    @Test fun small() = test("small", 6)
    /** One miss is allowed: "teddy bears" is a near tie between the teddies and the real bear. */
    @Test fun standard() = test("standard", 5)
    @Test fun tiny() = test("tiny", 5)
    @Test fun backup() = test("backup", 6)
}
