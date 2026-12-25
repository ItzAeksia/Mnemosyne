package io.github.itzaeksia.mnemosyne

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.model.Arrival
import io.github.itzaeksia.mnemosyne.model.Finder
import io.github.itzaeksia.mnemosyne.scan.Outcome
import io.github.itzaeksia.mnemosyne.scan.Scanner
import io.github.itzaeksia.mnemosyne.security.AndroidKeystoreKeyWrapper
import io.github.itzaeksia.mnemosyne.security.DatabaseKeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Model files, good and bad, and real photos found by what they show. The big test only runs where the build brought Standard. */
@RunWith(AndroidJUnit4::class)
class ModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as MnemosyneApp
    private val made = MadeUp(context)
    private val holder = IndexHolder(context, DatabaseKeyStore(File(context.noBackupFilesDir, "model keys"), AndroidKeystoreKeyWrapper("mnemosyne.models")), "model.db").also { it.wipe() }

    @After
    fun tidyUp() {
        made.clear()
        holder.wipe()
        Models.all.forEach(app.models::forget)
        app.settings.change { it.copy(model = null, searching = null) }
    }

    /** From the computer running the emulator, a piece at a time because the model is bigger than the memory. */
    private fun brought(name: String): File? {
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation
        val copy = File(context.cacheDir, name)
        ParcelFileDescriptor.AutoCloseInputStream(shell.executeShellCommand("cat /data/local/tmp/mnemosyne/$name")).use { from -> copy.outputStream().use { from.copyTo(it, 1 shl 18) } }
        return copy.takeIf { it.length() > 0 }
    }

    private fun zip(vararg parts: Pair<String, ByteArray>) = File(context.cacheDir, "made.model").also { file ->
        ZipOutputStream(file.outputStream()).use { zip -> for ((name, bytes) in parts) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }

    private fun bringIn(file: File) = app.models.bringIn(Uri.fromFile(file))

    @Test
    fun wrongFilesAreRefused() {
        assertEquals(Arrival.NotAModel, bringIn(File(context.cacheDir, "note.txt").apply { writeText("Hello") }))
        assertEquals(Arrival.NotAModel, bringIn(File(context.cacheDir, "empty").apply { writeBytes(ByteArray(0)) }))
        assertEquals("Another kind of zip", Arrival.NotAModel, bringIn(zip("photo.jpg" to ByteArray(100))))
        assertEquals("Changed inside", Arrival.Incomplete, bringIn(zip("standard-PICTURE" to ByteArray(5000) { 1 })))
        assertEquals("It can't write anywhere else", Arrival.NotAModel, bringIn(zip("../../escape" to ByteArray(10))))
        val cut = zip("standard-PICTURE" to ByteArray(200_000) { (it * 31).toByte() }).readBytes()
        assertEquals("Cut short", Arrival.Incomplete, bringIn(File(context.cacheDir, "cut.model").apply { writeBytes(cut.copyOf(cut.size / 2)) }))
        if (!app.models.canRun(Models.small)) assertTrue(bringIn(zip("small-PICTURE" to ByteArray(10))) is Arrival.WrongPhone)
        assertTrue(Models.all.none(app.models::has))
    }

    @Test
    fun photosAreFoundByWhatTheyShow() {
        val file = brought("Mnemosyne-Standard.model")
        assumeTrue(file != null)
        val arrival = bringIn(file!!)
        file.delete()
        assertTrue("$arrival", arrival is Arrival.Added)
        app.settings.change { it.copy(model = "standard", searching = "standard", paused = false, photos = true, hiddenAlbums = emptySet()) }

        val photos = listOf("000000039769", "000000000285", "000000000724", "000000000802").associateWith { name ->
            val bitmap = BitmapFactory.decodeFile(brought("$name.jpg")!!.path)
            made.picture("$name.png", "Trip", java.io.ByteArrayOutputStream().also { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
        }
        val note = made.screenshot("Screenshot_20270114_120000_Notes.png", listOf("Remember to feed the bear", "Code 482913"))
        val scanner = Scanner(context, holder, app.gallery, app.settings, app.models)
        assertEquals(Outcome.FINISHED, scanner.scan())
        assertEquals(0, scanner.state.value.count.left)

        val finder = Finder(holder, app.models)
        val settings: Settings = app.settings.settings.value
        val all = holder.open()!!.pics(settings)
        fun find(typed: String): List<Long> {
            val started = System.nanoTime()
            return finder.find(typed, settings, all).map { it.id }.also { Log.i("Mnemosyne", "search with Standard ${(System.nanoTime() - started) / 1_000_000} ms, found ${it.size}") }
        }
        assertEquals(photos.getValue("000000039769"), find("two cats on a sofa").first())
        assertEquals(photos.getValue("000000000724"), find("stop sign").first())
        assertEquals("One by its looks and one by its words", setOf(photos.getValue("000000000285"), note), find("bear").take(2).toSet())
        assertEquals("A number has no looks", listOf(note), find("482913"))
        assertEquals("Filters come first", emptyList<Long>(), finder.find("bear", settings, emptyList()))
        finder.close()
        assertEquals("Opens again by itself", photos.getValue("000000000724"), find("stop sign").first())

        // Everything's been seen, so another scan has nothing to do.
        assertEquals(Outcome.FINISHED, scanner.scan())
    }
}
