package com.streamtube.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import com.streamtube.app.ui.components.faceted
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.R
import com.streamtube.app.ui.icons.AppIcons
import com.streamtube.app.ui.components.LiquidPane
import com.streamtube.app.ui.components.beadAccent
import com.streamtube.app.ui.components.beadInk
import com.streamtube.app.ui.components.pressScale
import com.streamtube.app.ui.theme.StreamTubeTheme
import dev.chrisbanes.haze.HazeState

/** The bar's own height; [BarGap] is what it keeps from the screen's lower edge as glass. */
internal val BarHeight = 60.dp
internal val BarGap = 8.dp
/** The round button for search and voice, and what it keeps from the bar and the screen's side. */
internal val SeekSize = 50.dp
internal val SeekWidth = SeekSize
internal val SeekGap = 12.dp

class BarPlace(val label: String, val short: String, val icon: ImageVector, val iconSelected: ImageVector, val held: ((Dp) -> Unit)? = null, val picture: String? = null, val open: () -> Unit)

/**
 * The four places at the foot of the screen, and nothing else. With [glass] they stand on a pane of clear
 * glass over the page; otherwise on one solid row. A finger can also slide along it and let go on a place.
 */
@Composable
internal fun BottomBar(places: List<BarPlace>, chosen: Int, names: Boolean, glass: HazeState?, sees: Boolean = true, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(BarHeight)) {
        if (glass != null) LiquidPane(glass, Round, BarHeight / 2, Modifier.matchParentSize(), sees, writing = names)
        Places(places, chosen, names)
    }
}

private val Round = RoundedCornerShape(BarHeight / 2)

@Composable
private fun Places(places: List<BarPlace>, chosen: Int, names: Boolean) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val inset = 4.dp
    val each = (maxWidth - inset * 2) / places.size
    // The lens glides to the chosen place, stretched a little by its own speed. Both are read while drawing only.
    val spot = remember(places.size) { Animatable(chosen.toFloat()) }
    val scope = rememberCoroutineScope()
    var sliding by remember { mutableStateOf(false) }
    LaunchedEffect(chosen, sliding) { if (!sliding) spot.animateTo(chosen.toFloat(), spring(dampingRatio = 0.9f, stiffness = 510f)) }
    // It lifts off the glass while a finger holds it.
    val lift = animateFloatAsState(if (sliding) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "lift")
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val now by rememberUpdatedState(places)
    val at by rememberUpdatedState(chosen)
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = MaterialTheme.colorScheme.primary
    val glassEnabled = LocalSettings.current.glassTheme
    val ink = if (dark) Color.White else Color.Black
    val tint = remember(accent, dark, ink) {
        Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (dark) 0.19f else 0.54f),
            accent.copy(alpha = beadAccent(dark)),
            ink.copy(alpha = 0.045f),
        ))
    }
    val rim = remember(ink) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.56f), ink.copy(alpha = 0.10f), ink.copy(alpha = 0.24f)))
    }
    Row(
        Modifier.fillMaxSize().padding(horizontal = inset).pointerInput(places.size, rtl) {
            var motion: kotlinx.coroutines.Job? = null
            var over = -1
            var x = 0f
            fun under(): Int {
                val i = (x / size.width * places.size).toInt().coerceIn(0, places.size - 1)
                return if (rtl) places.size - 1 - i else i
            }
            fun follow() {
                val raw = x / size.width * places.size - 0.5f
                val to = (if (rtl) places.size - 1 - raw else raw).coerceIn(0f, places.size - 1f)
                motion?.cancel()
                motion = scope.launch { spot.animateTo(to, spring(dampingRatio = 0.9f, stiffness = 1400f)) }
                if (under() != over) { over = under(); haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick) }
            }
            detectHorizontalDragGestures(
                onDragStart = { x = it.x; over = under(); sliding = true; follow() },
                onDragCancel = { motion?.cancel(); sliding = false },
                onDragEnd = { motion?.cancel(); val to = under(); sliding = false; if (to != at) now[to].open() },
            ) { change, by -> change.consume(); x += by; follow() }
        }.drawBehind {
            val w = size.width / places.size
            val stretch = (kotlin.math.abs(spot.velocity) * 0.008f).coerceAtMost(0.14f)
            val place = if (layoutDirection == LayoutDirection.Rtl) places.size - 1 - spot.value else spot.value
            val grow = 1f + 0.10f * lift.value
            val width = (w - 2.dp.toPx()).coerceIn(0f, 104.dp.toPx()) * (1f + stretch) * grow
            val lens = Size(width.coerceAtMost(size.width), (size.height - 8.dp.toPx()).coerceAtLeast(0f) * (1f - stretch * 0.36f) * grow)
            val left = (w * (place + 0.5f) - lens.width / 2).coerceIn(0f, size.width - lens.width)
            val from = Offset(left, (size.height - lens.height) / 2)
            val r = CornerRadius(lens.height / 2)
            drawRoundRect(ink.copy(alpha = (beadInk() + 0.06f + 0.05f * lift.value).coerceIn(0f, 1f)), from, lens, r)
            if (glassEnabled) {
                drawRoundRect(tint, from, lens, r)
                drawRoundRect(rim, from, lens, r, style = Stroke(1.dp.toPx()))
            }
        },
    ) {
        places.forEachIndexed { i, p -> Place(p, i == chosen, names, each, Modifier.weight(1f)) }
    }
}

@Composable
private fun Place(place: BarPlace, on: Boolean, names: Boolean, room: Dp, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val pop = remember { Animatable(1f) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var middle by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val before = remember { booleanArrayOf(on) }
    LaunchedEffect(on) {
        if (on && !before[0]) pop.snapTo(0.92f)
        // Remember before suspending so a rapid second tap never leaves the previous icon scaled.
        before[0] = on
        if (on) pop.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 650f))
        else pop.snapTo(1f)
    }
    Column(
        modifier.fillMaxHeight().focusRing().onGloballyPositioned { middle = it.boundsInRoot().center.x }
            .combinedClickable(
                interactionSource = source, indication = null, role = Role.Tab, onClick = place.open,
                onLongClickLabel = place.held?.let { "Show more" }, onLongClick = place.held?.let { held -> { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); held(with(density) { middle.toDp() }) } },
            )
            .semantics(mergeDescendants = true) { selected = on; contentDescription = place.label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.93f)
        val mark = Modifier.pressScale(source, 0.90f).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
        if (place.picture != null) Box(mark.size(if (names) 26.dp else 34.dp).then(if (on) Modifier.border(1.5.dp, ink, CircleShape) else Modifier).padding(if (on) 3.dp else 1.dp)) {
            com.streamtube.app.ui.components.Avatar(place.picture, if (names) 20.dp else 28.dp, name = place.label)
        } else Icon(if (on) place.iconSelected else place.icon, null, mark.size(if (names) 24.dp else 29.dp), tint = ink)
        // The whole word where there is room for it.
        if (names) Text(if (room.value >= 98f * density.fontScale) place.label else place.short, Modifier.padding(top = 1.dp), color = ink, fontSize = if (room >= 68.dp) 13.sp else 12.sp, lineHeight = 16.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, letterSpacing = 0.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Two distinct targets. Moving them together keeps voice directly above search. */
@Composable
internal fun SeekButtons(away: Boolean, onSearch: () -> Unit, onVoice: () -> Unit, modifier: Modifier = Modifier) {
    val palette = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (!away) Lens("Search by voice", true, onVoice) {
            Icon(com.streamtube.app.ui.icons.AppIcons.Voice, null, Modifier.size(27.dp), tint = palette.onSurface)
        }
        Lens("Search", true, onSearch, onVoice) {
            Icon(AppIcons.SearchBold, null, Modifier.size(26.dp), tint = palette.onSurface)
        }
    }
}

@Composable
private fun Lens(label: String, enabled: Boolean, onClick: () -> Unit, onHold: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(SeekSize).pressScale(source, 0.93f).shadow(5.dp, CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (LocalSettings.current.glassTheme) 0.94f else 1f), CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), CircleShape)
            .then(if (LocalSettings.current.glassTheme) Modifier.faceted(CircleShape) else Modifier).focusRing()
            .combinedClickable(interactionSource = source, indication = androidx.compose.material3.ripple(), role = Role.Button, enabled = enabled, onLongClick = onHold, onLongClickLabel = if (onHold != null) "Search by voice" else null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { content() }
}
