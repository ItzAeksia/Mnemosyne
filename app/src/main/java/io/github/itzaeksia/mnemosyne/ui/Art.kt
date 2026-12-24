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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.itzaeksia.mnemosyne.theme.LocalShades

/** The app's M, made of picture frames that drop into place one after another. */
@Composable
fun FrameM(modifier: Modifier = Modifier) {
    val shades = LocalShades.current
    val drop = remember { Animatable(0f) }
    LaunchedEffect(Unit) { drop.animateTo(1f, tween(1000, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val unit = size.minDimension / 100f
        fun frame(order: Int, x: Float, y: Float, tall: Float, lean: Float, colour: Color, view: Boolean) {
            val part = ((drop.value - order * 0.18f) / 0.46f).coerceIn(0f, 1f)
            if (part <= 0f) return
            val wide = 23f * unit
            val high = tall * unit
            translate(x * unit - wide / 2, y * unit - high / 2 - (1 - part) * 26f * unit) {
                rotate(lean * part, Offset(wide / 2, high / 2)) {
                    val edge = 3.4f * unit
                    drawRoundRect(colour, size = Size(wide, high), cornerRadius = CornerRadius(6f * unit), alpha = part)
                    drawRoundRect(lerp(colour, Color.White, 0.45f), Offset(edge / 2, edge / 2), Size(wide - edge, high - edge), CornerRadius(4.6f * unit), alpha = part, style = Stroke(edge))
                    if (view) {
                        drawCircle(Color.White, 2.6f * unit, Offset(wide / 2, high * 0.18f), alpha = 0.85f * part)
                        val hills = Path().apply {
                            moveTo(edge * 1.3f, high - edge * 1.3f)
                            lineTo(edge * 1.3f, high * 0.8f)
                            lineTo(wide * 0.4f, high * 0.68f)
                            lineTo(wide * 0.58f, high * 0.77f)
                            lineTo(wide * 0.7f, high * 0.73f)
                            lineTo(wide - edge * 1.3f, high * 0.81f)
                            lineTo(wide - edge * 1.3f, high - edge * 1.3f)
                            close()
                        }
                        drawPath(hills, Color.White, alpha = 0.85f * part)
                    }
                }
            }
        }
        frame(0, 37f, 41f, 60f, -27f, shades.link, false)
        frame(1, 63f, 41f, 60f, 27f, lerp(shades.main, shades.pop, 0.35f), false)
        frame(2, 14f, 50f, 80f, 0f, shades.main, true)
        frame(3, 86f, 50f, 80f, 0f, shades.pop, true)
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
        FrameM(Modifier.size(130.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, color = shades.text, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Text(about, Modifier.widthIn(max = 340.dp), color = shades.muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            BigButton(action, glyph = glyph, onClick = onAction)
        }
    }
}
