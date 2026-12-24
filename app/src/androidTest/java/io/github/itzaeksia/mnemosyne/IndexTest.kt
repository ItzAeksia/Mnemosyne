package io.github.itzaeksia.mnemosyne

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.core.Snippet
import io.github.itzaeksia.mnemosyne.data.Found
import io.github.itzaeksia.mnemosyne.data.Index
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.security.AndroidKeystoreKeyWrapper
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/** The real encrypted index, on a real Android system. */
@RunWith(AndroidJUnit4::class)
class IndexTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val keys = File(context.noBackupFilesDir, "test keys")
    private fun holder() = IndexHolder(context, DatabaseKeyStore(keys, AndroidKeystoreKeyWrapper("mnemosyne.test")), "test.db")
    private val holder = holder().also { it.wipe() }
    private val index: Index = holder.open()!!

    @After
    fun tidyUp() = holder.wipe()

    private fun found(id: Long, shot: Boolean = true, album: String = "a", modified: Long = 1, volume: String = "external_primary") =
        Found(id, volume, "$id.png", album, "Album $album", if (shot) "Chrome" else null, shot, id * 1000, modified, 5, 1080, 2340)

    private fun line(text: String) = Snippet(text, 100f, 50f, 180f, 40f, 0.99f)
    private fun search(typed: String, settings: Settings = Settings()) = index.search(typed, NearWords(index.knownWords()), settings).map { it.id }

    @Test
    fun picturesComeAndGo() {
        index.match(listOf(found(1), found(2), found(3, shot = false)))
        assertEquals("Screenshots first, newest first", listOf(2L, 1L, 3L), index.next(Settings(), 10).map { it.id })
        index.read(1, listOf(line("Boarding pass"), line("Gate 14")), 1000)
        index.read(2, listOf(line("Café receipt £5.65")), 1000)
        assertEquals("Boarding pass\nGate 14", index.words(1))
        assertEquals(listOf(0.1f, 0.05f, 0.18f, 0.04f), index.places(1).take(4))
        assertEquals(2, index.count(Settings()).read)

        // Edited: what was read is out of date. Moved: it isn't.
        index.match(listOf(found(1, modified = 2), found(2, album = "b"), found(3, shot = false)))
        assertEquals(emptyList<Long>(), search("boarding"))
        assertEquals(listOf(2L), search("cafe"))
        assertEquals("Album b", index.pics(Settings()).first { it.id == 2L }.album)

        // Deleted: its words go at once.
        index.match(listOf(found(1, modified = 2)))
        assertEquals("", index.words(2))
        assertEquals(1, index.count(Settings()).all)
    }

    @Test
    fun aMemoryCardTakenOutIsRemembered() {
        index.match(listOf(found(1), found(2, volume = "1234-abcd")))
        index.read(2, listOf(line("Holiday plans")), 1000)
        index.match(listOf(found(1))) { it == "1234-abcd" }
        assertEquals("Out of sight", emptyList<Long>(), search("holiday"))
        index.match(listOf(found(1), found(2, volume = "1234-abcd")))
        assertEquals("Back without reading it again", listOf(2L), search("holiday"))
    }

    @Test
    fun hiddenAlbumsAndPhotosAreLeftOut() {
        index.match(listOf(found(1), found(2, album = "bank"), found(3, shot = false)))
        for (id in 1L..3) index.read(id, listOf(line("Total 100")), 1000)
        assertEquals(3, search("total").size)
        assertEquals(listOf(1L), search("total", Settings(photos = false, hiddenAlbums = setOf("bank"))))
        assertEquals(1, index.pics(Settings(photos = false, hiddenAlbums = setOf("bank"))).size)
    }

    @Test
    fun searchForgives() {
        index.match((1L..5).map { found(it) })
        index.read(1, listOf(line("Your receipt from the café")), 1000)
        index.read(2, listOf(line("Recipe for soup")), 1000)
        index.read(3, listOf(line("Passport photo")), 1000)
        assertEquals(listOf(1L), search("reciept"))
        assertEquals(listOf(1L), search("CAFE receipt"))
        assertEquals(listOf(3L), search("passp"))
        index.read(4, listOf(line("Recipt recipt recipt recipt")), 1000)
        assertEquals("As typed comes before a slip away", listOf(1L, 4L), search("receipt"))
        index.read(5, listOf(line("Ticket 7032")), 1000)
        assertEquals("Another number isn't a slip", emptyList<Long>(), search("7033"))
        assertEquals("Any word, when none have them all", setOf(2L, 3L), search("passport soup").toSet())
        for (odd in listOf("\"", "*", "AND", "NOT soup OR", "(", "'; DROP TABLE pics", "🐶", "^", "said:x", "   ")) search(odd)
        assertEquals(5, index.count(Settings()).all)
    }

    @Test
    fun aPictureThatKeepsFailingIsGivenUpOn() {
        index.match(listOf(found(1), found(2)))
        repeat(3) { index.trying(2) }
        assertEquals(listOf(1L), index.next(Settings(), 10).map { it.id })
        assertEquals(1, index.count(Settings()).failed)
        index.tryFailedAgain()
        assertEquals(0, index.count(Settings()).failed)
        index.trying(1); index.notTried(1)
        assertEquals(2, index.count(Settings()).left)
    }

    @Test
    fun itsEncryptedAndKept() {
        index.match(listOf(found(1)))
        index.read(1, listOf(line("Supersecretword")), 1000)
        index.close()
        val files = context.getDatabasePath("test.db").parentFile!!.listFiles()!!.filter { it.name.startsWith("test.db") }
        assertTrue(files.isNotEmpty())
        for (file in files) assertFalse(file.name, "upersecretword" in file.readBytes().toString(Charsets.ISO_8859_1).lowercase())
        val again = holder().open()!!
        assertEquals("Supersecretword", again.words(1))
        again.close()

        // With its key gone, it says so instead of quietly starting again.
        File(keys, DatabaseKeyStore.FILE_NAME).delete()
        assertNull(holder().open())
        holder().wipe()
        assertNotNull(holder().open()?.also { assertEquals(0, it.count(Settings()).all); it.close() })
    }

    @Test
    fun aLargeGalleryIsQuick() {
        val random = Random(3)
        val parts = listOf("ba", "ce", "di", "fo", "gu", "ha", "je", "ki", "lo", "mu", "na", "pe", "ri", "so", "tu", "va", "we", "yo", "za", "ster", "ing", "tion")
        val words = generateSequence { List(random.nextInt(2, 5)) { parts.random(random) }.joinToString("") }.distinct().take(20_000).toList()
        fun word() = words[(words.size * Math.pow(random.nextDouble(), 3.0)).toInt()]
        fun <T> timed(what: String, most: Long, work: () -> T): T {
            val started = System.nanoTime()
            val result = work()
            val took = (System.nanoTime() - started) / 1_000_000
            Log.i("Mnemosyne", "$what $took ms")
            assertTrue("$what took $took ms", took < most)
            return result
        }
        val gallery = (1L..20_000).map { found(it, shot = it % 3 != 0L) }
        timed("first match of 20,000", 30_000) { index.match(gallery) }
        for (id in 1L..20_000) if (id % 3 != 1L) index.read(id, List(6) { line(List(9) { word() }.joinToString(" ")) }, 1000)
        timed("matching again", 5_000) { index.match(gallery) }
        assertEquals(20_000, timed("listing", 3_000) { index.pics(Settings()) }.size)
        timed("counting", 1_000) { index.count(Settings()) }
        val near = timed("getting words ready", 8_000) { NearWords(index.knownWords()) }
        timed("50 searches", 10_000) { repeat(50) { index.search(word() + " " + word(), near, Settings()) } }
    }
}
