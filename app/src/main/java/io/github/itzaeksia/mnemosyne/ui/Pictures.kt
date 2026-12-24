package io.github.itzaeksia.mnemosyne.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.gallery.Gallery
import io.github.itzaeksia.mnemosyne.gallery.piece
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/** Where the screens get their pictures. The tests bring their own. */
interface Pictures {
    fun uri(id: Long): Uri = Uri.EMPTY
    /** A small one that's already in memory. For a screenshot it's only the top, where there's most to recognise. */
    fun ready(id: Long, screenshot: Boolean): Bitmap?
    suspend fun small(id: Long, screenshot: Boolean): Bitmap?
    /** The whole picture, or null if it can't be opened. */
    suspend fun whole(id: Long): Bitmap?
    /** A long screenshot cut into pieces from top to bottom, no wider than [width], or null if it isn't long. */
    suspend fun pieces(id: Long, width: Int): Pieces?
}

/** A long picture: [count] pieces, each [shape] times as wide as it is tall, apart from the last. */
class Pieces(val count: Int, val shape: (Int) -> Float, val open: suspend (Int) -> Bitmap?)

val LocalPictures = staticCompositionLocalOf<Pictures> { error("No pictures") }

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryPictures(private val gallery: Gallery) : Pictures {
    private val kept = object : LruCache<Pair<Long, Boolean>, Bitmap>((Runtime.getRuntime().maxMemory() / 6 / 1024).toInt()) {
        override fun sizeOf(key: Pair<Long, Boolean>, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val small = Dispatchers.IO.limitedParallelism(4)
    private val large = Dispatchers.IO.limitedParallelism(2)

    override fun uri(id: Long) = gallery.uri(id)

    override fun ready(id: Long, screenshot: Boolean): Bitmap? = kept.get(id to screenshot)

    override suspend fun small(id: Long, screenshot: Boolean): Bitmap? = ready(id, screenshot) ?: withContext(small) {
        ((if (screenshot) gallery.top(id, 360) else null) ?: gallery.thumbnail(id, 512))?.also { kept.put(id to screenshot, it) }
    }

    override suspend fun whole(id: Long): Bitmap? = withContext(large) {
        try {
            gallery.open(id, 4096)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    override suspend fun pieces(id: Long, width: Int): Pieces? = withContext(large) {
        try {
            val (w, h) = gallery.size(id)
            if (!Slices.isTall(w, h)) return@withContext null
            val each = w
            val count = (h + each - 1) / each
            var sample = 1
            while (w / (sample * 2) >= width) sample *= 2
            Pieces(count, { i -> w.toFloat() / (minOf(h, (i + 1) * each) - i * each) }) { i ->
                withContext(large) {
                    try {
                        // Opened afresh for each piece, so nothing is left open when the page goes away.
                        val decoder = gallery.pieces(id)
                        try { decoder.piece(i * each, minOf(h, (i + 1) * each), sample) } finally { decoder.recycle() }
                    } catch (e: Exception) {
                        null
                    }
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}
