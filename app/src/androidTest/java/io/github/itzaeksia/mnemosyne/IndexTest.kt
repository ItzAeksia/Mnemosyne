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
import io.github.itzaeksia.mnemosyne.data.Want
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
    private fun search(typed: String, settings: Settings = Settings()) = index.search(typed, NearWords(index.knownWords()), settings).let { it.exact + it.near + it.loose }

    @Test
    fun picturesComeAndGo() {
        index.match(listOf(found(1), found(2), found(3, shot = false)))
        assertEquals("Screenshots first, newest first", listOf(2L, 1L, 3L), index.next(Settings(), null, Want.EITHER, 10).map { it.pic.id })
        index.read(1, listOf(line("Boarding pass"), line("Gate 14")), 1000)
        index.read(2, listOf(line("Café receipt £5.65")), 1000)
        assertEquals("Boarding pass\nGate 14", index.words(1))
        assertEquals(listOf(0.1f, 0.05f, 0.18f, 0.04f), index.places(1).take(4))
        assertEquals(2, index.count(Settings(), null).read)

        // Edited: what was read is out of date. Moved: it isn't.
        index.match(listOf(found(1, modified = 2), found(2, album = "b"), found(3, shot = false)))
        assertEquals(emptyList<Long>(), search("boarding"))
        assertEquals(listOf(2L), search("cafe"))
        assertEquals("Album b", index.pics(Settings()).first { it.id == 2L }.album)

        // Deleted: its words go at once.
        index.match(listOf(found(1, modified = 2)))
        assertEquals("", index.words(2))
        assertEquals(1, index.count(Settings(), null).all)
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
        assertEquals(5, index.count(Settings(), null).all)
    }

    @Test
    fun aPictureThatKeepsFailingIsGivenUpOn() {
        index.match(listOf(found(1), found(2)))
        repeat(3) { index.trying(2) }
        assertEquals(listOf(1L), index.next(Settings(), null, Want.EITHER, 10).map { it.pic.id })
        assertEquals(1, index.count(Settings(), null).failed)
        index.tryFailedAgain()
        assertEquals(0, index.count(Settings(), null).failed)
        index.trying(1); index.notTried(1)
        assertEquals(2, index.count(Settings(), null).left)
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
        assertNotNull(holder().open()?.also { assertEquals(0, it.count(Settings(), null).all); it.close() })
    }

    /** The index as 0.1.0-test1 left it on people's phones, opened by this version. */
    @Test
    fun nothingReadIsLostInAnUpdate() {
        holder.wipe()
        val store = DatabaseKeyStore(keys, AndroidKeystoreKeyWrapper("mnemosyne.test"))
        val old = Index.open(context, "test.db", store.getOrCreate(), upTo = 1)
        // Written by hand, because this version's own code already expects the newer index.
        old.raw("INSERT INTO pics(id, volume, name, albumId, album, app, shot, taken, modified, size, width, height, done) VALUES(1, 'external_primary', '1.png', 'a', 'Album a', 'Chrome', 1, 1000, 1, 5, 1080, 2340, 1)")
        old.raw("INSERT INTO said(rowid, t) VALUES(1, 'Boarding pass')")
        old.close()
        val new = holder().open()!!
        new.match(listOf(found(1)))
        assertEquals("Boarding pass", new.words(1))
        assertEquals(1, new.count(Settings(), null).read)
        assertEquals("A model still has it to look at", 1, new.count(Settings(), "small").left)
        new.close()
    }

    @Test
    fun whatAModelSaw() {
        index.match(listOf(found(1), found(2)))
        index.read(1, listOf(line("Hello")), 1000)
        val todo = index.next(Settings(), "small", Want.EITHER, 10)
        assertEquals("Newest first, whether to read or to look at", listOf(2L to true, 1L to false), todo.map { it.pic.id to it.text })
        assertEquals(listOf(1L), index.next(Settings(), "small", Want.LOOKS, 10).map { it.pic.id })
        assertEquals(listOf(2L), index.next(Settings(), "small", Want.TEXT, 10).map { it.pic.id })
        index.tryingToSee("small", 1)
        assertEquals("Not seen until there's an answer", 0, index.seen("small").ids.size)
        index.saw("small", 1, byteArrayOf(1, 2, 3))
        assertEquals(listOf(1L), index.seen("small").ids.toList())
        assertEquals(1, index.count(Settings(), "small").read)
        assertEquals("Each model sees for itself", 0, index.count(Settings(), "standard").read)
        repeat(3) { index.tryingToSee("standard", 1) }
        assertEquals("Given up on after a few tries", 1, index.count(Settings(), "standard").read)
        index.match(listOf(found(2)))
        assertEquals("A deleted picture is forgotten here too", 0, index.seen("small").ids.size)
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
        timed("counting", 1_000) { index.count(Settings(), "small") }
        for (id in 1L..20_000) { index.tryingToSee("small", id); index.saw("small", id, ByteArray(516) { (it * id).toByte() }) }
        timed("counting with a model", 2_000) { index.count(Settings(), "small") }
        timed("next with a model", 2_000) { index.next(Settings(), "small", Want.EITHER, 20) }
        val seen = timed("loading what a model saw", 8_000) { index.seen("small") }
        val wanted = FloatArray(512) { 0.04f }
        timed("comparing looks", 1_500) { seen.packed.maxOf { io.github.itzaeksia.mnemosyne.core.Packed.alike(it, wanted) } }
        val near = timed("getting words ready", 8_000) { NearWords(index.knownWords()) }
        timed("50 searches", 10_000) { repeat(50) { index.search(word() + " " + word(), near, Settings()) } }
    }
}
