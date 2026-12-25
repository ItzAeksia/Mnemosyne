package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.BuildConfig
import io.github.itzaeksia.mnemosyne.data.Album
import io.github.itzaeksia.mnemosyne.data.Count
import io.github.itzaeksia.mnemosyne.data.ReadingFont
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.theme.LocalShades

const val SOURCE_CODE = "https://github.com/ItzAeksia/Mnemosyne"

@Composable
fun SettingsScreen(
    settings: Settings,
    count: Count,
    access: Access,
    canLock: Boolean,
    onChange: ((Settings) -> Settings) -> Unit,
    onLock: (Boolean) -> Unit,
    onBack: () -> Unit,
    onLook: () -> Unit,
    onAlbums: () -> Unit,
    model: String,
    onModel: () -> Unit,
    onChoosePictures: () -> Unit,
    onReadAgain: () -> Unit,
    onTryAgain: () -> Unit,
    onLink: (String) -> Unit,
) {
    val shades = LocalShades.current
    var asking by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val themes = if (settings.followPhone) "${settings.night.label} and ${settings.day.label}" else settings.single.label
            SettingRow("Look", "$themes, ${if (settings.font == ReadingFont.PHONE) "phone font" else settings.font.label}", onLook)

            SettingRow("Finding by what a picture shows", model, onModel)

            SectionTitle("Pictures", Modifier.padding(top = 10.dp))
            Switcher(listOf(false to "Screenshots only", true to "Photos too"), settings.photos, Modifier.fillMaxWidth()) { photos -> onChange { it.copy(photos = photos) } }
            SettingRow("Albums", if (settings.hiddenAlbums.isEmpty()) "All of them" else "${settings.hiddenAlbums.size} left out", onAlbums)
            if (access == Access.SOME) SettingRow("Chosen pictures", "Mnemosyne can only see the ones you picked. Change them here.", onChoosePictures)

            SectionTitle("Reading", Modifier.padding(top = 10.dp))
            Card {
                SwitchRow("Wait for the charger", "Reading a whole gallery takes hours. A few new pictures are read when you open the app either way.", settings.chargingOnly) { on -> onChange { it.copy(chargingOnly = on) } }
                Text(
                    "%,d done, %,d waiting".format(count.read, count.left) + if (count.failed > 0) ", %,d couldn't be read".format(count.failed) else "",
                    Modifier.padding(top = 8.dp, bottom = 10.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (count.failed > 0) QuietButton("Try those again", Modifier.fillMaxWidth(), Glyph.REPEAT, onClick = onTryAgain)
                    QuietButton("Read everything again", Modifier.fillMaxWidth(), Glyph.REPEAT) { asking = true }
                }
            }

            SectionTitle("Privacy", Modifier.padding(top = 10.dp))
            Card {
                if (canLock) SwitchRow("Lock Mnemosyne", "Asks for your fingerprint, face or screen lock", settings.lock, onLock)
                else Text("To lock Mnemosyne, first set a screen lock in your phone's settings.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                SwitchRow("Hide in recent apps", if (android.os.Build.VERSION.SDK_INT >= 33) "Shows a blank card instead of your pictures" else "Shows a blank card, and stops screenshots of Mnemosyne", settings.hideRecents) { on -> onChange { it.copy(hideRecents = on) } }
                Text("Everything Mnemosyne reads is encrypted on this phone and left out of backups.", Modifier.padding(top = 8.dp), color = shades.muted, style = MaterialTheme.typography.bodySmall)
            }

            SectionTitle("About", Modifier.padding(top = 10.dp))
            Card {
                Text("Mnemosyne ${BuildConfig.VERSION_NAME}", color = shades.text, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Made by ItzAeksia. Free and open source under the GPL, version 3 or later. No ads, no accounts, and no permission to use the internet, so your pictures stay on this phone.",
                    Modifier.padding(top = 6.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium,
                )
                Text("Text is read by PaddleOCR, run with ONNX Runtime. The index is encrypted by SQLCipher. The models are PE-Core by Meta and SigLIP 2 by Google.", Modifier.padding(top = 6.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.padding(top = 4.dp).clip(TileShape).clickable { onLink(SOURCE_CODE) }.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    Text("Source code", color = shades.link, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    if (asking) Ask("Read everything again?", "Search won't find pictures until they've been read again, which can take hours. Your pictures aren't changed.", "Read again", "Keep it", { asking = false }, danger = false) {
        asking = false
        onReadAgain()
    }
}

@Composable
private fun SettingRow(title: String, about: String, onClick: () -> Unit) {
    val shades = LocalShades.current
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).clickable(role = Role.Button, onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = shades.text, style = MaterialTheme.typography.titleMedium)
            Text(about, color = shades.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        GlyphIcon(Glyph.CHEVRON, shades.muted, size = 20.dp)
    }
}

/** Which albums are searched. One that's left out disappears from the app, not from the phone. */
@Composable
fun AlbumsScreen(albums: List<Album>, hidden: Set<String>, onHidden: (Set<String>) -> Unit, onBack: () -> Unit) {
    val shades = LocalShades.current
    val pictures = LocalPictures.current
    Column(Modifier.fillMaxSize()) {
        TopBar("Albums", onBack)
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { Text("Turn one off to leave it out of Mnemosyne. Its pictures aren't changed.", Modifier.padding(horizontal = 4.dp, vertical = 6.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium) }
            items(albums, key = { it.id }) { album ->
                val on = album.id !in hidden
                Row(
                    Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).toggleable(on, role = Role.Switch) { onHidden(if (it) hidden - album.id else hidden + album.id) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    var cover by remember(album.cover) { mutableStateOf(pictures.ready(album.cover, false)) }
                    LaunchedEffect(album.cover) { if (cover == null) cover = pictures.small(album.cover, false) }
                    Box(Modifier.size(56.dp).clip(TileShape).background(shades.raised), contentAlignment = Alignment.Center) {
                        cover.let { if (it == null) GlyphIcon(Glyph.ALBUM, shades.muted) else Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(album.name, color = shades.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("%,d %s".format(album.count, if (album.count == 1) "picture" else "pictures"), color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(on, onCheckedChange = null)
                }
            }
        }
    }
}
