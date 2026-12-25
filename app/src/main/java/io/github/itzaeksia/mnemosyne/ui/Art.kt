package io.github.itzaeksia.mnemosyne.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.theme.LocalShades

/** The app's looking glass. It slides into place, then the M of mountains rises inside it and the sun comes up. */
@Composable
fun LookingGlass(modifier: Modifier = Modifier) {
    val shades = LocalShades.current
    val arrive = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrive.animateTo(1f, tween(1000, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        // Drawn on the icon's own grid, where the glass and its handle run from 85 to 429.
        val unit = size.minDimension / 344f
        fun at(x: Float, y: Float) = Offset((x - 85f) * unit, (y - 85f) * unit)
        fun part(from: Float) = ((arrive.value - from) / 0.5f).coerceIn(0f, 1f)
        val glass = part(0f)
        val rise = part(0.3f)
        val sun = part(0.5f)
        val away = (1 - glass) * 60f * unit
        translate(away, away) {
            drawLine(shades.pop, at(330f, 330f), at(404f, 404f), 50f * unit, StrokeCap.Round, alpha = glass)
            val round = Path().apply { addOval(Rect(at(232f, 232f), 124f * unit)) }
            clipPath(round) {
                drawRect(Brush.linearGradient(listOf(shades.link, shades.main, shades.pop), at(100f, 100f), at(330f, 370f)), alpha = glass)
                drawCircle(Color.White, 17f * unit, at(288f, 168f + (1 - sun) * 60f), alpha = 0.9f * sun)
                translate(top = (1 - rise) * 130f * unit) {
                    fun shape(vararg points: Float) = Path().apply {
                        points.toList().chunked(2).forEachIndexed { n, (x, y) -> at(x, y).let { if (n == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
                        close()
                    }
                    val peaks = Path().apply {
                        fun to(x: Float, y: Float) = at(x, y).let { lineTo(it.x, it.y) }
                        fun over(x: Float, y: Float, endX: Float, endY: Float) = at(x, y).let { bend -> at(endX, endY).let { quadraticTo(bend.x, bend.y, it.x, it.y) } }
                        at(124f, 318f).let { moveTo(it.x, it.y) }
                        to(173.7f, 205.3f)
                        over(181.2f, 189.5f, 188.8f, 205.3f)
                        to(232f, 265.9f)
                        to(275.2f, 205.3f)
                        over(282.8f, 189.5f, 290.3f, 205.3f)
                        to(340f, 318f)
                        close()
                    }
                    drawPath(peaks, Color.White)
                    drawPath(shape(181.2f, 196.3f, 232f, 265.9f, 218f, 318f, 193.1f, 318f), shades.main, alpha = 0.28f)
                    drawPath(shape(282.8f, 196.3f, 340f, 318f, 286f, 318f), shades.main, alpha = 0.28f)
                    drawRect(lerp(shades.main, Color.Black, 0.62f), at(100f, 316f), Size(270f * unit, 60f * unit))
                }
            }
            drawCircle(Brush.linearGradient(listOf(shades.link, shades.main, shades.pop), at(100f, 100f), at(364f, 364f)), 132f * unit, at(232f, 232f), alpha = glass, style = Stroke(30f * unit))
        }
    }
}

/** A designed page for when there's nothing to show. */
@Composable
fun EmptyScreen(title: String, about: String, modifier: Modifier = Modifier, action: String? = null, glyph: Glyph? = null, onAction: () -> Unit = {}) {
    val shades = LocalShades.current
    Column(
        modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LookingGlass(Modifier.size(130.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, color = shades.text, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(about, Modifier.widthIn(max = 340.dp), color = shades.muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            BigButton(action, glyph = glyph, onClick = onAction)
        }
    }
}
