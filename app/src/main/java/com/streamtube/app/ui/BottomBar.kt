package com.streamtube.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.streamtube.app.ui.icons.AppIcons
import com.streamtube.app.ui.components.LiquidPane
import com.streamtube.app.ui.components.NavigationChrome
import com.streamtube.app.ui.components.navigationSurface
import com.streamtube.app.ui.components.pressScale
import dev.chrisbanes.haze.HazeState

/** The bar's own height; [BarGap] is what it keeps from the screen's lower edge as glass. */
internal val BarHeight = 52.dp
internal val BarGap = 8.dp
/** The tap target for search and voice, and what it keeps from the bar and the screen's side. */
internal val SeekSize = 50.dp
internal val SeekWidth = SeekSize
internal val SeekGap = 12.dp

class BarPlace(val label: String, val short: String, val icon: ImageVector, val iconSelected: ImageVector, val held: ((Dp) -> Unit)? = null, val picture: String? = null, val profile: String? = null, val open: () -> Unit)

/**
 * The four places share a floating pane. Slide along the pane and let go to select a place.
 */
@Composable
internal fun BottomBar(places: List<BarPlace>, chosen: Int, names: Boolean, glass: HazeState?, sees: Boolean = true, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(BarHeight)) {
        if (glass != null) LiquidPane(glass, Round, BarHeight / 2, Modifier.matchParentSize(), sees, writing = names, navigation = true)
        else Box(Modifier.matchParentSize().navigationSurface(Round, LocalSettings.current.glassBar))
        Places(places, chosen, names)
    }
}

private val Round = RoundedCornerShape(BarHeight / 2)

@Composable
private fun Places(places: List<BarPlace>, chosen: Int, names: Boolean) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val inset = 3.dp
    val each = (maxWidth - inset * 2) / places.size
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val spot = remember(places.size, rtl) { Animatable(chosen.toFloat()) }
    // During a swipe only the drawing layer observes the position. Starting a new spring
    // for every pointer sample makes the highlight trail a fast finger.
    var finger by remember(spot) { mutableFloatStateOf(Float.NaN) }
    var sliding by remember(spot) { mutableStateOf(false) }
    var releases by remember(spot) { mutableIntStateOf(0) }
    LaunchedEffect(spot, chosen, sliding, releases) {
        if (!sliding) {
            if (finger.isFinite()) {
                spot.snapTo(finger)
                finger = Float.NaN
            }
            spot.animateTo(chosen.toFloat(), spring(dampingRatio = 0.88f, stiffness = 640f))
        }
    }
    // It lifts off the glass while a finger holds it.
    val lift = animateFloatAsState(if (sliding) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "lift")
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val now by rememberUpdatedState(places)
    val at by rememberUpdatedState(chosen)
    val tint = remember { Brush.verticalGradient(listOf(NavigationChrome.lensTop, NavigationChrome.lensBottom)) }
    // Repaint the highlight independently of the icons and the frosted background.
    Box(Modifier.matchParentSize().padding(horizontal = inset).graphicsLayer().drawBehind {
        val w = size.width / places.size
        val touch = finger
        val position = if (touch.isFinite()) touch else spot.value
        val stretch = if (touch.isFinite()) 0f else (kotlin.math.abs(spot.velocity) * 0.008f).coerceAtMost(0.14f)
        val place = if (layoutDirection == LayoutDirection.Rtl) places.size - 1 - position else position
        val grow = 1f + 0.10f * lift.value
        val width = (w - 2.dp.toPx()).coerceIn(0f, w) * (1f + stretch) * grow
        val height = ((size.height - 4.dp.toPx()).coerceAtLeast(0f) * (1f - stretch * 0.36f) * grow).coerceAtMost(size.height)
        val lens = Size(width.coerceAtMost(size.width), height)
        val left = (w * (place + 0.5f) - lens.width / 2).coerceIn(0f, size.width - lens.width)
        val from = Offset(left, (size.height - lens.height) / 2)
        val r = CornerRadius(lens.height / 2)
        drawRoundRect(tint, from, lens, r)
    })
    Row(
        Modifier.fillMaxSize().padding(horizontal = inset).pointerInput(places.size, rtl) {
            var over = -1
            fun follow(x: Float) {
                val hit = NavigationStyle.sweep(x, size.width.toFloat(), places.size, rtl)
                if (hit == null) { over = -1; return }
                finger = hit.position
                if (hit.selected != over) {
                    if (over >= 0) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick)
                    over = hit.selected
                }
            }
            fun finish(commit: Boolean) {
                sliding = false
                releases++ // A fast swipe can start and finish within one frame.
                if (commit && over != at && over in now.indices) now[over].open()
                over = -1
            }
            detectHorizontalDragGestures(
                onDragStart = { sliding = true; follow(it.x) },
                onDragCancel = { finish(false) },
                onDragEnd = { finish(true) },
            ) { change, _ ->
                change.consume()
                follow(change.position.x)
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
        modifier.fillMaxHeight().focusRing(CircleShape).onGloballyPositioned { middle = it.boundsInRoot().center.x }
            .combinedClickable(
                interactionSource = source, indication = null, role = Role.Tab, onClick = place.open,
                onLongClickLabel = place.held?.let { "Show more" }, onLongClick = place.held?.let { held -> { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); held(with(density) { middle.toDp() }) } },
            )
            .semantics(mergeDescendants = true) { selected = on; contentDescription = place.label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val ink = Color.White.copy(alpha = if (on || names) 1f else 0.93f)
        val mark = Modifier.pressScale(source, 0.90f).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
        if (place.profile != null) {
            val diameter = if (names) 21.dp else 25.dp
            Box(mark.size(diameter).background(Color(0xFF788E9C), CircleShape), contentAlignment = Alignment.Center) {
                if (place.picture != null) com.streamtube.app.ui.components.Avatar(place.picture, diameter, name = place.profile)
                else Text(place.profile.take(1).uppercase(), color = Color.White, fontSize = if (names) 12.sp else 14.sp, lineHeight = 16.sp)
            }
        } else Icon(if (on) place.iconSelected else place.icon, null, mark.size(if (names) 23.dp else 26.dp), tint = ink)
        // The whole word where there is room for it.
        if (names) Text(if (room.value >= 98f * density.fontScale) place.label else place.short, Modifier.padding(top = 1.dp), color = ink, fontSize = if (room >= 68.dp) 13.sp else 12.sp, lineHeight = 16.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, letterSpacing = 0.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Two distinct targets. Moving them together keeps voice directly above search. */
@Composable
internal fun SeekButtons(away: Boolean, onSearch: () -> Unit, onVoice: () -> Unit, modifier: Modifier = Modifier) {
    // Two independent, softly squared controls with the same material as the dock.
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!away) Lens("Search by voice", AppIcons.Voice, AppIcons.VoiceShadow, onVoice)
        Lens("Search", AppIcons.SearchBold, AppIcons.SearchShadow, onSearch, onVoice)
    }
}

/** Continuous-corner approximation of a superellipse: no circular backplate and no abrupt corner join. */
private val SeekSquircle = GenericShape { size, _ ->
    val w = size.width
    val h = size.height
    moveTo(w * 0.5f, 0f)
    cubicTo(w * 0.94f, 0f, w, h * 0.06f, w, h * 0.5f)
    cubicTo(w, h * 0.94f, w * 0.94f, h, w * 0.5f, h)
    cubicTo(w * 0.06f, h, 0f, h * 0.94f, 0f, h * 0.5f)
    cubicTo(0f, h * 0.06f, w * 0.06f, 0f, w * 0.5f, 0f)
    close()
}

@Composable
private fun Lens(label: String, icon: ImageVector, silhouette: ImageVector, onClick: () -> Unit, onHold: (() -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(SeekSize).pressScale(source, 0.93f)
            .navigationSurface(SeekSquircle, LocalSettings.current.glassBar).focusRing(SeekSquircle)
            .combinedClickable(interactionSource = source, indication = null, role = Role.Button, onLongClick = onHold, onLongClickLabel = if (onHold != null) "Search by voice" else null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // A separate accessible hit target and a continuous-corner glass shell.
        val mark = Modifier.size(25.dp)
        Icon(silhouette, null, mark.offset(y = 1.dp), tint = Color.Black.copy(alpha = 0.40f))
        Icon(icon, null, mark, tint = Color.White)
    }
}
