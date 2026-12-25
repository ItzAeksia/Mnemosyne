package io.github.itzaeksia.mnemosyne.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

/** Measures the models on labelled photos, to choose where "nothing close" begins. Prints, never fails. */
class MeasureTest {
    @Test
    fun measure() {
        val folder = File(System.getenv("MEASURE") ?: "none")
        val models = File(System.getenv("MODELS") ?: "none")
        assumeTrue(folder.isDirectory && models.isDirectory)
        val files = File(folder, "truth.tsv").readLines().map { it.split('\t').let { p -> p[0] to p[1].split(',').filter(String::isNotEmpty).toSet() } }
        val names = files.flatMap { it.second }.groupingBy { it }.eachCount()
        for (kind in Models.all) MeaningModel(kind) { File(models, "${kind.id}-$it") }.use { model ->
            val seen = files.map { (name, _) -> val i = ImageIO.read(File(folder, name)); model.of(Picture(i.width, i.height, i.getRGB(0, 0, i.width, i.height, null, 0, i.width))) }
            for (template in listOf("%s", "a photo of %s", "a photo of a %s", "a picture of a %s")) {
                class Hit(val score: Float, val over: Float, val right: Boolean, val logo: Boolean)
                val all = mutableListOf<Hit>()
                val first = mutableListOf<Boolean>(); val logos = mutableListOf<Int>()
                var ap = 0.0
                for (name in names.keys) {
                    val logo = name.startsWith("logo ")
                    val wanted = model.of(template.format(name.removePrefix("logo ")))
                    val scores = seen.map { alike(it, wanted) }
                    val mean = scores.average().toFloat()
                    val spread = kotlin.math.sqrt(scores.sumOf { ((it - mean) * (it - mean)).toDouble() } / scores.size).toFloat()
                    val order = scores.indices.sortedByDescending { scores[it] }
                    if (logo) logos += order.indexOfFirst { name in files[it].second } + 1 else {
                        first += name in files[order[0]].second
                        var got = 0; var sum = 0.0
                        order.forEachIndexed { i, at -> if (name in files[at].second) { got++; sum += got / (i + 1.0) } }
                        ap += sum / got
                    }
                    scores.forEachIndexed { i, s -> all += Hit(s, (s - mean) / spread, name in files[i].second, logo) }
                }
                val things = all.filter { !it.logo }
                println("MEASURE ${kind.id} '${template.replace("%s", "X")}': first ${first.count { it }}/${first.size}, average precision %.3f, logos first ${logos.count { it == 1 }} top10 ${logos.count { it <= 10 }} of ${logos.size}".format(ap / first.size))
                if (template == "%s" || template == "a photo of a %s") for ((label, value) in listOf<Pair<String, (Hit) -> Float>>("score" to { it.score }, "spread" to { it.over })) {
                    val right = things.filter { it.right }.map(value).sorted(); val wrong = things.filter { !it.right }.map(value).sorted()
                    val logoRight = all.filter { it.logo && it.right }.map(value).sorted()
                    println("MEASURE   $label right 10/25/50%%: %.3f %.3f %.3f, wrong 50/90/99/99.9%%: %.3f %.3f %.3f %.3f, logos right 10/50%%: %.3f %.3f".format(right[right.size / 10], right[right.size / 4], right[right.size / 2], wrong[wrong.size / 2], wrong[wrong.size * 9 / 10], wrong[wrong.size * 99 / 100], wrong[wrong.size * 999 / 1000], logoRight.getOrElse(logoRight.size / 10) { 0f }, logoRight.getOrElse(logoRight.size / 2) { 0f }))
                    for (cut in listOf(0.5, 0.6, 0.7, 0.8, 0.9)) {
                        val at = right[((1 - cut) * right.size).toInt()]
                        println("MEASURE     keeping ${(cut * 100).toInt()}%% of right needs $label %.3f, lets in %.2f%% of wrong".format(at, 100.0 * wrong.count { it >= at } / wrong.size).replace("%%", "%"))
                    }
                }
            }
        }
    }
}
