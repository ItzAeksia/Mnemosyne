package io.github.itzaeksia.mnemosyne.test

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.provider.MediaStore
import android.content.ContentUris
import io.github.itzaeksia.mnemosyne.core.MeaningModel
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.core.Part
import io.github.itzaeksia.mnemosyne.core.ReaderFiles
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.core.TextReader
import io.github.itzaeksia.mnemosyne.core.alike
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.random.Random

/** Does the slow work. Everything here belongs off the main thread. */
class Engine(private val context: Context) {
    val store = Store(context)
    val gallery = Gallery(context)
    private val folder = File(context.noBackupFilesDir, "models").apply { mkdirs() }

    @Volatile var stop = false

    // ---- Model files ----

    fun file(kind: ModelKind, part: Part) = File(folder, "${kind.id}-$part")
    fun has(kind: ModelKind) = kind.files.all { file(kind, it.part).exists() }

    /** Copies a file in and works out which one it is from its contents, so its name doesn't matter. */
    fun bringIn(uri: Uri): String {
        val rough = File(folder, "arriving")
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            (context.contentResolver.openInputStream(uri) ?: throw IOException("Can't open the file")).use { input ->
                rough.outputStream().use { out ->
                    val buffer = ByteArray(1 shl 20)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        hash.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            val code = hash.digest().joinToString("") { "%02x".format(it) }
            for (kind in Models.all) for (wanted in kind.files) if (wanted.sha256 == code) {
                if (!rough.renameTo(file(kind, wanted.part))) throw IOException("Can't keep the file")
                return "${kind.name}: ${partName(wanted.part)} added"
            }
            return "Not one of the test files, or the download didn't finish"
        } finally {
            rough.delete()
        }
    }

    fun forget(kind: ModelKind) = kind.files.forEach { file(kind, it.part).delete() }

    // ---- The run ----

    private fun uri(id: Long) = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

    /** Reads every chosen picture, then looks at each with every model that's here. Picks up where it left off. */
    fun run(say: (String, Int, Int) -> Unit) {
        stop = false
        if (store["batteryBefore"] == null) store["batteryBefore"] = battery().first
        val all = store.pics()
        val unread = store.pics("readMs IS NULL AND failed IS NULL")
        if (unread.isNotEmpty()) reader().use { reader ->
            for ((i, pic) in unread.withIndex()) {
                if (stop) return
                say("Reading text", all.size - unread.size + i, all.size)
                rest(say)
                try {
                    readOne(reader, pic)
                } catch (e: Exception) {
                    store.couldNotRead(pic.id, e)
                } catch (e: OutOfMemoryError) {
                    store.couldNotRead(pic.id, e)
                }
                noteMemory()
            }
        }
        for (kind in Models.all.filter { has(it) }) {
            val done = store.rows("SELECT pic FROM seen WHERE model = ?", kind.id) { it.getLong(0) }.toSet()
            val left = all.filter { it.id !in done }
            if (left.isEmpty()) continue
            say("Opening ${kind.name}", 0, 0)
            MeaningModel(kind) { file(kind, it) }.use { model ->
                for ((i, pic) in left.withIndex()) {
                    if (stop) return
                    say(kind.name, all.size - left.size + i, all.size)
                    rest(say)
                    val started = System.nanoTime()
                    try {
                        val picture = gallery.open(uri(pic.id), 1200).toPicture()
                        val opened = System.nanoTime()
                        // Opening is left out, because the real app will already have the picture open for reading.
                        val vector = model.of(picture)
                        store.saw(kind.id, pic.id, vector, (System.nanoTime() - opened) / 1_000_000)
                    } catch (e: Exception) {
                        store.saw(kind.id, pic.id, null, (System.nanoTime() - started) / 1_000_000, e)
                    } catch (e: OutOfMemoryError) {
                        store.saw(kind.id, pic.id, null, 0, e)
                    }
                    noteMemory()
                }
            }
        }
        if (store["batteryAfter"] == null) store["batteryAfter"] = battery().first
        if (store["speed"] == null) {
            say("Testing search on 20,000 made-up pictures", 0, 0)
            store["speed"] = speedTest()
        }
    }

    fun reader(): TextReader {
        fun asset(name: String) = context.assets.open("reader/$name").use { it.readBytes() }
        return TextReader(ReaderFiles(asset("find.onnx"), asset("read.onnx"), asset("letters.txt").toString(Charsets.UTF_8)))
    }

    private fun readOne(reader: TextReader, pic: Row) {
        val started = System.nanoTime()
        var light = 0
        val lines = gallery.forReading(uri(pic.id), pic.screenshot) { width, height, open ->
            Slices.read(reader, width, height, mayBeTurned = !pic.screenshot) { slice -> open(slice).also { if (slice.top == 0) light = it.brightness() } }
        }
        val letters = lines.sumOf { it.text.length }
        val trust = if (letters == 0) 0.0 else lines.sumOf { it.confidence.toDouble() * it.text.length } / letters
        store.read(pic.id, lines.joinToString("\n") { it.text }, light < 80, (System.nanoTime() - started) / 1_000_000, lines.size, trust)
    }

    // ---- Heat, battery and memory ----

    private val power = context.getSystemService(PowerManager::class.java)

    /** Level and temperature in tenths of a degree. */
    private fun battery(): Pair<Int, Int> {
        val now = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0 to 0
        return now.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) to now.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
    }

    /** Waits for the phone to cool before it gets uncomfortable, and keeps count. */
    private fun rest(say: (String, Int, Int) -> Unit) {
        most("hottest", battery().second)
        most("heatStatus", power.currentThermalStatus)
        if (power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) return
        val started = System.currentTimeMillis()
        while (!stop && power.currentThermalStatus > PowerManager.THERMAL_STATUS_LIGHT) {
            say("Letting the phone cool down", 0, 0)
            Thread.sleep(5000)
        }
        store["cooling"] = (store["cooling"]?.toLong() ?: 0) + (System.currentTimeMillis() - started) / 1000
    }

    private var turn = 0
    private fun noteMemory() { if (turn++ % 5 == 0) most("memory", (Debug.getPss() / 1024).toInt()) }

    private fun most(fact: String, value: Int) { if (value > (store[fact]?.toInt() ?: -1)) store[fact] = value }

    // ---- Finding a known picture ----

    /** Where [pic] comes for each way of searching. 0 means it wasn't found. */
    fun find(pic: Long, typed: String, shows: Boolean): Map<String, Int> {
        val places = linkedMapOf<String, Int>()
        if (!shows) {
            places["text"] = store.matching(NearWords.query(typed, NearWords(store.knownWords()))).indexOf(pic) + 1
        } else for (kind in Models.all.filter { has(it) }) {
            val vectors = store.vectors(kind.id)
            if (vectors.none { it.first == pic }) continue
            val started = System.nanoTime()
            val wanted = MeaningModel(kind) { file(kind, it) }.use { it.of(typed) }
            most("words-${kind.id}", ((System.nanoTime() - started) / 1_000_000).toInt())
            places[kind.id] = vectors.sortedByDescending { alike(it.second, wanted) }.indexOfFirst { it.first == pic } + 1
        }
        if (places.isNotEmpty()) store.went(pic, shows, places)
        return places
    }

    // ---- Search speed ----

    /** The same encrypted search on a made-up index of 20,000 pictures, thrown away afterwards. */
    fun speedTest(count: Int = 20_000): String {
        context.deleteDatabase(MADE_UP)
        val random = Random(3)
        val parts = listOf("ba", "ce", "di", "fo", "gu", "ha", "je", "ki", "lo", "mu", "na", "pe", "ri", "so", "tu", "va", "we", "yo", "za", "ster", "ing", "tion")
        val words = generateSequence { List(random.nextInt(2, 5)) { parts.random(random) }.joinToString("") }.distinct().take(40_000).toList()
        fun word() = words[(words.size * Math.pow(random.nextDouble(), 3.0)).toInt()]
        val fake = Store(context, MADE_UP)
        try {
            for (start in 0 until count step 500) {
                fake.db.beginTransaction()
                for (i in start until minOf(count, start + 500)) {
                    val text = if (random.nextInt(3) == 0) "" else List(random.nextInt(5, 200)) { word() }.joinToString(" ")
                    fake.db.execSQL("INSERT INTO said(rowid, t) VALUES(?, ?)", arrayOf<Any>(i, text))
                }
                fake.db.setTransactionSuccessful()
                fake.db.endTransaction()
            }
            val started = System.nanoTime()
            val near = NearWords(fake.knownWords())
            val prepared = (System.nanoTime() - started) / 1_000_000
            fun time(query: () -> String): String {
                val took = List(100) { val q = query(); val t = System.nanoTime(); fake.db.rawQuery("SELECT rowid FROM said WHERE said MATCH ? ORDER BY rowid DESC LIMIT 60", arrayOf(q)).use { c -> while (c.moveToNext()) c.getLong(0) }; (System.nanoTime() - t) / 1e6 }.sorted()
                return String.format(Locale.UK, "%.1f ms, slowest 5%% %.1f ms", took[50], took[95])
            }
            var found = 0
            val typo = List(100) {
                val word = generateSequence { word() }.first { it.length >= 5 }
                val at = random.nextInt(word.length)
                val typed = word.removeRange(at, at + 1)
                val t = System.nanoTime()
                val query = NearWords.query(typed, near)
                fake.db.rawQuery("SELECT rowid FROM said WHERE said MATCH ? ORDER BY rowid DESC LIMIT 60", arrayOf(query)).use { c -> while (c.moveToNext()) c.getLong(0) }
                if ("\"$word\"" in query || word.startsWith(typed)) found++
                (System.nanoTime() - t) / 1e6
            }.sorted()
            val vectors = FloatArray(count * 512) { random.nextFloat() }
            val wanted = FloatArray(512) { random.nextFloat() }
            val t = System.nanoTime()
            val scores = FloatArray(count) { i -> var sum = 0f; for (j in 0 until 512) sum += vectors[i * 512 + j] * wanted[j]; sum }
            val compared = (System.nanoTime() - t) / 1e6
            check(scores.size == count)
            return "one word ${time { "\"${word()}\"" }}\nstart of a word ${time { "\"${word().take(4)}\"*" }}\n" +
                String.format(Locale.UK, "missing letter %.1f ms, slowest 5%% %.1f ms, right word %d of 100\n", typo[50], typo[95], found) +
                String.format(Locale.UK, "comparing meanings %.0f ms\ngetting typo search ready %d ms\nopening the database %d ms", compared, prepared, store.openMs)
        } finally {
            fake.close()
            context.deleteDatabase(MADE_UP)
        }
    }

    // ---- Results: numbers only ----

    fun results(): String = buildString {
        fun one(value: Double) = String.format(Locale.UK, "%.1f", value)
        appendLine("Mnemosyne stage 1 results, app ${BuildConfig.VERSION_NAME}")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Runtime.getRuntime().availableProcessors()} cores")
        appendLine("\nREADING TEXT (seconds: middle, slowest 10%; lines and words are averages)")
        val groups = listOf("Screenshots" to "shot = 1 AND tall = 0", "Dark screenshots" to "shot = 1 AND tall = 0 AND dark = 1", "Long screenshots" to "shot = 1 AND tall = 1", "Photos with text" to "shot = 0 AND words > 0", "Photos with none" to "shot = 0 AND words = 0", "Everything" to "1")
        for ((name, where) in groups) {
            val times = store.rows("SELECT readMs FROM pics WHERE readMs IS NOT NULL AND $where ORDER BY readMs") { it.getLong(0) / 1000.0 }
            if (times.isEmpty()) continue
            appendLine("$name: ${times.size}, ${one(times[times.size / 2])} s, ${one(times[times.size * 9 / 10])} s, average ${String.format(Locale.UK, "%.2f", times.average())} s, lines ${one(store.number("SELECT AVG(lines) FROM pics WHERE readMs IS NOT NULL AND $where"))}, words ${one(store.number("SELECT AVG(words) FROM pics WHERE readMs IS NOT NULL AND $where"))}, sure ${one(100 * store.number("SELECT AVG(trust) FROM pics WHERE words > 0 AND $where"))}%")
        }
        val failed = store.rows("SELECT failed, COUNT(*) FROM pics WHERE failed IS NOT NULL GROUP BY failed") { "${it.getString(0)} ${it.getInt(1)}" }
        appendLine("Couldn't read: ${failed.joinToString().ifEmpty { "none" }}")
        appendLine("\nMEANING (milliseconds a picture)")
        for (kind in Models.all) {
            val times = store.rows("SELECT ms FROM seen WHERE model = ? AND failed IS NULL ORDER BY ms", kind.id) { it.getLong(0) }
            val bad = store.rows("SELECT failed, COUNT(*) FROM seen WHERE model = ? AND failed IS NOT NULL GROUP BY failed", kind.id) { "${it.getString(0)} ${it.getInt(1)}" }
            if (times.isEmpty() && bad.isEmpty()) appendLine("${kind.name}: not tested")
            else appendLine("${kind.name}: ${times.size} done, middle ${times.getOrNull(times.size / 2)}, slowest 10% ${times.getOrNull(times.size * 9 / 10)}, failed ${bad.joinToString().ifEmpty { "none" }}, slowest search start ${store["words-${kind.id}"] ?: "-"}")
        }
        appendLine("\nFINDING KNOWN PICTURES (first / top 10 / goes)")
        for ((way, name) in listOf("text" to "Words in it") + Models.all.map { it.id to it.name }) {
            val places = store.rows("SELECT place FROM goes WHERE way = ?", way) { it.getInt(0) }
            if (places.isNotEmpty()) appendLine("$name: ${places.count { it == 1 }} / ${places.count { it in 1..10 }} / ${places.size}, places ${places.joinToString(" ")}")
        }
        appendLine("\nSEARCH ON 20,000 MADE-UP PICTURES, ENCRYPTED")
        appendLine(store["speed"] ?: "not run")
        appendLine("\nPHONE")
        appendLine("Battery ${store["batteryBefore"] ?: "-"}% to ${store["batteryAfter"] ?: "-"}%")
        appendLine("Hottest ${one((store["hottest"]?.toDouble() ?: 0.0) / 10)} C, heat level ${store["heatStatus"] ?: "-"} of 6, waited ${store["cooling"] ?: 0} s to cool")
        append("Most memory ${store["memory"] ?: "-"} MB")
    }

    fun deleteEverything() {
        store.clear()
        folder.listFiles()?.forEach { it.delete() }
    }

    companion object {
        private const val MADE_UP = "made-up.db"
        fun partName(part: Part) = when (part) { Part.PICTURE -> "picture part"; Part.WORDS -> "word part"; Part.BOTH -> "the model"; Part.PIECES -> "word list" }
    }
}
