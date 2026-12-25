package io.github.itzaeksia.mnemosyne

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.itzaeksia.mnemosyne.theme.MnemosyneTheme
import io.github.itzaeksia.mnemosyne.ui.GalleryPictures
import io.github.itzaeksia.mnemosyne.ui.LocalPictures
import io.github.itzaeksia.mnemosyne.ui.LockedScreen
import io.github.itzaeksia.mnemosyne.ui.Root

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    private var locked by mutableStateOf(true)
    private var asking = false
    /** Asked for once each time it locks. After that there's a button, so cancelling isn't met with the same question. */
    private var offered = false
    private var waiting: ((Boolean) -> Unit)? = null

    private val screenLock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        waiting?.invoke(result.resultCode == RESULT_OK)
        waiting = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        locked = model.settings.value.lock && !stillOpen()
        val pictures = GalleryPictures((application as MnemosyneApp).gallery)
        setContent {
            val settings by model.settings.collectAsState()
            val palette = settings.palette(isSystemInDarkTheme())
            LaunchedEffect(palette.dark) {
                val bars = if (palette.dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(bars, bars)
            }
            LaunchedEffect(settings.hideRecents) { hideFromRecents(settings.hideRecents) }
            MnemosyneTheme(settings, palette) {
                CompositionLocalProvider(LocalPictures provides remember { pictures }) {
                    if (locked) LockedScreen(::unlock) else Root(model, settings, canLock = Lock.possible(this), onLock = ::changeLock, onLink = ::openLink, onShare = ::share, onOpenElsewhere = ::openElsewhere)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (model.settings.value.lock && !locked && !stillOpen()) { locked = true; offered = false }
        if (locked && !offered) { offered = true; unlock() }
        model.refresh()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.left()
    }

    override fun onPause() {
        super.onPause()
        if (!locked) leftAt = SystemClock.elapsedRealtime()
    }

    /** Leaving for a moment, such as to share a picture, doesn't lock it. */
    private fun stillOpen() = leftAt != 0L && SystemClock.elapsedRealtime() - leftAt < GRACE

    private fun unlock() = confirm("Unlock Mnemosyne") { ok -> if (ok) { locked = false; leftAt = SystemClock.elapsedRealtime() } }

    private fun confirm(title: String, done: (Boolean) -> Unit) {
        if (asking) return
        asking = true
        val finished = { ok: Boolean -> asking = false; done(ok) }
        Lock.ask(this, title, older = { waiting = finished; screenLock.launch(it) }, done = finished)
    }

    /** Turning the lock on or off needs the same proof, so nobody else can do it. */
    private fun changeLock(on: Boolean) = confirm(if (on) "Turn the lock on" else "Turn the lock off") { ok ->
        if (ok) {
            leftAt = SystemClock.elapsedRealtime()
            model.change { it.copy(lock = on) }
        }
    }

    private fun hideFromRecents(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hide)
        else if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun go(intent: Intent, otherwise: String) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, otherwise, Toast.LENGTH_LONG).show()
        }
    }

    private fun openLink(link: String) = go(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE), "No browser found to open this")

    private fun openElsewhere(picture: Uri) =
        go(Intent(Intent.ACTION_VIEW).setDataAndType(picture, contentResolver.getType(picture) ?: "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "No gallery app found")

    private fun share(picture: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType(contentResolver.getType(picture) ?: "image/*").putExtra(Intent.EXTRA_STREAM, picture).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, picture)
        go(Intent.createChooser(send, null), "Nothing found to share with")
    }

    private companion object {
        const val GRACE = 60_000L

        /** When the app was last on screen and unlocked. Forgotten when Android closes the app, so it starts locked. */
        var leftAt = 0L
    }
}
