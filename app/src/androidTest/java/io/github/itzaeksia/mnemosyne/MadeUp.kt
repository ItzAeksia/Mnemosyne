package io.github.itzaeksia.mnemosyne

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import io.github.itzaeksia.mnemosyne.ui.picturePermissions
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Puts made-up pictures in the emulator's gallery, and takes them out again. */
class MadeUp(private val context: Context) {
    private val added = mutableListOf<Pair<Uri, File?>>()

    init {
        val wanted = picturePermissions().toMutableList()
        if (Build.VERSION.SDK_INT <= 28) wanted += android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= 33) wanted += android.Manifest.permission.POST_NOTIFICATIONS
        val shell = InstrumentationRegistry.getInstrumentation().uiAutomation
        // Read to the end, so it's done before the test goes on.
        for (each in wanted) ParcelFileDescriptor.AutoCloseInputStream(shell.executeShellCommand("pm grant ${context.packageName} $each")).use { it.readBytes() }
    }

    fun picture(name: String, folder: String, bytes: ByteArray): Long {
        val uri: Uri
        var file: File? = null
        if (Build.VERSION.SDK_INT >= 29) {
            uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/png"); put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/$folder"); put(MediaStore.Images.Media.IS_PENDING, 1)
            })!!
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } else {
            @Suppress("DEPRECATION")
            file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "$folder/$name").apply { parentFile!!.mkdirs(); writeBytes(bytes) }
            val done = CountDownLatch(1)
            var found: Uri? = null
            MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf("image/png")) { _, at -> found = at; done.countDown() }
            check(done.await(20, TimeUnit.SECONDS) && found != null) { "The gallery didn't notice $name" }
            uri = found!!
        }
        added += uri to file
        return uri.lastPathSegment!!.toLong()
    }

    fun screenshot(name: String, lines: List<String>, height: Int = 2340, folder: String = "Screenshots"): Long {
        val bitmap = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.rgb(18, 18, 24)) }
        val ink = Paint().apply { color = Color.WHITE; textSize = 42f; isAntiAlias = true }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 60f, 120f + i * 80, ink) }
        return picture(name, folder, ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray())
    }

    fun remove(id: Long) {
        val (uri, file) = added.first { it.first.lastPathSegment == id.toString() }
        file?.delete()
        context.contentResolver.delete(uri, null, null)
        added.removeAll { it.first == uri }
    }

    fun clear() = added.toList().forEach { remove(it.first.lastPathSegment!!.toLong()) }
}
