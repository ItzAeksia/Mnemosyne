package io.github.itzaeksia.mnemosyne.test

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import io.github.itzaeksia.mnemosyne.core.Picture
import io.github.itzaeksia.mnemosyne.core.Slice
import io.github.itzaeksia.mnemosyne.core.Slices
import java.io.IOException
import kotlin.math.max

/** A picture in the phone's gallery. */
class Found(val id: Long, val screenshot: Boolean, val width: Int, val height: Int) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
    val tall get() = Slices.isTall(width, height)
}

class Gallery(private val context: Context) {
    fun all(): List<Found> {
        val columns = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT)
        val found = mutableListOf<Found>()
        context.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, columns, null, null, null)?.use { rows ->
            while (rows.moveToNext()) {
                val place = rows.getString(1).orEmpty() + rows.getString(2).orEmpty()
                if (rows.getInt(3) >= 100 && rows.getInt(4) >= 100) found += Found(rows.getLong(0), place.contains("screenshot", ignoreCase = true), rows.getInt(3), rows.getInt(4))
            }
        }
        return found
    }

    /** A mix from across the whole gallery: up to 10 long screenshots, 110 others and 80 photos, topped up from whichever there are more of. */
    fun mix(size: Int = 200): List<Found> {
        val all = all().shuffled()
        val tall = all.filter { it.screenshot && it.tall }.take(size / 20)
        val shots = all.filter { it.screenshot && !it.tall }.take(size * 11 / 20)
        val photos = all.filter { !it.screenshot }.take(size * 2 / 5)
        val chosen = LinkedHashSet(tall + shots + photos)
        for (extra in all) if (chosen.size >= size) break else chosen += extra
        return chosen.toList()
    }

    /** The whole picture, the right way up, no bigger than [longest] on its longest side. */
    fun open(uri: Uri, longest: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val big = max(info.size.width, info.size.height)
        if (big > longest) decoder.setTargetSize(max(1, info.size.width * longest / big), max(1, info.size.height * longest / big))
    }

    /** Hands over a picture for reading. Tall ones are opened a slice at a time, so they never fill the memory. */
    fun <T> forReading(uri: Uri, screenshot: Boolean, use: (width: Int, height: Int, open: (Slice) -> Picture) -> T): T {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        if (Slices.isTall(size.outWidth, size.outHeight)) {
            val decoder = context.contentResolver.openInputStream(uri)?.use { input ->
                @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(input, false)
            } ?: throw IOException("Can't open the picture")
            try {
                return use(decoder.width, decoder.height) { slice -> decoder.decodeRegion(Rect(0, slice.top, decoder.width, slice.bottom), BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }).toPicture() }
            } finally {
                decoder.recycle()
            }
        }
        val whole = open(uri, if (screenshot) 4000 else 2400).toPicture()
        return use(whole.width, whole.height) { slice -> if (slice.top == 0 && slice.bottom == whole.height) whole else whole.part(slice) }
    }
}

private fun Picture.part(slice: Slice) = Picture(width, slice.bottom - slice.top, pixels.copyOfRange(slice.top * width, slice.bottom * width))

/** Copies out the dots, on white where it's see-through, and lets go of the bitmap. */
fun Bitmap.toPicture(): Picture {
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    if (hasAlpha()) for (i in pixels.indices) {
        val p = pixels[i]
        val a = p ushr 24
        if (a == 255) continue
        fun mix(shift: Int) = ((p shr shift and 0xFF) * a + 255 * (255 - a)) / 255
        pixels[i] = (255 shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
    return Picture(width, height, pixels).also { recycle() }
}

/** Brightness from 0 to 255, from a scattering of dots. */
fun Picture.brightness(): Int {
    var sum = 0L
    var count = 0
    var i = 0
    while (i < pixels.size) {
        val p = pixels[i]
        sum += ((p shr 16 and 0xFF) * 3 + (p shr 8 and 0xFF) * 6 + (p and 0xFF)) / 10
        count++
        i += 997
    }
    return (sum / max(1, count)).toInt()
}
