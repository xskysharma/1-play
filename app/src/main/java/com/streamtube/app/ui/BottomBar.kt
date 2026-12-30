package com.streamtube.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import com.streamtube.app.R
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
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
import com.streamtube.app.ui.components.adaptiveNavigationInk
import com.streamtube.app.ui.components.adaptiveNavigationSelection
import com.streamtube.app.ui.components.adaptiveSelectionRim
import com.streamtube.app.ui.components.pressScale
import dev.chrisbanes.haze.HazeState

/** The bar's own height; [BarGap] is what it keeps from the screen's lower edge as glass. */
internal val BarHeight = NavigationStyle.mobileBarTouchDp.dp
internal val BarGap = 8.dp
/** The tap target for search and voice, and what it keeps from the bar and the screen's side. */
internal val SeekSize = NavigationStyle.mobileSeekTouchDp.dp
internal val SeekWidth = SeekSize
internal val SeekGap = 12.dp

class BarPlace(val label: String, val short: String, val icon: ImageVector, val iconSelected: ImageVector, val held: ((Dp) -> Unit)? = null, val picture: String? = null, val profile: String? = null, val open: () -> Unit)

/**
 * The four places share a floating pane. Slide along the pane and let go to select a place.
 */
@Composable
internal fun BottomBar(places: List<BarPlace>, chosen: Int, names: Boolean, glass: HazeState?, sees: Boolean = true, modifier: Modifier = Modifier, collapsed: Boolean = false, onExpand: () -> Unit = {}) {
    if (places.isEmpty()) return
    val television = LocalTelevision.current
    val faceHeight = if (television) BarHeight else NavigationStyle.mobileBarFaceDp(names, androidx.compose.ui.platform.LocalDensity.current.fontScale).dp
    val round = RoundedCornerShape(faceHeight / 2)
    Box(modifier.fillMaxWidth().height(BarHeight)) {
        val face = Modifier.align(Alignment.Center).fillMaxWidth().height(faceHeight)
            .shadow(if (glass != null && sees) 5.dp else 0.dp, round, clip = false,
                ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.52f))
        if (glass != null) LiquidPane(glass, round, faceHeight / 2, face, sees, writing = names, navigation = true, adaptivePhone = true)
        else Box(face.navigationSurface(round, LocalSettings.current.glassBar, adaptivePhone = true))
        if (collapsed) {
            val active = places.getOrNull(chosen)
            val expandLabel = stringResource(R.string.nav_expand)
            if (active != null) Box(
                Modifier.align(Alignment.Center).size(BarHeight).focusRing(CircleShape)
                    .clickable(role = Role.Button, onClick = onExpand)
                    .semantics { contentDescription = expandLabel; stateDescription = active.label },
                contentAlignment = Alignment.Center,
            ) {
                Icon(active.iconSelected, null, Modifier.size(if (television) 26.dp else 24.dp), tint = adaptiveNavigationInk())
            }
        } else Places(places, chosen, names, faceHeight)
    }
}

@Composable
private fun Places(places: List<BarPlace>, chosen: Int, names: Boolean, faceHeight: Dp) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val inset = 3.dp
    val each = (maxWidth - inset * 2).coerceAtLeast(0.dp) / places.size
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
    val tint = adaptiveNavigationSelection()
    val selectionRim = adaptiveSelectionRim()
    // Keep the lens display list intact. Only its transform changes as a
    // finger moves, even when the page behind the dock is being blurred.
    val track = (maxWidth - inset * 2).coerceAtLeast(0.dp)
    Box(Modifier.matchParentSize().padding(horizontal = inset)) {
        Box(Modifier.align(if (rtl) Alignment.CenterEnd else Alignment.CenterStart)
            .width((each - 2.dp).coerceAtLeast(0.dp)).height(faceHeight - 4.dp)
            .graphicsLayer {
                val touch = finger
                val position = if (touch.isFinite()) touch else spot.value
                val stretch = if (touch.isFinite()) 0f else (kotlin.math.abs(spot.velocity) * 0.008f).coerceAtMost(0.14f)
                val grow = 1f + 0.065f * lift.value
                val span = track.toPx().coerceAtLeast(size.width)
                scaleX = ((1f + stretch) * grow).coerceAtMost(span / size.width.coerceAtLeast(1f))
                scaleY = ((1f - stretch * 0.36f) * grow).coerceAtMost(faceHeight.toPx() / size.height.coerceAtLeast(1f))
                val place = if (rtl) places.size - 1 - position else position
                val half = (size.width * scaleX / 2f).coerceAtMost(span / 2f)
                val center = (span * (place + 0.5f) / places.size).coerceIn(half, span - half)
                translationX = center - size.width / 2f
            }.background(tint, CircleShape).border(0.75.dp, selectionRim, CircleShape))
    }
    Row(
        Modifier.fillMaxSize().padding(horizontal = inset).pointerInput(places.size, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val threshold = minOf(viewConfiguration.touchSlop, 4.dp.toPx())
                var over = -1
                var dragging = false
                var commit = false
                var lastTick = down.uptimeMillis
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.size != 1) break
                    if (!dragging) {
                        val delta = change.position - down.position
                        if (!change.pressed || change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis) break
                        if (kotlin.math.abs(delta.y) > threshold && kotlin.math.abs(delta.y) > kotlin.math.abs(delta.x)) break
                        if (kotlin.math.abs(delta.x) < threshold) continue
                        dragging = true
                        sliding = true
                    }
                    change.consume()
                    val hit = NavigationStyle.sweep(change.position.x, size.width.toFloat(), places.size, rtl)
                    if (hit != null) {
                        finger = hit.position
                        if (over >= 0 && hit.selected != over && change.uptimeMillis - lastTick >= 55L) {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentTick)
                            lastTick = change.uptimeMillis
                        }
                    }
                    over = hit?.selected ?: -1
                    if (!change.pressed) {
                        commit = true
                        break
                    }
                }
                if (dragging) {
                    sliding = false
                    releases++ // A fast swipe can start and finish within one frame.
                    if (commit && over != at && over in now.indices) now[over].open()
                }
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
        val ink = adaptiveNavigationInk().copy(alpha = if (on || names) 1f else 0.93f)
        val mark = Modifier.pressScale(source, 0.90f).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
        if (place.profile != null) {
            val diameter = if (names) 21.dp else if (LocalTelevision.current) 25.dp else 24.dp
            Box(mark.size(diameter).background(Color(0xFF788E9C), CircleShape), contentAlignment = Alignment.Center) {
                if (place.picture != null) com.streamtube.app.ui.components.Avatar(place.picture, diameter, name = place.profile)
                else Text(place.profile.take(1).uppercase(), color = Color.White, fontSize = if (names) 12.sp else 14.sp, lineHeight = 16.sp)
            }
        } else Icon(if (on) place.iconSelected else place.icon, null, mark.size(if (names) 22.dp else if (LocalTelevision.current) 26.dp else 24.dp), tint = ink)
        // The whole word where there is room for it.
        if (names) Text(if (room.value >= 98f * density.fontScale) place.label else place.short, Modifier.padding(top = 1.dp), color = ink, fontSize = if (room >= 68.dp) 13.sp else 12.sp, lineHeight = 16.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, letterSpacing = 0.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Two distinct targets. Moving them together keeps voice directly above search. */
@Composable
internal fun SeekButtons(away: Boolean, onSearch: () -> Unit, onVoice: () -> Unit, modifier: Modifier = Modifier) {
    // Separate, plate-free glyphs; each retains its full touch and accessibility region.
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
            .focusRing(SeekSquircle)
            .combinedClickable(interactionSource = source, indication = null, role = Role.Button, onLongClick = onHold, onLongClickLabel = if (onHold != null) "Search by voice" else null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // Opposite-contrast halo follows the actual vector stroke, not a rectangular backplate.
        // No Haze, render effect or sampling layer is needed for these two controls.
        val dark = NavigationStyle.mobilePalette(com.streamtube.app.ui.theme.StreamTubeTheme.extra.isDark, LocalSettings.current.amoled).dark
        val paint = NavigationStyle.mobileSeekInk(dark)
        val mark = Modifier.size(NavigationStyle.mobileSeekGlyphDp.dp)
        Icon(silhouette, null, mark, tint = Color(paint.outline))
        Icon(icon, null, mark, tint = Color(paint.foreground))
    }
}
