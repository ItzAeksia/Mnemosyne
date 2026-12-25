package io.github.itzaeksia.mnemosyne.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.Data
import io.github.itzaeksia.mnemosyne.MainViewModel
import io.github.itzaeksia.mnemosyne.Screen
import io.github.itzaeksia.mnemosyne.data.Filter
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.model.ModelStore
import io.github.itzaeksia.mnemosyne.theme.LocalShades
import java.time.LocalDate

/** Everything Android has to be asked for before it shows the app any pictures. */
fun picturePermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
fun Root(model: MainViewModel, settings: Settings, canLock: Boolean, onLock: (Boolean) -> Unit, onLink: (String) -> Unit, onShare: (Uri) -> Unit, onOpenElsewhere: (Uri) -> Unit) {
    val context = LocalContext.current
    val scan by model.scan.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val places = rememberSaveableStateHolder()
    var refused by rememberSaveable { mutableStateOf(false) }
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        refused = answers.values.none { it }
        model.refresh()
        if (!refused && model.screen == Screen.Welcome) step = 2
    }
    val modelFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file -> if (file != null) model.addModel(file) }
    val chooser = @Composable { ModelChooser(model.models, model.adding, model.addingSaid, scan.count, { onLink(ModelStore.link(it)) }, { modelFile.launch(arrayOf("*/*")) }) }
    val hasModel = model.models.any { it.state == ModelState.IN_USE || it.state == ModelState.GETTING_READY }
    // Android stops showing its question after two refusals. Then its settings are the only way in.
    val allow = {
        val mayAsk = !refused || (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(picturePermissions().first()) != false
        if (mayAsk) pictures.launch(picturePermissions())
        else context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
    // The scan runs whether or not its notification may be shown.
    val notes = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.scanNow() }
    val scanNow = { if (Build.VERSION.SDK_INT >= 33) notes.launch(Manifest.permission.POST_NOTIFICATIONS) else model.scanNow() }

    Box(Modifier.fillMaxSize().background(LocalShades.current.bg).displayCutoutPadding()) {
        when (model.data) {
            Data.LOADING -> Unit
            Data.UNREADABLE -> UnreadableScreen(onRetry = model::openData, onStartAgain = model::startAgain)
            Data.READY -> {
                BackHandler(enabled = model.canGoBack || (model.screen == Screen.Welcome && step > 0)) { if (model.screen == Screen.Welcome) step-- else model.back() }
                AnimatedContent(
                    targetState = model.screen,
                    transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 24 }) togetherWith fadeOut(tween(120)) },
                    label = "screen",
                ) { screen ->
                    // Each page keeps its own place, so coming back from a picture doesn't jump to the top.
                    places.SaveableStateProvider(screen::class.java.simpleName) { when (screen) {
                        Screen.Welcome -> WelcomeScreen(step, settings, model.access, refused, canLock, { step = it }, model::change, allow, chooser, hasModel, onLock, model::welcomed)
                        Screen.Home -> HomeScreen(
                            settings, model.access, model.shown, model.filter, remember(model.pics, model.albums) { Choices(Filter.dates(model.pics, LocalDate.now()), model.albums, Filter.apps(model.pics)) }, hasModel, model.typed, model.found, scan, model.charging, remember(model.pics) { LocalDate.now() },
                            onType = model::type,
                            onFilter = model::filter,
                            onModel = { model.open(Screen.Model) },
                            onNoModel = { model.change { it.copy(noModel = true) } },
                            onOpen = { pics, at -> model.open(Screen.Viewer(pics, at)) },
                            onSettings = { model.open(Screen.SettingsPage) },
                            onAllow = { if (model.access == Access.SOME) pictures.launch(picturePermissions()) else allow() },
                            onScan = scanNow,
                            onPause = model::pause,
                        )
                        is Screen.Viewer -> ViewerScreen(screen.pics, screen.at, model::back, onShare, onOpenElsewhere)
                        Screen.SettingsPage -> SettingsScreen(
                            settings, scan.count, model.access, canLock, model::change, onLock, model::back,
                            onLook = { model.open(Screen.Look) },
                            onAlbums = { model.open(Screen.Albums) },
                            model = model.models.firstOrNull { it.state == ModelState.IN_USE }?.let { "${it.kind.name}, in use" } ?: model.models.firstOrNull { it.state == ModelState.GETTING_READY }?.let { "${it.kind.name}, getting ready" } ?: "Off. Choose a model to turn it on.",
                            onModel = { model.open(Screen.Model) },
                            onChoosePictures = { pictures.launch(picturePermissions()) },
                            onReadAgain = model::readAllAgain,
                            onTryAgain = model::tryFailedAgain,
                            onLink = onLink,
                        )
                        Screen.Model -> ModelScreen(chooser, hasModel, model::removeModels, model::back)
                        Screen.Look -> LookScreen(settings, model::change, model::back)
                        Screen.Albums -> AlbumsScreen(model.albums, settings.hiddenAlbums, { hidden -> model.change { it.copy(hiddenAlbums = hidden) } }, model::back)
                    } }
                }
            }
        }
    }
}

@Composable
private fun Middle(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxSize().background(LocalShades.current.bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
) { content() }

@Composable
fun LockedScreen(onUnlock: () -> Unit) = Middle {
    LookingGlass(Modifier.size(150.dp))
    Text("Mnemosyne is locked", color = LocalShades.current.text, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
    BigButton("Unlock", glyph = Glyph.LOCK, onClick = onUnlock)
}

@Composable
fun UnreadableScreen(onRetry: () -> Unit, onStartAgain: () -> Unit) {
    val shades = LocalShades.current
    var asking by remember { mutableStateOf(false) }
    Middle {
        Text("Mnemosyne can't unlock its index", color = shades.text, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text("Your pictures are fine. The key to what was read from them couldn't be opened. Restarting your phone sometimes fixes this.", color = shades.muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        BigButton("Try again", onClick = onRetry)
        QuietButton("Start again", colour = shades.bad) { asking = true }
    }
    if (asking) Ask("Start again?", "Mnemosyne will read all your pictures again, which can take hours. The pictures themselves aren't touched.", "Start again", "Keep it", { asking = false }) {
        asking = false
        onStartAgain()
    }
}
