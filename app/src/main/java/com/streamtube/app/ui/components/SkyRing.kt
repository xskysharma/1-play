package com.streamtube.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

private val RingBlue = Color(0xFF1EA0F2)
private val RingEdge = Color(0xFF9BE0FF)
private val RingHeart = Color(0xFF0C2C4D)

/** Sky's mark, the same as on the desktop: a ring of blue light. It stands still, so it costs nothing on screen. */
@Composable
internal fun SkyRing(size: Dp, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    val r = this.size.minDimension / 2f
    val middle = Offset(this.size.width / 2f, this.size.height / 2f)
    val glow = r * 1.42f
    // the light reaches a little past the ring's own room, where nothing is measured
    drawCircle(Brush.radialGradient(0.55f to RingBlue.copy(alpha = 0.50f), 1f to Color.Transparent, center = middle, radius = glow), glow, middle)
    drawCircle(RingHeart, r * 0.92f, middle)
    drawCircle(RingBlue, r * 0.86f, middle, style = Stroke(r * 0.26f))
    drawCircle(RingEdge, r * 0.74f, middle, style = Stroke(r * 0.09f))
}