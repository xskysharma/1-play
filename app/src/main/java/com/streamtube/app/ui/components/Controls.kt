package com.streamtube.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.ui.theme.StreamTubeTheme

/** The app's switch: a filled pill with a round white knob that slides over and stretches a little while it is held. */
@Composable
fun Switch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val glow = StreamTubeTheme.extra.glow
    val ink = MaterialTheme.colorScheme.onSurface
    val touch = remember { MutableInteractionSource() }
    val held by touch.collectIsPressedAsState()
    val on = animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.82f, stiffness = 520f), label = "switch")
    val wide = animateFloatAsState(if (held) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 700f), label = "switchHeld")
    // On an accent as light as the knob, the knob takes the colour that is read on it.
    val knob = if (glow.first().luminance() > 0.7f) MaterialTheme.colorScheme.onPrimary else Color.White
    Box(
        modifier.then(
            if (onCheckedChange != null) Modifier.toggleable(checked, touch, null, enabled, Role.Switch, onCheckedChange) else Modifier,
        ).size(52.dp, 32.dp).graphicsLayer { alpha = if (enabled) 1f else 0.45f }.drawBehind {
            val round = CornerRadius(size.height / 2)
            val p = on.value.coerceIn(0f, 1f)
            drawRoundRect(ink.copy(alpha = 0.20f), cornerRadius = round)
            if (p > 0f) drawRoundRect(Brush.linearGradient(glow), cornerRadius = round, alpha = p)
            val gap = 2.5.dp.toPx()
            val tall = size.height - gap * 2
            val broad = tall + 5.dp.toPx() * wide.value
            val x = gap + (size.width - gap * 2 - broad) * on.value
            val at = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - x - broad else x
            drawRoundRect(Color.Black.copy(alpha = 0.10f), Offset(at, gap + 1.5.dp.toPx()), Size(broad, tall), CornerRadius(tall / 2))
            drawRoundRect(androidx.compose.ui.graphics.lerp(Color.White, knob, p), Offset(at, gap), Size(broad, tall), CornerRadius(tall / 2))
        },
    )
}

/** The app's slider: a fine line and a round knob that lies on it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Slider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f, onValueChangeFinished: (() -> Unit)? = null) {
    val glow = StreamTubeTheme.extra.glow
    val ink = MaterialTheme.colorScheme.onSurface
    val touch = remember { MutableInteractionSource() }
    val state = remember(valueRange) { androidx.compose.material3.SliderState(value, 0, valueRange) }
    state.value = value
    androidx.compose.material3.Slider(
        state, onValueChange, modifier, onValueChangeFinished = onValueChangeFinished, interactionSource = touch,
        thumb = { Box(Modifier.size(28.dp, 24.dp).shadow(3.dp, CircleShape).background(Color.White, CircleShape)) },
        track = { s ->
            Box(Modifier.fillMaxWidth().height(6.dp).drawBehind {
                val round = CornerRadius(size.height / 2)
                val span = s.trackRange.endInclusive - s.trackRange.start
                val part = if (span > 0f) ((s.value - s.trackRange.start) / span).coerceIn(0f, 1f) else 0f
                drawRoundRect(ink.copy(alpha = 0.16f), cornerRadius = round)
                if (part > 0f) drawRoundRect(Brush.horizontalGradient(glow), size = Size(size.width * part, size.height), cornerRadius = round)
            })
        },
    )
}

/** Rows that belong together, on one card inside a panel, with a fine line between each two of them. */
@Composable
fun Grouped(modifier: Modifier = Modifier, inset: Dp = 58.dp, content: @Composable () -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val seams = remember { mutableStateOf(emptyList<Int>()) }
    Layout(
        content,
        modifier.padding(horizontal = 12.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(ink.copy(alpha = 0.055f)).drawBehind {
            seams.value.forEach { y -> drawRect(ink.copy(alpha = 0.10f), Offset(inset.toPx(), y - 0.5f), Size(size.width - inset.toPx(), 1f)) }
        },
    ) { rows, room ->
        val placed = rows.map { it.measure(room.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)) }
        val ends = placed.runningFold(0) { y, p -> y + p.height }
        seams.value = ends.drop(1).dropLast(1)
        layout(room.maxWidth, ends.last()) { placed.forEachIndexed { i, p -> p.place(0, ends[i]) } }
    }
}

/** A short text whose changing characters roll over one by one, as on a counter. */
@Composable
fun RollingText(text: String, color: Color, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics { this.text = androidx.compose.ui.text.AnnotatedString(text) }) {
        text.forEachIndexed { i, c ->
            // Counted from the end, so that the units stay the units when a tenth is added.
            androidx.compose.runtime.key(text.length - i) {
                if (!c.isDigit()) Text(c.toString(), color = color, style = style, maxLines = 1, softWrap = false)
                else AnimatedContent(
                    c, label = "digit",
                    transitionSpec = {
                        (slideInVertically(spring(dampingRatio = 0.9f, stiffness = 380f)) { it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(110)))
                    },
                ) { Text(it.toString(), color = color, style = style, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/**
 * How far something is, as one capsule that fills up: the writing stands in it and changes its colour where the fill
 * passes under it. [done] turns it into its own answer, with a tick. A capsule at rest draws nothing anew.
 */
@Composable
fun ProgressCapsule(
    progress: Float, label: String, detail: String? = null, modifier: Modifier = Modifier, height: Dp = 34.dp,
    moving: Boolean = true, done: Boolean = false, ink: Color = MaterialTheme.colorScheme.onSurface,
) {
    val glow = StreamTubeTheme.extra.glow
    val over = MaterialTheme.colorScheme.onPrimary
    val whole = if (done) 1f else progress.coerceIn(0f, 1f)
    val at = animateFloatAsState(whole, spring(dampingRatio = 1f, stiffness = 90f), label = "capsule")
    // Before the first byte a soft light passes through it, so that it doesn't look stuck.
    val waits = moving && !done && progress <= 0f
    val sweep = if (waits) rememberInfiniteTransition(label = "capsuleWait").animateFloat(-0.4f, 1f, infiniteRepeatable(tween(1500)), label = "capsuleWait") else null
    val style = TextStyle(fontSize = if (height < 30.dp) 12.sp else 13.5.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum", letterSpacing = 0.sp)
    val writing = @Composable { colour: Color, modifierIn: Modifier ->
        Row(modifierIn.fillMaxSize().padding(horizontal = height * 0.42f), verticalAlignment = Alignment.CenterVertically) {
            if (done) Box(Modifier.padding(end = 7.dp).size(height * 0.52f).background(colour, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, Modifier.size(height * 0.38f), tint = if (colour == over) glow.first() else MaterialTheme.colorScheme.surface)
            }
            RollingText(label, colour, style)
            if (detail != null) Text(detail, Modifier.weight(1f).padding(start = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, color = colour.copy(alpha = 0.9f), style = style.copy(fontWeight = FontWeight.Medium, fontSize = style.fontSize * 0.92f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Box(
        modifier.fillMaxWidth().height(height).clip(CircleShape)
            .semantics(mergeDescendants = true) { if (!waits) progressBarRangeInfo = ProgressBarRangeInfo(whole, 0f..1f) }
            .drawBehind {
                drawRect(ink.copy(alpha = 0.10f))
                sweep?.let {
                    val w = size.width * 0.4f; val x = size.width * it.value
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, glow.first().copy(alpha = 0.35f), Color.Transparent), x, x + w))
                }
            },
    ) {
        writing(ink, Modifier)
        if (whole > 0f || at.value > 0.001f) Box(
            Modifier.fillMaxSize().clearAndSetSemantics { }.drawWithContent {
                val w = (size.width * at.value).coerceAtLeast(size.height * 0.9f)
                val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else 0f
                val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset(left, 0f), Size(w, size.height)), CornerRadius(size.height / 2))) }
                clipPath(shape) {
                    drawRect(Brush.horizontalGradient(glow, 0f, size.width), alpha = if (moving || done) 1f else 0.62f)
                    // Light on its upper half, and a brighter one where it grows.
                    drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.26f), 0.5f to Color.White.copy(alpha = 0.03f), 1f to Color.Black.copy(alpha = 0.07f)))
                    if (moving && !done) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.24f)), left + w - size.height * 1.6f, left + w))
                    this@drawWithContent.drawContent()
                }
            },
        ) { writing(over, Modifier) }
    }
}
