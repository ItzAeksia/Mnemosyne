package io.github.itzaeksia.mnemosyne.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.core.Slices
import io.github.itzaeksia.mnemosyne.data.Pic
import io.github.itzaeksia.mnemosyne.theme.LocalShades
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FULL_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)

/** One picture filling the screen. Swipe for the next, pinch or double tap to zoom, tap to hide the bars. */
@Composable
fun ViewerScreen(pics: List<Pic>, at: Int, onBack: () -> Unit, onShare: (Uri) -> Unit, onOpenElsewhere: (Uri) -> Unit) {
    val shades = LocalShades.current
    val pictures = LocalPictures.current
    val pager = rememberPagerState(at.coerceIn(0, (pics.size - 1).coerceAtLeast(0))) { pics.size }
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    // The picture sits between the bars while they show, so they never cover part of it.
    var above by remember { mutableIntStateOf(0) }
    var below by remember { mutableIntStateOf(0) }
    val space = with(LocalDensity.current) { (if (bars) above else 0).toDp() to (if (bars) below else 0).toDp() }
    val top by animateDpAsState(space.first, label = "top")
    val bottom by animateDpAsState(space.second, label = "bottom")
    LaunchedEffect(pager.settledPage) { zoomed = false }
    Box(Modifier.fillMaxSize().background(shades.bg)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { pics[it].id }, userScrollEnabled = !zoomed, beyondViewportPageCount = 1) { page ->
            Page(pics[page], if (zoomed) PaddingValues() else PaddingValues(top = top, bottom = bottom), onTap = { bars = !bars }, onZoom = { if (page == pager.currentPage) zoomed = it })
        }
        val pic = pics.getOrNull(pager.currentPage) ?: return@Box
        AnimatedVisibility(bars, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().onSizeChanged { above = it.height }.background(shades.bg).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Glyph.BACK, "Back", onClick = onBack)
                Text("%,d of %,d".format(pager.currentPage + 1, pics.size), Modifier.weight(1f).padding(horizontal = 6.dp), color = shades.muted, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                RoundButton(Glyph.OPEN, "Open in your gallery") { onOpenElsewhere(pictures.uri(pic.id)) }
                RoundButton(Glyph.SHARE, "Share") { onShare(pictures.uri(pic.id)) }
            }
        }
        AnimatedVisibility(bars, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().onSizeChanged { below = it.height }.background(shades.bg).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text(dayOf(pic.taken).format(FULL_DAY), color = shades.text, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(pic.app, pic.album).distinct().joinToString(" · "), color = shades.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Page(pic: Pic, space: PaddingValues, onTap: () -> Unit, onZoom: (Boolean) -> Unit) {
    val shades = LocalShades.current
    val pictures = LocalPictures.current
    BoxWithConstraints(Modifier.fillMaxSize().semantics { contentDescription = describe(pic) }, contentAlignment = Alignment.Center) {
        val width = with(LocalDensity.current) { maxWidth.roundToPx() }
        var image by remember(pic.id) { mutableStateOf(if (pic.screenshot) null else pictures.ready(pic.id, false)) }
        var pieces by remember(pic.id) { mutableStateOf<Pieces?>(null) }
        var failed by remember(pic.id) { mutableStateOf(false) }
        LaunchedEffect(pic.id) {
            pieces = pictures.pieces(pic.id, width)
            if (pieces == null) pictures.whole(pic.id).let { if (it != null) image = it else failed = true }
        }
        val long = pieces
        val whole = image
        when {
            long != null -> LongPicture(long, onTap)
            failed -> Text("This picture can't be opened. It may have been moved or deleted.", Modifier.padding(40.dp), color = shades.muted, style = MaterialTheme.typography.bodyLarge)
            whole != null -> Zoomable(onTap, onZoom) { Image(remember(whole) { whole.asImageBitmap() }, null, Modifier.fillMaxSize().padding(space).testTag("picture"), contentScale = ContentScale.Fit) }
            // The preview of a screenshot is only its top, so it's put where the top will be until the rest is ready.
            pic.screenshot && pic.width > 0 && pic.height > 0 && !Slices.isTall(pic.width, pic.height) -> pictures.ready(pic.id, true)?.let { top ->
                Box(Modifier.fillMaxSize().padding(space), contentAlignment = Alignment.Center) {
                    Image(remember(top) { top.asImageBitmap() }, null, Modifier.aspectRatio(pic.width / pic.height.toFloat()), contentScale = ContentScale.FillWidth, alignment = Alignment.TopCenter)
                }
            }
        }
    }
}

/** A long screenshot, as wide as the screen and scrolled like the page it came from. */
@Composable
private fun LongPicture(pieces: Pieces, onTap: () -> Unit) {
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    LazyColumn(
        Modifier.fillMaxSize().testTag("picture").pointerInput(Unit) { detectTapGestures { onTap() } },
        contentPadding = PaddingValues(top = safe.calculateTopPadding() + 60.dp, bottom = safe.calculateBottomPadding() + 80.dp),
    ) {
        items(pieces.count) { i ->
            var piece by remember { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(i) { piece = pieces.open(i) }
            Box(Modifier.fillMaxWidth().aspectRatio(pieces.shape(i))) {
                piece?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            }
        }
    }
}

@Composable
private fun Zoomable(onTap: () -> Unit, onZoom: (Boolean) -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var move by remember { mutableStateOf(Offset.Zero) }
    fun set(to: Float, by: Offset, width: Int, height: Int) {
        scale = to.coerceIn(1f, 6f)
        // Never dragged further than its own edge.
        val x = width * (scale - 1) / 2
        val y = height * (scale - 1) / 2
        move = Offset(by.x.coerceIn(-x, x), by.y.coerceIn(-y, y))
        onZoom(scale > 1.01f)
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { tap ->
                        val centre = Offset(size.width / 2f, size.height / 2f)
                        if (scale > 1.01f) set(1f, Offset.Zero, size.width, size.height) else set(2.5f, (centre - tap) * 1.5f, size.width, size.height)
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger on an unzoomed picture is left alone, so it can swipe to the next.
                        if (fingers >= 2 || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val centre = Offset(size.width / 2f, size.height / 2f)
                            val about = event.calculateCentroid(useCurrent = false)
                            val to = (scale * zoom).coerceIn(1f, 6f)
                            val shift = if (about == Offset.Unspecified) Offset.Zero else (about - centre - move) * (1 - to / scale)
                            set(to, move + shift + event.calculatePan(), size.width, size.height)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = move.x; translationY = move.y },
        contentAlignment = Alignment.Center,
    ) { content() }
}
