package io.github.itzaeksia.mnemosyne.scan

import android.content.Context
import android.os.Build
import android.os.PowerManager
import io.github.itzaeksia.mnemosyne.core.MeaningModel
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.core.Packed
import io.github.itzaeksia.mnemosyne.core.Picture
import io.github.itzaeksia.mnemosyne.core.ReaderFiles
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.core.TextReader
import io.github.itzaeksia.mnemosyne.data.Count
import io.github.itzaeksia.mnemosyne.data.Index
import io.github.itzaeksia.mnemosyne.data.IndexHolder
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.data.SettingsStore
import io.github.itzaeksia.mnemosyne.data.Todo
import io.github.itzaeksia.mnemosyne.data.Want
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.gallery.Gallery
import io.github.itzaeksia.mnemosyne.model.ModelStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

data class ScanState(val running: Boolean = false, val count: Count = Count(), val cooling: Boolean = false)

enum class Outcome { FINISHED, STOPPED, BUSY, NOT_ALLOWED }

/**
 * Reads the words in pictures and shows them to the chosen model. It can be stopped, or the whole app closed, at any moment: each
 * picture is saved as it's done, and the next scan carries on from there.
 */
class Scanner(private val context: Context, private val holder: IndexHolder, private val gallery: Gallery, private val settings: SettingsStore, private val models: ModelStore) {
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
        val chosen = settings.settings.value
        val count = index?.count(chosen, models.ready(chosen.model)?.id) ?: return
        now.update { it.copy(count = count) }
    }

    /** What may change while a scan is running, and means starting on a fresh list. */
    private fun Settings.scope() = Triple(photos, hiddenAlbums, model)

    /** Runs until there's nothing left to do, the person pauses it, or [mayRun] says no. Belongs off the main thread. */
    fun scan(mayRun: () -> Boolean = { true }): Outcome {
        if (!busy.compareAndSet(false, true)) return Outcome.BUSY
        val carryOn = { mayRun() && !settings.settings.value.paused }
        val tools = Tools()
        try {
            val index = holder.open() ?: return Outcome.NOT_ALLOWED
            if (!match()) return Outcome.NOT_ALLOWED
            var want = if (models.tight) Want.TEXT else Want.EITHER
            while (true) {
                val chosen = settings.settings.value
                val kind = models.ready(chosen.model)
                val next = index.next(chosen, kind?.id, want, 20)
                if (next.isEmpty()) {
                    if (want == Want.TEXT && kind != null) { want = Want.LOOKS; tools.close(); continue }
                    recount(index)
                    if (kind != null) settle(index, kind)
                    return Outcome.FINISHED
                }
                now.update { it.copy(running = true) }
                for (todo in next) {
                    rest(carryOn)
                    if (!carryOn()) return Outcome.STOPPED
                    if (settings.settings.value.scope() != chosen.scope()) break
                    try {
                        if (!see(tools, index, todo, if (want == Want.TEXT) null else kind, carryOn)) return Outcome.STOPPED
                    } catch (e: Exception) {
                        // It stays counted as a try. After a few, it's listed as one that couldn't be read.
                    } catch (e: OutOfMemoryError) {
                        // The same.
                    }
                    // Exact again after every batch. Counting a large gallery each time would slow it down.
                    if (want != Want.TEXT || kind == null) now.update { it.copy(count = it.count.copy(read = it.count.read + 1, left = maxOf(0, it.count.left - 1))) }
                }
                recount(index)
            }
        } finally {
            tools.close()
            now.update { it.copy(running = false, cooling = false) }
            busy.set(false)
        }
    }

    /** The new model has seen everything, so search moves over to it and the old one can go. */
    private fun settle(index: Index, kind: ModelKind) {
        val searching = settings.settings.value.searching
        if (settings.settings.value.model != kind.id) return
        if (searching != kind.id) settings.change { it.copy(searching = kind.id) }
        for (other in Models.all) if (other != kind && models.has(other)) {
            index.forgetSeen(keep = kind.id)
            models.forget(other)
        }
    }

    /** The reader and the model, opened when they're first needed. */
    private inner class Tools {
        private var reader: TextReader? = null
        private var model: Pair<ModelKind, MeaningModel>? = null

        fun reader(): TextReader = reader ?: run {
            fun asset(name: String) = context.assets.open("reader/$name").use { it.readBytes() }
            TextReader(ReaderFiles(asset("find.onnx"), asset("read.onnx"), asset("letters.txt").toString(Charsets.UTF_8))).also { reader = it }
        }

        fun model(kind: ModelKind): MeaningModel {
            model?.let { (open, running) -> if (open == kind) return running else running.close() }
            model = null
            return models.open(kind).also { model = kind to it }
        }

        fun close() {
            reader?.close(); reader = null
            model?.second?.close(); model = null
        }
    }

    /** Opens a picture once, reads its words if they haven't been, and shows it to the model. False if told to stop part of the way through. */
    private fun see(tools: Tools, index: Index, todo: Todo, kind: ModelKind?, carryOn: () -> Boolean): Boolean {
        val pic = todo.pic
        var whole: Picture? = null
        if (todo.text) {
            index.trying(pic.id)
            val (width, lines) = gallery.forReading(pic.id, pic.screenshot) { width, height, open ->
                width to Slices.read(tools.reader(), width, height, mayBeTurned = !pic.screenshot, stillWanted = carryOn) { slice ->
                    open(slice).also { if (kind != null && !Slices.isTall(width, height)) whole = it }
                }
            }
            if (!carryOn()) { index.notTried(pic.id); return false }
            index.read(pic.id, lines, width)
        }
        if (kind != null) {
            index.tryingToSee(kind.id, pic.id)
            index.saw(kind.id, pic.id, Packed.pack(tools.model(kind).of(whole ?: gallery.forLooking(pic.id))))
        }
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
