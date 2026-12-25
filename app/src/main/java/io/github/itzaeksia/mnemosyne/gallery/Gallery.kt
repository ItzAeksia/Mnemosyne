package io.github.itzaeksia.mnemosyne.gallery

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import io.github.itzaeksia.mnemosyne.core.Names
import io.github.itzaeksia.mnemosyne.core.Picture
import io.github.itzaeksia.mnemosyne.core.Slice
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.data.Found
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.sqrt

enum class Access { NONE, SOME, ALL }

/** Finds and opens the phone's pictures. It only ever reads them. */
class Gallery(private val context: Context) {
    private val pictures: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    fun uri(id: Long): Uri = ContentUris.withAppendedId(pictures, id)

    fun access(): Access {
        fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT < 33 -> if (has(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.ALL else Access.NONE
            has(Manifest.permission.READ_MEDIA_IMAGES) -> Access.ALL
            Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.SOME
            else -> Access.NONE
        }
    }

    /** Every picture the app may see, or null if Android wouldn't say. */
    fun all(): List<Found>? {
        val newer = Build.VERSION.SDK_INT >= 29
        @Suppress("DEPRECATION")
        val place = if (newer) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
        val columns = mutableListOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, place, MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.DATE_MODIFIED, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT,
        )
        if (newer) columns += MediaStore.Images.Media.VOLUME_NAME
        return context.contentResolver.query(pictures, columns.toTypedArray(), null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val name = c.getString(1).orEmpty()
                    val folder = c.getString(2).orEmpty().let { if (newer) it else File(it).parent.orEmpty() }
                    val modified = c.getLong(7)
                    val screenshot = name.startsWith("screenshot", ignoreCase = true) || folder.contains("screenshot", ignoreCase = true)
                    add(
                        Found(
                            id = c.getLong(0), volume = if (newer) c.getString(11).orEmpty() else "", name = name,
                            albumId = c.getString(3).orEmpty(), album = c.getString(4).orEmpty().ifEmpty { "Other" },
                            app = if (screenshot) Names.appOf(name) else null, screenshot = screenshot,
                            taken = c.getLong(5).takeIf { it > 0 } ?: ((c.getLong(6).takeIf { it > 0 } ?: modified) * 1000),
                            modified = modified, size = c.getLong(8), width = c.getInt(9), height = c.getInt(10),
                        ),
                    )
                }
            }
        }
    }

    /** Whether pictures on this storage may only be out of sight, because the memory card is out. */
    fun mayComeBack(volume: String): Boolean =
        Build.VERSION.SDK_INT >= 29 && volume.isNotEmpty() && MediaStore.getExternalVolumeNames(context).none { it.equals(volume, ignoreCase = true) }

    fun thumbnail(id: Long, side: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) context.contentResolver.loadThumbnail(uri(id), Size(side, side), null)
        else @Suppress("DEPRECATION") MediaStore.Images.Thumbnails.getThumbnail(context.contentResolver, id, MediaStore.Images.Thumbnails.MINI_KIND, null)
    } catch (e: Exception) {
        null
    }

    /** The top of a screenshot, sharp at about [width] across. Android's own thumbnail shrinks a tall one to a smudge. */
    fun top(id: Long, width: Int): Bitmap? = try {
        val decoder = pieces(id)
        try {
            var sample = 1
            while (decoder.width / (sample * 2) >= width) sample *= 2
            decoder.piece(0, minOf(decoder.height, (decoder.width * 1.25f).toInt()), sample)
        } finally {
            decoder.recycle()
        }
    } catch (e: Exception) {
        null
    }

    private fun stream(id: Long) = context.contentResolver.openInputStream(uri(id)) ?: throw IOException("Can't open the picture")

    /** The width and height as stored, before any turning. */
    fun size(id: Long): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        stream(id).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Can't tell the picture's size")
        return options.outWidth to options.outHeight
    }

    /** The whole picture, the right way up, with neither side over [longest] and never too big for Android to draw. */
    fun open(id: Long, longest: Int): Bitmap {
        fun scale(w: Int, h: Int): Float = minOf(1f, longest / max(w, h).toFloat(), sqrt(MOST / (w.toFloat() * h)))
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri(id))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = scale(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize(max(1, (info.size.width * scale).toInt()), max(1, (info.size.height * scale).toInt()))
        }
        val (w, h) = size(id)
        val scale = scale(w, h)
        val options = BitmapFactory.Options().apply { inSampleSize = 1; while (inSampleSize * 2 <= 1 / scale) inSampleSize *= 2 }
        val rough = stream(id).use { BitmapFactory.decodeStream(it, null, options) } ?: throw IOException("Can't open this kind of picture")
        val turn = stream(id).use { input ->
            when (ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
        val left = minOf(1f, scale * options.inSampleSize)
        if (turn == 0f && left == 1f) return rough
        return Bitmap.createBitmap(rough, 0, 0, rough.width, rough.height, Matrix().apply { postScale(left, left); postRotate(turn) }, true).also { if (it !== rough) rough.recycle() }
    }

    /** Opens a tall picture so it can be shown or read a piece at a time. */
    fun pieces(id: Long): BitmapRegionDecoder = stream(id).use { input ->
        val decoder: BitmapRegionDecoder? = if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(input) else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(input, false)
        decoder ?: throw IOException("Can't open the picture")
    }

    /** Hands a picture over for reading. Tall ones are opened a slice at a time, so they never fill the memory. */
    fun <T> forReading(id: Long, screenshot: Boolean, use: (width: Int, height: Int, open: (Slice) -> Picture) -> T): T {
        val (w, h) = size(id)
        if (Slices.isTall(w, h)) {
            val decoder = pieces(id)
            try {
                return use(decoder.width, decoder.height) { slice -> decoder.piece(slice.top, slice.bottom).toPicture() }
            } finally {
                decoder.recycle()
            }
        }
        val whole = open(id, if (screenshot) 4000 else 2400).toPicture()
        return use(whole.width, whole.height) { slice ->
            if (slice.top == 0 && slice.bottom == whole.height) whole
            else Picture(whole.width, slice.bottom - slice.top, whole.pixels.copyOfRange(slice.top * whole.width, slice.bottom * whole.width))
        }
    }

    /** A picture for a model to look at. For a long screenshot it's the first screenful, because squashing it all in would leave a blur. */
    fun forLooking(id: Long): Picture {
        val (w, h) = size(id)
        if (!Slices.isTall(w, h)) return open(id, 1000).toPicture()
        val decoder = pieces(id)
        try {
            var sample = 1
            while (decoder.width / (sample * 2) >= 400) sample *= 2
            return decoder.piece(0, minOf(decoder.height, (decoder.width * 2.2f).toInt()), sample).toPicture()
        } finally {
            decoder.recycle()
        }
    }

    private companion object {
        /** Android refuses to draw anything over 100 MB, which is 25 million dots. */
        const val MOST = 20_000_000f
    }
}

fun BitmapRegionDecoder.piece(top: Int, bottom: Int, sample: Int = 1): Bitmap {
    val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inSampleSize = sample }
    val piece: Bitmap? = decodeRegion(Rect(0, top, width, bottom), options)
    return piece ?: throw IOException("Can't open part of the picture")
}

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
