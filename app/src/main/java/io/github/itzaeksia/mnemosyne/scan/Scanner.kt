package io.github.itzaeksia.mnemosyne.scan

import android.content.Context
import android.os.Build
import android.os.PowerManager
import io.github.itzaeksia.mnemosyne.core.ReaderFiles
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.core.TextReader
import io.github.itzaeksia.mnemosyne.data.Count
import io.github.itzaeksia.mnemosyne.data.Index
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.SettingsStore
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.gallery.Gallery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

data class ScanState(val running: Boolean = false, val count: Count = Count(), val cooling: Boolean = false)

enum class Outcome { FINISHED, STOPPED, BUSY, NOT_ALLOWED }

/**
 * Reads the pictures that haven't been read. It can be stopped, or the whole app closed, at any moment: each
 * picture is saved as it's done, and the next scan carries on from there.
 */
class Scanner(private val context: Context, private val holder: IndexHolder, private val gallery: Gallery, private val settings: SettingsStore) {
    private val busy = AtomicBoolean(false)
    private val matching = Any()
    private val now = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = now

    /** Brings the index in line with the gallery. Quick, even for a large one. */
    fun match(): Boolean = synchronized(matching) {
        val index = holder.open() ?: return false
        // Without permission Android shows an empty gallery, which must not empty the index.
        if (gallery.access() == Access.NONE) return false
        val found = gallery.all() ?: return false
        index.match(found, gallery::mayComeBack)
        recount(index)
        true
    }

    fun recount(index: Index? = holder.open()) {
        val count = index?.count(settings.settings.value) ?: return
        now.update { it.copy(count = count) }
    }

    /** Runs until there's nothing left to read, the person pauses it, or [mayRun] says no. Belongs off the main thread. */
    fun scan(mayRun: () -> Boolean = { true }): Outcome {
        if (!busy.compareAndSet(false, true)) return Outcome.BUSY
        val carryOn = { mayRun() && !settings.settings.value.paused }
        var reader: TextReader? = null
        try {
            val index = holder.open() ?: return Outcome.NOT_ALLOWED
            if (!match()) return Outcome.NOT_ALLOWED
            while (true) {
                val chosen = settings.settings.value
                val next = index.next(chosen, 20)
                if (next.isEmpty()) return Outcome.FINISHED
                now.update { it.copy(running = true) }
                val open = reader ?: openReader().also { reader = it }
                for (pic in next) {
                    rest(carryOn)
                    if (!carryOn()) return Outcome.STOPPED
                    // What to include may have changed since this batch was picked.
                    if (settings.settings.value.let { it.photos != chosen.photos || it.hiddenAlbums != chosen.hiddenAlbums }) break
                    index.trying(pic.id)
                    try {
                        if (!read(open, index, pic, carryOn)) { index.notTried(pic.id); return Outcome.STOPPED }
                    } catch (e: Exception) {
                        // It stays counted as a try. After a few, it's listed as one that couldn't be read.
                    } catch (e: OutOfMemoryError) {
                        // The same.
                    }
                    recount(index)
                }
            }
        } finally {
            reader?.close()
            now.update { it.copy(running = false, cooling = false) }
            busy.set(false)
        }
    }

    private fun openReader(): TextReader {
        fun asset(name: String) = context.assets.open("reader/$name").use { it.readBytes() }
        return TextReader(ReaderFiles(asset("find.onnx"), asset("read.onnx"), asset("letters.txt").toString(Charsets.UTF_8)))
    }

    /** False if it was told to stop part of the way through. */
    private fun read(reader: TextReader, index: Index, pic: Pic, carryOn: () -> Boolean): Boolean {
        val (width, lines) = gallery.forReading(pic.id, pic.screenshot) { width, height, open ->
            width to Slices.read(reader, width, height, mayBeTurned = !pic.screenshot, stillWanted = carryOn, open = open)
        }
        if (!carryOn()) return false
        index.read(pic.id, lines, width)
        return true
    }

    /** Waits for the phone to cool before it gets uncomfortable to hold. */
    private fun rest(carryOn: () -> Boolean) {
        if (Build.VERSION.SDK_INT < 29) return
        val power = context.getSystemService(PowerManager::class.java)
        if (power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) return
        now.update { it.copy(cooling = true) }
        while (carryOn() && power.currentThermalStatus > PowerManager.THERMAL_STATUS_LIGHT) Thread.sleep(3000)
        now.update { it.copy(cooling = false) }
    }
}
