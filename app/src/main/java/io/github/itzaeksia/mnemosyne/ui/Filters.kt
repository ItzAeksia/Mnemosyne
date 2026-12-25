package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.data.Album
import io.github.itzaeksia.mnemosyne.data.Dates
import io.github.itzaeksia.mnemosyne.data.Filter
import io.github.itzaeksia.mnemosyne.theme.LocalShades

/** Everything there is to filter by in this gallery. */
class Choices(val dates: List<Dates>, val albums: List<Album>, val apps: List<String>)

/** One line of filters under the search box, scrolled sideways when they don't fit. */
@Composable
fun FilterRow(filter: Filter, photos: Boolean, choices: Choices, onFilter: (Filter) -> Unit) {
    var asking by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (filter.any) Chip("Clear", false, clear = true) { onFilter(Filter()) }
        if (photos) {
            Chip("Screenshots", filter.screenshots == true) { onFilter(filter.copy(screenshots = if (filter.screenshots == true) null else true)) }
            Chip("Photos", filter.screenshots == false) { onFilter(filter.copy(screenshots = if (filter.screenshots == false) null else false, app = null)) }
        }
        Chip(filter.dates?.label ?: "Date", filter.dates != null, more = true) { asking = "date" }
        if (choices.albums.size > 1) Chip(filter.album?.name ?: "Album", filter.album != null, more = true) { asking = "album" }
        if (choices.apps.isNotEmpty() && filter.screenshots != false) Chip(filter.app ?: "App", filter.app != null, more = true) { asking = "app" }
    }
    when (asking) {
        "date" -> Choose("When was it?", "Any time", choices.dates, { it.label }, filter.dates, { asking = "" }) { onFilter(filter.copy(dates = it)) }
        "album" -> Choose("Which album?", "Any album", choices.albums, { it.name }, choices.albums.firstOrNull { it.id == filter.album?.id }, { asking = "" }) { onFilter(filter.copy(album = it)) }
        "app" -> Choose("Which app was it in?", "Any app", choices.apps, { it }, filter.app, { asking = "" }) { onFilter(filter.copy(app = it)) }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, more: Boolean = false, clear: Boolean = false, onClick: () -> Unit) {
    val shades = LocalShades.current
    val ink = if (on) shades.onAccent else shades.text
    Row(
        Modifier.heightIn(min = 48.dp).padding(vertical = 4.dp).clip(CircleShape).background(if (on) shades.main else shades.surface).border(1.dp, if (on) shades.main else shades.line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (clear) GlyphIcon(Glyph.CLOSE, ink, size = 16.dp)
        Text(text, Modifier.widthIn(max = 180.dp), color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (more) GlyphIcon(Glyph.CHEVRON, ink, Modifier.rotate(90f), size = 14.dp)
    }
}

@Composable
private fun <T : Any> Choose(title: String, any: String, options: List<T>, name: (T) -> String, chosen: T?, onDone: () -> Unit, onChoose: (T?) -> Unit) {
    val shades = LocalShades.current
    AlertDialog(
        onDismissRequest = onDone, containerColor = shades.surface,
        title = { Text(title, color = shades.text, style = MaterialTheme.typography.titleLarge) },
        text = {
            LazyColumn {
                items(listOf<T?>(null) + options) { option ->
                    val on = option == chosen
                    Row(
                        Modifier.fillMaxWidth().clip(TileShape).selectable(on, role = Role.RadioButton) { onChoose(option); onDone() }.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(option?.let(name) ?: any, Modifier.weight(1f), color = if (on) shades.main else shades.text, style = MaterialTheme.typography.bodyLarge)
                        if (on) GlyphIcon(Glyph.CHECK, shades.main, size = 20.dp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Close", color = shades.main) } },
    )
}
