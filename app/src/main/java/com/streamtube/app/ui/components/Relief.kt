package com.streamtube.app.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.theme.StreamTubeTheme

// A glass tint is only a foreground layer. Forcing its alpha to one would
// turn the TV's faint white highlight into a solid white tile in night mode.
internal fun reliefFace(surface: Color, background: Color): Color =
    if (surface.alpha == 1f) surface else surface.compositeOver(background)

/**
 * Top-left light, cool contact shadow and a fine bevel. The penumbra uses
 * nested rounded fills behind an opaque face, with no per-card blur buffers.
 * The face clips artwork and ripples, leaving the surrounding light visible.
 */
@Composable
internal fun Modifier.relief(
    corner: Dp,
    surface: Color = MaterialTheme.colorScheme.surfaceContainer,
    field: Boolean = false,
): Modifier {
    val dark = StreamTubeTheme.extra.isDark
    val base = reliefFace(surface, MaterialTheme.colorScheme.background)
    if (com.streamtube.app.ui.LocalTelevision.current) {
        val shape = RoundedCornerShape(corner)
        return clip(shape).background(base)
    }
    return drawWithCache {
        val radius = corner.toPx().coerceIn(0f, size.minDimension / 2f)
        val round = CornerRadius(radius)
        val white = Color.White
        val shade = if (dark) Color.Black else Color(0xFF526887)
        val top = lerp(base, white, if (dark) 0.052f else 0.54f)
        val bottom = lerp(base, shade, if (dark) 0.10f else 0.03f)
        val face = Brush.linearGradient(listOf(top, base, bottom))
        val edge = Brush.linearGradient(listOf(
            white.copy(alpha = if (dark) 0.18f else 0.94f),
            white.copy(alpha = 0.04f),
            shade.copy(alpha = if (dark) 0.50f else 0.10f),
        ))
        val px = 1.dp.toPx()
        val rim = Stroke(px)
        val inset = Offset(px / 2, px / 2)
        val inner = Size((size.width - px).coerceAtLeast(0f), (size.height - px).coerceAtLeast(0f))
        val depth = if (field) 1.25f else 1f
        val step = px * depth
        // Stroke just the perimeter. Eight full-size translucent fills would
        // repeatedly shade the same pixels beneath every thumbnail.
        val penumbra = Stroke(6 * step)
        onDrawBehind {
            if (size.minDimension <= 6 * step) return@onDrawBehind
            for (i in 4 downTo 1) {
                val spread = (i - 3) * step
                val bounds = Size(size.width + 2 * spread, size.height + 2 * spread)
                val curve = CornerRadius((radius + spread).coerceAtLeast(0f))
                val strength = (5 - i) / 10f
                drawRoundRect(white.copy(alpha = strength * if (dark) 0.065f else 0.85f),
                    Offset(-2 * step - spread, -2 * step - spread), bounds, curve, style = penumbra)
                drawRoundRect(shade.copy(alpha = strength * if (dark) 0.50f else 0.23f),
                    Offset(2 * step - spread, 3 * step - spread), bounds, curve, style = penumbra)
            }
            drawRoundRect(face, cornerRadius = round)
            drawRoundRect(edge, inset, inner, CornerRadius((radius - px / 2).coerceAtLeast(0f)), style = rim)
        }
    }.clip(RoundedCornerShape(corner))
}
