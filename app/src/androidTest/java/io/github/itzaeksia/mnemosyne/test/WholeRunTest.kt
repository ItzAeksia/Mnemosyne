package io.github.itzaeksia.mnemosyne.test

import android.app.UiAutomation
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.itzaeksia.mnemosyne.core.Models
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The whole test, start to finish, on made-up screenshots and, where the build brought them, real models and photos. */
@RunWith(AndroidJUnit4::class)
class WholeRunTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val shell: UiAutomation = tools.uiAutomation
    private val added = mutableListOf<Uri>()

    @After
    fun tidyUp() = added.forEach { app.contentResolver.delete(it, null, null) }

    private fun bytes(path: String) = ParcelFileDescriptor.AutoCloseInputStream(shell.executeShellCommand("cat $path")).use { it.readBytes() }

    private fun add(name: String, folder: String, bitmap: Bitmap): Long {
        val uri = app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, folder)
        })!!
        app.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        added += uri
        return uri.lastPathSegment!!.toLong()
    }

    private fun shot(name: String, height: Int, lines: List<String>): Long {
        val bitmap = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(18, 18, 24)) }
        val ink = Paint().apply { color = Color.WHITE; textSize = 42f; isAntiAlias = true }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 60f, 120f + i * 80, ink) }
        return add(name, "Pictures/Screenshots", bitmap)
    }

    private fun photograph(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        Thread.sleep(700)
        File(folder, "$name.png").outputStream().use { shell.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun wait(what: String, seconds: Int, check: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < end) { if (check()) return; Thread.sleep(250) }
        throw AssertionError("Waited too long for: $what")
    }

    private fun views(root: View): List<View> = listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    @Test
    fun everythingWorksOnAPhone() {
        val permission = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
        shell.grantRuntimePermission(app.packageName, permission)

        val parcel = shot("Screenshot_1.png", 2340, listOf("Your parcel arrives Thursday", "Tracking code 482913", "Café receipt £12.99"))
        shot("Screenshot_2.png", 2340, listOf("Boarding gate closes 14:30", "Window seat"))
        val long = shot("Screenshot_3.png", 9000, List(105) { "Message number ${2000 + it}" })
        val photos = listOf("000000039769", "000000000285", "000000000724", "000000000776").mapNotNull { name ->
            val data = bytes("/data/local/tmp/mnemosyne/$name.jpg")
            if (data.isEmpty()) null else name to add("$name.png", "Pictures/Test", BitmapFactory.decodeByteArray(data, 0, data.size))
        }.toMap()

        val engine = Engine(app)
        engine.deleteEverything()
        // Model files, recognised by what's in them.
        for (id in listOf("small", "tiny")) for (file in Models.all.first { it.id == id }.files) {
            val data = bytes("/data/local/tmp/mnemosyne/$id-${file.part}")
            if (data.isEmpty()) continue
            val copy = File(app.cacheDir, "download.bin").apply { writeBytes(data) }
            assertTrue(engine.bringIn(Uri.fromFile(copy)).endsWith("added"))
            copy.delete()
        }
        val junk = File(app.cacheDir, "junk.bin").apply { writeText("not a model") }
        assertTrue(engine.bringIn(Uri.fromFile(junk)).startsWith("Not one"))
        engine.store.choose(engine.gallery.mix())
        engine.store.close()

        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val root = activity.window.decorView
        fun words() = views(root).filterIsInstance<TextView>().map { it.text.toString() }
        fun press(label: String) = tools.runOnMainSync { views(root).filterIsInstance<TextView>().first { it.text.toString() == label && it.isClickable }.performClick() }
        wait("the page", 20) { words().any { it.contains("screenshots and") } }
        photograph("1-top")
        press("Start")
        wait("the run", 900) { words().any { it.startsWith("All read") || it.startsWith("Something went wrong") } }
        assertFalse(words().joinToString("\n"), words().any { it.startsWith("Something went wrong") })

        // Another connection to the same database, to look at what was kept.
        val look = Store(app)
        fun match(query: String) = look.matching(io.github.itzaeksia.mnemosyne.core.NearWords.query(query, io.github.itzaeksia.mnemosyne.core.NearWords(look.knownWords())))
        assertEquals(0.0, look.number("SELECT COUNT(*) FROM pics WHERE failed IS NOT NULL"), 0.0)
        assertEquals(listOf(parcel), match("482913"))
        assertEquals("Accents don't matter", listOf(parcel), match("cafe"))
        assertEquals("A slip is forgiven", listOf(parcel), match("reciept"))
        assertEquals(listOf(long), match("2104"))
        assertEquals("Every line of the long one, once", 105 * 3.0, look.number("SELECT words FROM pics WHERE id = ?", long), 0.0)
        assertEquals(0.0, look.number("SELECT COUNT(*) FROM seen WHERE failed IS NOT NULL"), 0.0)
        look.close()
        val file = app.getDatabasePath("test.db").readBytes()
        assertFalse("Encrypted", file.copyOf(15).toString(Charsets.US_ASCII) == "SQLite format 3")

        // One go through the screen itself.
        val field = views(root).filterIsInstance<EditText>().first()
        val scroll = views(root).filterIsInstance<ScrollView>().first()
        tools.runOnMainSync { field.setText("message parcel boarding"); scroll.scrollTo(0, (field.parent as View).top) }
        photograph("2-find")
        press("I typed words that are in it")
        wait("the go to count", 30) { words().any { it == "1 of 20 done" } }

        if (photos.size == 4) Engine(app).let { e ->
            for ((name, typed) in listOf("000000039769" to "two cats on a sofa", "000000000285" to "a bear", "000000000724" to "a stop sign")) {
                val places = e.find(photos.getValue(name), typed, true)
                Log.i("Mnemosyne", "$typed $places")
                assertEquals("$typed $places", 1, places.getValue("small"))
            }
            Log.i("Mnemosyne", e.results())
            e.store.close()
        }
        tools.runOnMainSync { scroll.fullScroll(View.FOCUS_DOWN) }
        photograph("3-results")
        activity.finish()
    }
}
