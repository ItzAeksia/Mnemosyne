package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.core.ModelKind
import io.github.itzaeksia.mnemosyne.core.Models
import io.github.itzaeksia.mnemosyne.data.Count
import io.github.itzaeksia.mnemosyne.theme.LocalShades

/** [STILL_SEARCHING] is the old model, kept until the new one has seen every picture. */
enum class ModelState { MISSING, WRONG_PHONE, GETTING_READY, IN_USE, STILL_SEARCHING }

data class ModelView(val kind: ModelKind, val state: ModelState)

/** Small or Standard. Used on the first launch and from Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelChooser(models: List<ModelView>, adding: Float?, said: String?, count: Count, onDownload: (ModelKind) -> Unit, onOpenFile: () -> Unit) {
    val shades = LocalShades.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((kind, state) in models) {
            val small = kind == Models.small
            val on = state == ModelState.IN_USE || state == ModelState.GETTING_READY
            Column(
                Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).border(if (on) 2.dp else 1.dp, if (on) shades.main else shades.line, CardShape).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(kind.name, color = shades.text, style = MaterialTheme.typography.titleLarge)
                    if (small && state != ModelState.WRONG_PHONE) Text("Recommended", Modifier.clip(CircleShape).background(shades.pop).padding(horizontal = 10.dp, vertical = 3.dp), color = shades.bg, style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    if (small) "The best results in our tests, including logos. Search in English. About 102 MB." else "Bigger. Choose this to search in other languages. About 382 MB.",
                    color = shades.muted, style = MaterialTheme.typography.bodyMedium,
                )
                when (state) {
                    ModelState.MISSING -> QuietButton("Download", Modifier.fillMaxWidth(), Glyph.OPEN) { onDownload(kind) }
                    ModelState.WRONG_PHONE -> Text("This one can't run on your phone's processor.", color = shades.text, style = MaterialTheme.typography.bodyMedium)
                    ModelState.IN_USE -> Text(
                        if (count.left > 0) "In use. %,d pictures left to look at, so results will get better.".format(count.left) else "In use",
                        color = shades.main, style = MaterialTheme.typography.titleSmall,
                    )
                    ModelState.GETTING_READY -> Text("Getting ready. %,d pictures left to look at.".format(count.left), color = shades.main, style = MaterialTheme.typography.titleSmall)
                    ModelState.STILL_SEARCHING -> Text("Still used for searching until the other one is ready. Then it's removed.", color = shades.muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (adding != null) Column(Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Checking the file", color = shades.text, style = MaterialTheme.typography.titleSmall)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(shades.raised).drawBehind { drawRoundRect(shades.bars, size = Size(size.width * adding, size.height)) })
        } else {
            Text(
                if (models.any { it.state == ModelState.IN_USE || it.state == ModelState.GETTING_READY }) "To change model, download the other one and open its file. Every picture is looked at again, and search keeps working while that happens."
                else "When your browser has finished, open the file here. You can delete the download afterwards.",
                Modifier.padding(horizontal = 4.dp), color = shades.muted, style = MaterialTheme.typography.bodyMedium,
            )
            if (said != null) Text(said, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, color = shades.bad, style = MaterialTheme.typography.bodyMedium)
            QuietButton("Open the downloaded file", Modifier.fillMaxWidth(), Glyph.ALBUM, onClick = onOpenFile)
        }
    }
}

@Composable
fun ModelScreen(chooser: @Composable () -> Unit, hasModel: Boolean, onRemove: () -> Unit, onBack: () -> Unit) {
    val shades = LocalShades.current
    var asking by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("What pictures show", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("A model lets you search for \"passport\" or \"dog on a beach\". It runs entirely on this phone.", Modifier.padding(horizontal = 4.dp), color = shades.muted, style = MaterialTheme.typography.bodyLarge)
            chooser()
            if (hasModel) QuietButton("Stop using a model", Modifier.fillMaxWidth(), Glyph.DELETE, colour = shades.bad) { asking = true }
        }
    }
    if (asking) Ask("Stop using a model?", "Only words will be searched. To turn this back on, you'd download the model again and every picture would be looked at again.", "Stop using it", "Keep it", { asking = false }) {
        asking = false
        onRemove()
    }
}
