package io.github.itzaeksia.mnemosyne

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.scan.Outcome
import io.github.itzaeksia.mnemosyne.scan.Scanner
import io.github.itzaeksia.mnemosyne.security.AndroidKeystoreKeyWrapper
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reads made-up pictures from the emulator's own gallery with the real text reader. */
@RunWith(AndroidJUnit4::class)
class ScanTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as MnemosyneApp
    private val holder = IndexHolder(context, DatabaseKeyStore(File(context.noBackupFilesDir, "scan keys"), AndroidKeystoreKeyWrapper("mnemosyne.scan")), "scan.db").also { it.wipe() }
    private val made = MadeUp(context)
    private val scanner = Scanner(context, holder, app.gallery, app.settings.also { it.change { s -> s.copy(paused = false, photos = true, hiddenAlbums = emptySet(), model = null, searching = null) } }, app.models)

    @After
    fun tidyUp() {
        made.clear()
        holder.wipe()
    }

    private fun search(typed: String) = holder.open()!!.let { it.search(typed, NearWords(it.knownWords()), Settings()).let { w -> w.exact + w.near + w.loose } }

    @Test
    fun stoppingAndCarryingOn() {
        val parcel = made.screenshot("Screenshot_20270114_120000_Chrome.png", listOf("Your parcel arrives Thursday", "Tracking code 482913"))
        val long = made.screenshot("Screenshot_20270114_120100_WhatsApp.png", List(105) { "Message number ${2000 + it}" }, height = 9000)
        val photo = made.screenshot("IMG_1234.png", listOf("Open every day until late", "Fresh bread and coffee", "Please ring the bell"), height = 900, folder = "Trip")
        val broken = made.picture("Screenshot_broken.png", "Screenshots", ByteArray(3000) { 7 })

        // Told to stop straight after the first picture.
        val first = scanner.scan { scanner.state.value.count.read == 0 }
        assertEquals(Outcome.STOPPED, first)
        assertEquals(1, scanner.state.value.count.read)

        assertEquals(Outcome.FINISHED, scanner.scan())
        val count = scanner.state.value.count
        assertEquals("Nothing left waiting", 0, count.left)
        assertTrue("The broken one is given up on, or never listed", count.failed <= 1)
        assertEquals(listOf(parcel), search("482913"))
        assertEquals(listOf(parcel), search("parcell"))
        assertEquals(listOf(long), search("2104"))
        assertEquals(105, holder.open()!!.words(long).lines().size)
        assertEquals(listOf(photo), search("bread"))
        assertEquals("Chrome", holder.open()!!.pics(Settings()).first { it.id == parcel }.app)
        assertEquals(false, holder.open()!!.pics(Settings()).first { it.id == photo }.screenshot)

        made.remove(parcel)
        assertTrue(scanner.match())
        assertEquals("Deleted pictures leave the index", emptyList<Long>(), search("482913"))
        assertTrue(broken > 0)
    }

    @Test
    fun pausingStopsIt() {
        made.screenshot("Screenshot_1.png", listOf("Hello there"))
        app.settings.change { it.copy(paused = true) }
        assertEquals(Outcome.STOPPED, scanner.scan())
        assertEquals(0, scanner.state.value.count.read)
        app.settings.change { it.copy(paused = false) }
        assertEquals(Outcome.FINISHED, scanner.scan())
    }
}
