package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.data.Filter
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.data.Settings
import io.github.itzaeksia.mnemosyne.gallery.Access
import io.github.itzaeksia.mnemosyne.scan.ScanState
import io.github.itzaeksia.mnemosyne.theme.LocalShades
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun dayOf(taken: Long): LocalDate = Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault()).toLocalDate()

private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.UK)
private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

/** Today, Yesterday, This week, then a heading for each month. */
fun heading(day: LocalDate, today: LocalDate): String = when {
    day == today -> "Today"
    day == today.minusDays(1) -> "Yesterday"
    day < today && day > today.minusDays(7) -> "This week"
    else -> day.format(MONTH)
}

/** What a picture is, for people who have the screen read out. */
fun describe(pic: Pic): String = (if (pic.screenshot) "Screenshot" + (pic.app?.let { " of $it" } ?: "") else "Photo") + ", ${dayOf(pic.taken).format(DAY)}"

@Composable
fun HomeScreen(
    settings: Settings,
    access: Access,
    pics: List<Pic>,
    filter: Filter,
    choices: Choices,
    hasModel: Boolean,
    typed: String,
    found: List<Pic>?,
    scan: ScanState,
    charging: Boolean,
    today: LocalDate,
    onType: (String) -> Unit,
    onFilter: (Filter) -> Unit,
    onModel: () -> Unit,
    onNoModel: () -> Unit,
    onOpen: (List<Pic>, Int) -> Unit,
    onSettings: () -> Unit,
    onAllow: () -> Unit,
    onScan: () -> Unit,
    onPause: () -> Unit,
) {
    val shades = LocalShades.current
    val newest = rememberLazyGridState()
    val results = rememberLazyGridState()
    var searched by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(typed) {
        // Only for a new search, not when coming back to one from a picture.
        if (typed != searched) { results.scrollToItem(0); searched = typed }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mnemosyne", Modifier.weight(1f).semantics { heading() }, color = shades.text, style = MaterialTheme.typography.headlineLarge, maxLines = 1)
                RoundButton(Glyph.SETTINGS, "Settings", onClick = onSettings)
            }
            if (access != Access.NONE) SearchBox(typed, onType)
            ScanStrip(settings, scan, charging, onScan, onPause)
            if (access != Access.NONE && !hasModel && !settings.noModel && typed.isEmpty()) ModelCard(onModel, onNoModel)
        }
        if (access != Access.NONE && (pics.isNotEmpty() || filter.any)) FilterRow(filter, settings.photos, choices, onFilter)
        val space = PaddingValues(start = 16.dp, end = 16.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)
        when {
            access == Access.NONE -> EmptyScreen("Mnemosyne can't see your pictures", "Let it see them to search them. They're only ever read on this phone, and it has no internet access.", action = "Allow", glyph = Glyph.PHOTO, onAction = onAllow)
            found != null -> if (found.isEmpty()) {
                EmptyScreen(
                    "Nothing found for \"${typed.trim().take(40)}\"",
                    when {
                        filter.any -> "Only some of your pictures are being searched."
                        scan.count.left > 0 -> "%,d pictures are still waiting to be read, so it may turn up yet.".format(scan.count.left)
                        !hasModel -> "Only words are being searched. Add a model to find pictures by what they show."
                        else -> "Try fewer words, or just the start of one."
                    },
                    action = if (filter.any) "Search them all" else if (!hasModel) "Choose a model" else null,
                    onAction = { if (filter.any) onFilter(Filter()) else onModel() },
                )
            } else Grid(found, results, space, { "result" }, null, "Found ${if (found.size == 500) "500 or more" else "%,d".format(found.size)}") { onOpen(found, it) }
            pics.isEmpty() && filter.any -> EmptyScreen("No pictures like that", "None of your pictures match every filter.", action = "Clear the filters", onAction = { onFilter(Filter()) })
            pics.isEmpty() -> EmptyScreen(
                if (settings.photos) "No pictures yet" else "No screenshots yet",
                if (access == Access.SOME) "You chose which pictures Mnemosyne can see. Add more to search them." else "Take a screenshot or a photo and it'll appear here.",
                action = if (access == Access.SOME) "Choose pictures" else null, glyph = Glyph.PHOTO, onAction = onAllow,
            )
            else -> Grid(pics, newest, space, { "newest" }, { heading(dayOf(it.taken), today) }, null) { onOpen(pics, it) }
        }
    }
}

@Composable
private fun SearchBox(typed: String, onType: (String) -> Unit) {
    val shades = LocalShades.current
    val focus = LocalFocusManager.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(CircleShape).background(shades.surface).border(2.dp, shades.bars, CircleShape).padding(start = 18.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlyphIcon(Glyph.SEARCH, shades.main)
        BasicTextField(
            value = typed,
            onValueChange = onType,
            modifier = Modifier.weight(1f).padding(vertical = 12.dp).semantics { contentDescription = "Search your pictures" },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = shades.text),
            cursorBrush = SolidColor(shades.main),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (typed.isEmpty()) Text("Search your pictures", color = shades.muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    field()
                }
            },
        )
        if (typed.isNotEmpty()) RoundButton(Glyph.CLOSE, "Clear") { onType("") }
    }
}

/** Offered until there's a model or the person says no, because without one only words can be searched. */
@Composable
private fun ModelCard(onModel: () -> Unit, onNoModel: () -> Unit) {
    val shades = LocalShades.current
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).clickable(role = Role.Button, onClick = onModel).padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlyphIcon(Glyph.PHOTO, shades.pop)
        Column(Modifier.weight(1f)) {
            Text("Find pictures by what they show", color = shades.text, style = MaterialTheme.typography.titleSmall)
            Text("Choose a model to download", color = shades.muted, style = MaterialTheme.typography.bodySmall)
        }
        RoundButton(Glyph.CLOSE, "No thanks", onClick = onNoModel)
    }
}

/** How the scan is going. It's only there while there's something left to read. */
@Composable
private fun ScanStrip(settings: Settings, scan: ScanState, charging: Boolean, onScan: () -> Unit, onPause: () -> Unit) {
    val shades = LocalShades.current
    val count = scan.count
    AnimatedVisibility(visible = count.left > 0) {
        val share by animateFloatAsState(if (count.all == 0) 0f else (count.all - count.left) / count.all.toFloat(), label = "scan")
        Row(
            Modifier.fillMaxWidth().clip(CardShape).background(shades.surface).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    when {
                        scan.cooling -> "Letting your phone cool down"
                        scan.running -> "Reading your pictures"
                        settings.paused -> "Paused"
                        settings.chargingOnly && !charging -> "Waiting for your charger"
                        else -> "Ready to read your pictures"
                    },
                    color = shades.text, style = MaterialTheme.typography.titleSmall,
                )
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(shades.raised).drawBehind { drawRoundRect(shades.bars, size = Size(size.width * share, size.height)) })
                Text("%,d of %,d".format(count.all - count.left, count.all), color = shades.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (scan.running) RoundButton(Glyph.PAUSE, "Pause", onClick = onPause)
            else QuietButton(if (settings.paused) "Carry on" else "Scan now", glyph = Glyph.PLAY, onClick = onScan)
        }
    }
}

@Composable
private fun Grid(pics: List<Pic>, state: LazyGridState, space: PaddingValues, kind: () -> String, title: ((Pic) -> String)?, top: String?, onOpen: (Int) -> Unit) {
    // Worked out once for each list: where each heading goes, and which pictures come under it.
    val groups = remember(pics, title == null) {
        if (title == null) listOf(Triple(top.orEmpty(), 0, pics.size)) else buildList {
            var from = 0
            for (i in 1..pics.size) if (i == pics.size || title(pics[i]) != title(pics[from])) { add(Triple(title(pics[from]), from, i)); from = i }
        }
    }
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), state, space, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((name, from, to) in groups) {
            item(key = "${kind()} $name $from", span = { GridItemSpan(maxLineSpan) }, contentType = "title") { SectionTitle(name, Modifier.padding(top = if (from == 0) 2.dp else 16.dp, bottom = 4.dp)) }
            items(to - from, key = { pics[from + it].id }, contentType = { "picture" }) { i -> Tile(pics[from + i]) { onOpen(from + i) } }
        }
    }
}

@Composable
private fun Tile(pic: Pic, onClick: () -> Unit) {
    val shades = LocalShades.current
    val pictures = LocalPictures.current
    var bitmap by remember(pic.id) { mutableStateOf(pictures.ready(pic.id, pic.screenshot)) }
    LaunchedEffect(pic.id) { if (bitmap == null) bitmap = pictures.small(pic.id, pic.screenshot) }
    Box(
        Modifier.aspectRatio(0.82f).clip(RoundedCornerShape(12.dp)).background(shades.raised)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick).semantics { contentDescription = describe(pic) },
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image == null) GlyphIcon(if (pic.screenshot) Glyph.SHOT else Glyph.PHOTO, shades.muted)
        else Image(remember(image) { image.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = if (pic.screenshot) Alignment.TopCenter else Alignment.Center)
    }
}
