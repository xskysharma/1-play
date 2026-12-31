package com.streamtube.app.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

// One display list per face, shared by its marks. Never read back screen pixels or
// record the icons in the source. A scrolling background updates on the render thread.
private class Pane(val layer: GraphicsLayer) {
    var origin: LayoutCoordinates? = null
}
private val LocalPane = staticCompositionLocalOf<Pane?> { null }

private val glint = Brush.verticalGradient(
    0f to Color.White.copy(alpha = .16f), .24f to Color.Transparent,
    .89f to Color.Transparent, 1f to Color.White.copy(alpha = .07f)
)
private val edge = Brush.linearGradient(listOf(
    Color.White.copy(alpha = .74f), Color.Black.copy(alpha = .16f),
    Color.White.copy(alpha = .12f), Color.Black.copy(alpha = .25f), Color.White.copy(alpha = .62f)
))

internal fun Modifier.clearEdge(shape: Shape) = background(glint, shape).border(1.dp, edge, shape)

@Composable
internal fun SearchOrbit(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val unit = size.minDimension / 24f
        val pen = androidx.compose.ui.graphics.drawscope.Stroke(5f * unit)
        drawCircle(Color(0xAF0C2B42), 9.2f * unit, style = pen)
        drawCircle(Color(0xFF9BDFFF), 9f * unit, style = androidx.compose.ui.graphics.drawscope.Stroke(4f * unit))
        drawCircle(Brush.linearGradient(listOf(Color(0xFF087ECC), Color(0xFF00C3F7), Color(0xFF006DCE))),
            8f * unit, style = androidx.compose.ui.graphics.drawscope.Stroke(2.8f * unit))
    }
}

@Composable
internal fun BoxScope.ClearPane(
    face: Modifier, shape: Shape, radius: Dp, source: HazeState?,
    controls: @Composable BoxScope.() -> Unit,
) {
    val pane = if (source != null) {
        val layer = rememberGraphicsLayer()
        remember(layer) { Pane(layer) }
    } else null
    val optics = remember { if (Build.VERSION.SDK_INT >= 33) Lens(true, navigation = true) else null }
    Box(face.clip(shape).border(1.dp, edge, shape)) {
        if (pane != null && source != null) {
            Box(Modifier.matchParentSize()
                .onPlaced { pane.origin = it }
                .drawWithContent {
                    pane.layer.record {
                        this@drawWithContent.drawContent()
                        // Sample the same smoked picture users see when choosing icon ink.
                        drawRect(Color.Black.copy(alpha = 0.24f))
                    }
                    drawLayer(pane.layer)
                }
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= 33) renderEffect = optics?.at(size.width, size.height, radius.toPx(), density)
                }
                .hazeEffect(source) {
                    backgroundColor = Color.Transparent
                    inputScale = HazeInputScale.Fixed(.5f)
                    blurRadius = 5.dp
                    noiseFactor = 0f
                    tints = emptyList()
                    fallbackTint = HazeTint(Color.Transparent)
                })
        }
        if (pane == null) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.20f)))
        Box(Modifier.matchParentSize().background(glint))
        Box(Modifier.matchParentSize().padding(1.5.dp).border(.6.dp, Brush.verticalGradient(listOf(
            Color.White.copy(alpha = .32f), Color.Transparent, Color.Black.copy(alpha = .13f))), shape))
    }
    CompositionLocalProvider(LocalPane provides pane) { controls() }
}

// High-gain inverse luminance on the already softened picture. The SrcAtop
// mask changes ink only, never badges, profile photos, touch regions or semantics.
private val reverseLuma = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    -8.5f, -28.6f, -2.9f, 0f, 4845f,
    -8.5f, -28.6f, -2.9f, 0f, 4845f,
    -8.5f, -28.6f, -2.9f, 0f, 4845f,
    0f, 0f, 0f, 1f, 0f,
)))

@Composable
internal fun Modifier.glassInk(): Modifier {
    val pane = LocalPane.current
    val page = androidx.compose.material3.MaterialTheme.colorScheme.background
    val position = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { position[0] = it }.drawWithCache {
        val bounds = Rect(Offset.Zero, size)
        val mask = Paint()
        val sample = Paint().apply { blendMode = BlendMode.SrcAtop; colorFilter = reverseLuma }
        val black = Paint().apply { colorFilter = ColorFilter.tint(Color.Black.copy(alpha = .82f)) }
        val white = Paint().apply { colorFilter = ColorFilter.tint(Color.White.copy(alpha = .92f)) }
        val halo = .75.dp.toPx()
        onDrawWithContent {
            val canvas = drawContext.canvas
            val source = pane?.origin
            val here = position[0]
            if (pane != null && source?.isAttached == true && here?.isAttached == true && pane.layer.size.width > 0) {
                val at = here.localPositionOf(source, Offset.Zero)
                canvas.saveLayer(bounds, mask)
                drawContent()
                canvas.saveLayer(bounds, sample)
                // Resolve transparent regions (notably the top bar) against the page.
                // Magnify just the softened centre sample within the icon-sized mask
                // so lettering running behind the glyph cannot split it into stripes.
                drawRect(page)
                canvas.save()
                canvas.clipRect(bounds)
                canvas.translate(size.width * .5f, size.height * .5f)
                canvas.scale(16f, 16f)
                canvas.translate(at.x - size.width * .5f, at.y - size.height * .5f)
                drawLayer(pane.layer)
                canvas.restore()
                canvas.restore()
                canvas.restore()
            } else {
                // No backdrop capture over playback, on legacy hardware or on a
                // reduced-effects device. A two-tone keyline follows the actual path.
                translate(0f, -halo) {
                    canvas.saveLayer(bounds, white)
                    this@onDrawWithContent.drawContent()
                    canvas.restore()
                }
                translate(0f, halo) {
                    canvas.saveLayer(bounds, black)
                    this@onDrawWithContent.drawContent()
                    canvas.restore()
                }
                drawContent()
            }
        }
    }
}
