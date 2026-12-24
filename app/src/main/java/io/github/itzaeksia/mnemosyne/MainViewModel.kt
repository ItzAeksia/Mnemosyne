package io.github.itzaeksia.mnemosyne

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.itzaeksia.mnemosyne.core.NearWords
import io.github.itzaeksia.mnemosyne.data.Album
import io.github.itzaeksia.mnemosyne.data.Index
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.scan.Jobs
import io.github.itzaeksia.mnemosyne.scan.ScanService
import io.github.itzaeksia.mnemosyne.scan.isCharging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Data { LOADING, READY, UNREADABLE }

sealed interface Screen {
    data object Welcome : Screen
    data object Home : Screen
    /** One of [pics], opened from the newest pictures or from a search. */
    data class Viewer(val pics: List<Pic>, val at: Int) : Screen
    data object SettingsPage : Screen
    data object Look : Screen
    data object Albums : Screen
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MnemosyneApp
    val settings = app.settings.settings
    val scan = app.scanner.state

    var data by mutableStateOf(Data.LOADING)
        private set
    var access by mutableStateOf(app.gallery.access())
        private set
    var charging by mutableStateOf(isCharging(app))
        private set
    var pics by mutableStateOf(emptyList<Pic>())
        private set
    var albums by mutableStateOf(emptyList<Album>())
        private set
    var typed by mutableStateOf("")
        private set
    /** What was found, or null when nothing has been typed. */
    var found by mutableStateOf<List<Pic>?>(null)
        private set

    private val pages = mutableStateListOf(if (settings.value.welcomed) Screen.Home else Screen.Welcome)
    val screen: Screen get() = pages.last()
    val canGoBack get() = pages.size > 1 || typed.isNotEmpty()

    private var looking: Job? = null
    private var near: Pair<Int, NearWords>? = null
    private var refreshing: Job? = null

    init {
        openData()
        // A search on screen picks up pictures as they're read, but not more than once every few seconds.
        viewModelScope.launch {
            scan.map { it.count.read }.distinctUntilChanged().drop(1).collect {
                if (typed.isNotBlank()) look(wait = 0)
                delay(3000)
            }
        }
        viewModelScope.launch { scan.map { it.running }.distinctUntilChanged().drop(1).collect { if (!it && typed.isNotBlank()) look(wait = 0) } }
    }

    fun open(screen: Screen) { pages += screen }

    fun back() {
        if (pages.size > 1) pages.removeAt(pages.lastIndex) else type("")
    }

    fun openData() {
        data = Data.LOADING
        viewModelScope.launch {
            data = if (withContext(Dispatchers.IO) { app.holder.open() } == null) Data.UNREADABLE else Data.READY
            refresh()
        }
    }

    fun startAgain() {
        data = Data.LOADING
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.holder.wipe() }
            near = null
            openData()
        }
    }

    /** Called whenever the app comes to the front, because pictures come and go while it's away. */
    fun refresh() {
        access = app.gallery.access()
        charging = isCharging(app)
        if (data != Data.READY) return
        refreshing?.cancel()
        refreshing = viewModelScope.launch {
            showPics()
            if (!settings.value.welcomed || access == Access.NONE) return@launch
            withContext(Dispatchers.IO) { app.scanner.match() }
            showPics()
            carryOn()
        }
    }

    private suspend fun showPics() {
        val index = app.holder.open() ?: return
        val now = settings.value
        val (all, named) = withContext(Dispatchers.IO) { index.pics(now) to index.albums() }
        pics = all
        albums = named
    }

    /** Reads what's waiting, if that's allowed now. A handful is read at once, because it costs next to nothing. */
    private fun carryOn() {
        val now = settings.value
        val left = scan.value.count.left
        Jobs.plan(app, now, left)
        if (left == 0 || now.paused || scan.value.running) return
        if (left <= A_FEW) viewModelScope.launch(Dispatchers.Default) { app.scanner.scan() }
        else if (!now.chargingOnly || charging) ScanService.start(app)
    }

    /** The person asked for it, so it doesn't wait for the charger. */
    fun scanNow() {
        app.settings.change { it.copy(paused = false) }
        ScanService.start(app)
    }

    fun pause() {
        app.settings.change { it.copy(paused = true) }
        Jobs.plan(app, settings.value, 0)
    }

    fun readAllAgain() = redo { it.startAgain() }
    fun tryFailedAgain() = redo { it.tryFailedAgain() }

    private fun redo(change: (Index) -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.holder.open()?.let { change(it); app.scanner.recount(it) } }
            carryOn()
        }
    }

    fun change(edit: (Settings) -> Settings) {
        val before = settings.value
        app.settings.change(edit)
        val after = settings.value
        if (before.photos != after.photos || before.hiddenAlbums != after.hiddenAlbums || before.chargingOnly != after.chargingOnly) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { app.scanner.recount() }
                showPics()
                if (typed.isNotBlank()) look(wait = 0)
                carryOn()
            }
        }
    }

    fun welcomed() {
        app.settings.change { it.copy(welcomed = true) }
        pages[0] = Screen.Home
        refresh()
    }

    fun type(text: String) {
        typed = text
        if (text.isBlank()) {
            looking?.cancel()
            found = null
        } else look(wait = 120)
    }

    private fun look(wait: Long) {
        val text = typed
        looking?.cancel()
        looking = viewModelScope.launch {
            delay(wait)
            val now = settings.value
            found = withContext(Dispatchers.IO) {
                val index = app.holder.open() ?: return@withContext emptyList()
                // The list of every known word, for forgiving slips, is only made again once more has been read.
                val read = scan.value.count.read
                val words = near?.takeIf { it.first == read }?.second ?: NearWords(index.knownWords()).also { near = read to it }
                index.search(text, words, now)
            }
        }
    }

    private companion object { const val A_FEW = 30 }
}
