package io.github.itzaeksia.mnemosyne

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.data.Album
import io.github.itzaeksia.mnemosyne.data.Filter
import io.github.itzaeksia.mnemosyne.data.Index
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.model.Arrival
import io.github.itzaeksia.mnemosyne.scan.Jobs
import io.github.itzaeksia.mnemosyne.scan.ScanService
import io.github.itzaeksia.mnemosyne.scan.isCharging
import io.github.itzaeksia.mnemosyne.ui.ModelState
import io.github.itzaeksia.mnemosyne.ui.ModelView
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
    data object Model : Screen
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
    var filter by mutableStateOf(Filter())
        private set
    /** [pics] after the filters. */
    var shown by mutableStateOf(emptyList<Pic>())
        private set
    /** How each model stands, for the page where one is chosen. */
    var models by mutableStateOf(emptyList<ModelView>())
        private set
    /** How much of a model has been copied in, or null when none is being. */
    var adding by mutableStateOf<Float?>(null)
        private set
    /** What came of the last file opened. */
    var addingSaid by mutableStateOf<String?>(null)
        private set
    /** What was found, or null when nothing has been typed. */
    var found by mutableStateOf<List<Pic>?>(null)
        private set

    private val pages = mutableStateListOf(if (settings.value.welcomed) Screen.Home else Screen.Welcome)
    val screen: Screen get() = pages.last()
    val canGoBack get() = pages.size > 1 || typed.isNotEmpty() || filter.any

    private var looking: Job? = null
    private var resting: Job? = null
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
        viewModelScope.launch {
            scan.map { it.running }.distinctUntilChanged().drop(1).collect {
                // A model that was getting ready may be ready now.
                if (!it) { models = withContext(Dispatchers.IO) { views() }; if (typed.isNotBlank()) look(wait = 0) }
            }
        }
    }

    fun open(screen: Screen) { pages += screen }

    fun back() {
        if (pages.size > 1) pages.removeAt(pages.lastIndex) else if (typed.isNotEmpty()) type("") else filter(Filter())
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
            withContext(Dispatchers.IO) { app.finder.close() }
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
        shown = withContext(Dispatchers.Default) { filter.keep(all) }
        models = withContext(Dispatchers.IO) { views() }
    }

    private fun views(): List<ModelView> {
        val now = settings.value
        return Models.all.map { kind ->
            ModelView(
                kind, when {
                    !app.models.canRun(kind) -> ModelState.WRONG_PHONE
                    !app.models.has(kind) -> ModelState.MISSING
                    now.model == kind.id && now.searching == kind.id -> ModelState.IN_USE
                    now.model == kind.id -> ModelState.GETTING_READY
                    else -> ModelState.STILL_SEARCHING
                },
            )
        }
    }

    fun filter(new: Filter) {
        filter = new
        viewModelScope.launch {
            shown = withContext(Dispatchers.Default) { new.keep(pics) }
            if (typed.isNotBlank()) look(wait = 0)
        }
    }

    /** Copies in a model the person downloaded, and starts using it. */
    fun addModel(file: Uri) {
        if (adding != null) return
        adding = 0f
        addingSaid = null
        viewModelScope.launch {
            // The old one of the same kind may be open. It mustn't be while its file is replaced.
            val arrival = withContext(Dispatchers.IO) {
                app.finder.close()
                app.models.bringIn(file) { done -> viewModelScope.launch { if (adding != null) adding = done } }
            }
            adding = null
            addingSaid = when (arrival) {
                is Arrival.Added -> {
                    app.settings.change { it.copy(model = arrival.kind.id, searching = if (app.models.ready(it.searching) == null) arrival.kind.id else it.searching, noModel = false) }
                    null
                }
                is Arrival.WrongPhone -> "${arrival.kind.name} can't run on this phone's processor. Try Standard."
                Arrival.NotAModel -> "That isn't one of Mnemosyne's models. Look for the file you just downloaded, ending in .model."
                Arrival.Incomplete -> "That file is damaged, or the download didn't finish. Download it again."
                Arrival.NoRoom -> "There isn't enough free space on your phone."
            }
            withContext(Dispatchers.IO) { app.scanner.recount() }
            showPics()
            carryOn()
        }
    }

    fun removeModels() {
        viewModelScope.launch {
            app.settings.change { it.copy(model = null, searching = null, noModel = true) }
            withContext(Dispatchers.IO) {
                app.finder.close()
                Models.all.forEach(app.models::forget)
                app.holder.open()?.forgetSeen(keep = null)
                app.scanner.recount()
            }
            showPics()
            if (typed.isNotBlank()) look(wait = 0)
        }
    }

    /** The app has left the screen, so its memory is better used by whatever's on it now. */
    fun left() {
        resting?.cancel()
        viewModelScope.launch(Dispatchers.IO) { app.finder.close() }
    }

    /** Reads what's waiting, if that's allowed now. A handful is read at once, because it costs next to nothing. */
    private fun carryOn() {
        val now = settings.value
        val left = scan.value.count.left
        Jobs.plan(app, now, left)
        // Nothing left, but an old model may still need clearing away, which the end of a scan does.
        if (left == 0 && models.any { it.state == ModelState.STILL_SEARCHING }) viewModelScope.launch(Dispatchers.Default) { app.scanner.scan(); showPics() }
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
            val among = shown
            found = withContext(Dispatchers.IO) { app.finder.find(text, now, among) }
        }
        // The model stays open while someone's searching, then gives its memory back.
        resting?.cancel()
        resting = viewModelScope.launch {
            delay(60_000)
            withContext(Dispatchers.IO) { app.finder.close() }
        }
    }

    private companion object { const val A_FEW = 30 }
}
