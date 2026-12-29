package com.streamtube.app.ui.screens.tv

import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.navigationSurface

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.theme.StreamTubeTheme
import kotlinx.coroutines.delay

/** How much of the top of a page the bar takes. */
val TvBarHeight = 66.dp

/** What a page keeps free at the left while the bar is at the top. */
val TvBarGutter = 26.dp

/** A place in the top bar: with its name in the middle, as an icon alone at either end. */
class TvPlace(val key: String, val label: String, val icon: ImageVector, val open: () -> Unit)

/**
 * The TV's places along the top, so the page below has the whole width: the tools in a pane of glass, the pages by
 * name, and what concerns the app in a second pane. Up from a page leads here, down leads back, and the remote
 * lands on the place it is in. While something downloads, up once more leads to its capsule.
 */
@Composable
internal fun TvBar(
    before: List<TvPlace>, places: List<TvPlace>, after: List<TvPlace>, current: String?, modifier: Modifier,
    here: FocusRequester, transfers: TvTransfers, above: () -> Boolean, edgeX: Dp = 0.dp, edgeY: Dp = 0.dp, onLeave: () -> Unit,
) {
    val page = MaterialTheme.colorScheme.background
    val glass = LocalTvWallpaper.current != null
    val lens = rememberTvLens()
    val kept = places.filterNot { it.key == "downloads" }
    val download = places.firstOrNull { it.key == "downloads" }
    // Stable directional order independent of the visual widths of icons,
    // selected labels, or the scaling on smaller screens.
    val ordered = (before + kept + after + listOfNotNull(download)).map { it.key }
    val landing = current?.takeIf { it in ordered } ?: kept.firstOrNull()?.key ?: ordered.firstOrNull()
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val requesters = remember(ordered) { ordered.associateWith { FocusRequester() } }
    fun target(key: String): FocusRequester = if (key == landing) here else requesters.getValue(key)
    fun Modifier.at(key: String): Modifier {
        val index = ordered.indexOf(key)
        return focusRequester(target(key)).focusProperties {
            left = ordered.getOrNull(index + if (rtl) 1 else -1)?.let(::target) ?: FocusRequester.Cancel
            right = ordered.getOrNull(index + if (rtl) -1 else 1)?.let(::target) ?: FocusRequester.Cancel
        }
    }
    var inBar by remember { mutableStateOf(false) }
    BoxWithConstraints(
        modifier.fillMaxWidth().height(edgeY + TvBarHeight + 14.dp)
            .then(if (glass) Modifier else Modifier.background(Brush.verticalGradient(0f to page.copy(alpha = 0.94f), 0.6f to page.copy(alpha = 0.76f), 1f to page.copy(alpha = 0f))))
            .onFocusChanged { inBar = it.hasFocus }
            .onPreviewKeyEvent {
                val first = it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0
                when (it.key) {
                    Key.DirectionDown -> { if (first) onLeave(); true }
                    Key.DirectionUp -> { if (first && !above() && transfers.any && download != null) runCatching { target(download.key).requestFocus() }; true }
                    else -> false
                }
            }
            // The remote always lands on the place it is in, not on the button it used last.
            .focusProperties { onEnter = { runCatching { here.requestFocus() } } }.focusGroup(),
    ) {
        val room = maxWidth - edgeX * 2
        // With a large interface the pages are icons too, all but the open one; they say their names to the remote.
        val compact = room < 760.dp
        com.streamtube.app.ui.theme.DarkOverlay {
            Row(
                // One pane of glass across the top, and one light that glides along it.
                Modifier.padding(start = edgeX + 22.dp, end = edgeX + 22.dp, top = edgeY + 9.dp).fillMaxWidth().height(52.dp).navigationSurface(RoundedCornerShape(26.dp), LocalSettings.current.glassBar)
                    .lensHost(lens).padding(horizontal = 18.dp).fits(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.streamtube.app.ui.components.AppLogo(
                    Modifier.padding(end = 16.dp).semantics(mergeDescendants = true) { contentDescription = "1-play" },
                    premium = true, under = true,
                )
                Spacer(Modifier.weight(1f))
                // The remote goes left from Home to Time to spare, Search and Now playing.
                BarPane(glass) { before.forEach { TvBarIcon(lens, it, it.key == current, Modifier.at(it.key)) } }
                Spacer(Modifier.width(8.dp))
                kept.forEach { p ->
                    val chosen = p.key == current
                    val m = Modifier.at(p.key)
                    if (compact && !chosen) TvBarIcon(lens, p, false, m) else TvBarName(lens, p, chosen, m)
                }
                Spacer(Modifier.width(8.dp)); Spacer(Modifier.weight(1f))
                BarPane(glass) {
                    after.forEach { TvBarIcon(lens, it, it.key == current, Modifier.at(it.key)) }
                    if (download != null) Box {
                        var reached by remember { mutableStateOf(false) }
                        TvTransferCapsule(transfers, Modifier.at("downloads").lensSpot(lens), current == "downloads", { reached = it }, download.open)
                        if (reached) Tip(if (transfers.any) transfers.title() else download.label, toEnd = transfers.any)
                        else if (inBar && transfers.any) Tip("Press up", toEnd = true)
                    }
                }
                if (room >= 1010.dp) TvClock(Modifier.padding(start = 16.dp))
            }
        }
    }
}

/** Never wider than there is room: what doesn't fit is drawn a little smaller, so nothing is ever cut off. */
internal fun Modifier.fits() = layout { inner, limits ->
    val wants = inner.maxIntrinsicWidth(limits.maxHeight)
    val scale = if (wants > limits.maxWidth) limits.maxWidth.toFloat() / wants else 1f
    val placed = inner.measure(limits.copy(minWidth = maxOf(wants, limits.maxWidth), maxWidth = maxOf(wants, limits.maxWidth)))
    layout(limits.maxWidth, placed.height) {
        placed.placeWithLayer(0, 0) { scaleX = scale; scaleY = scale; transformOrigin = TransformOrigin(0f, 0.5f) }
    }
}

/** One pane of glass under a few icons. */
@Composable
private fun BarPane(glass: Boolean, content: @Composable RowScope.() -> Unit) {
    val rim = androidx.compose.ui.graphics.Color.White
    val dark = StreamTubeTheme.extra.isDark
    Row(
        Modifier.height(44.dp).then(
            Modifier.background(rim.copy(alpha = if (glass) 0.09f else if (dark) 0.07f else 0.05f), CircleShape).border(1.dp, rim.copy(alpha = 0.12f), CircleShape)
        ).padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = content,
    )
}

@Composable
private fun TvBarName(lens: TvLens, p: TvPlace, chosen: Boolean, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val ink = androidx.compose.ui.graphics.Color.White
    val glow = StreamTubeTheme.extra.glow
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.lensSpot(lens).height(38.dp).clip(CircleShape)
            .drawBehind {
                if (chosen && !focused) {
                    drawRect(ink.copy(alpha = 0.10f))
                    // A short line of the accent's light says which page is open.
                    val w = 18.dp.toPx(); val h = 2.5.dp.toPx()
                    drawRoundRect(Brush.horizontalGradient(glow, size.width / 2 - w / 2, size.width / 2 + w / 2), androidx.compose.ui.geometry.Offset(size.width / 2 - w / 2, size.height - h - 4.dp.toPx()), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
                }
            }
            .border(1.5.dp, ink.copy(alpha = if (focused) 0.90f else 0f), CircleShape)
            .pressable(onClick = p.open, corner = 19.dp, highlight = false, ring = false)
            .semantics { contentDescription = p.label; selected = chosen }.padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // One weight for all: names that grew bold would push the others about.
        Text(p.label, color = lensInk(focused, ink.copy(alpha = if (chosen) 1f else 0.86f)), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun TvBarIcon(lens: TvLens, place: TvPlace, chosen: Boolean, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val grow = animateFloatAsState(if (focused) 1.04f else 1f, spring(dampingRatio = 0.92f, stiffness = 520f), label = "barIcon")
    val ink = androidx.compose.ui.graphics.Color.White
    val rest = ink.copy(alpha = 0.92f)
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier.onFocusChanged { focused = it.isFocused }.lensSpot(lens).graphicsLayer { scaleX = grow.value; scaleY = grow.value }.size(38.dp).clip(CircleShape)
                .drawBehind { if (chosen && !focused) drawRoundRect(ink, androidx.compose.ui.geometry.Offset(size.width / 2 - 5.dp.toPx(), size.height - 4.dp.toPx()), androidx.compose.ui.geometry.Size(10.dp.toPx(), 2.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())) }
                .border(1.5.dp, ink.copy(alpha = if (focused) 0.90f else 0f), CircleShape)
                .pressable(onClick = place.open, corner = 19.dp, highlight = false, ring = false).semantics { contentDescription = place.label; selected = chosen },
            contentAlignment = Alignment.Center,
        ) { Icon(place.icon, null, Modifier.size(22.dp), tint = lensInk(focused, rest)) }
        if (focused) Tip(place.label)
    }
}

/** The name of what the remote is on, just below it. It takes no room, so nothing moves. */
@Composable
internal fun BoxScope.Tip(text: String, toEnd: Boolean = false) {
    if (text.isBlank()) return
    Text(
        text, Modifier.align(if (toEnd) Alignment.BottomEnd else Alignment.BottomCenter).layout { inner, _ ->
            val p = inner.measure(Constraints(maxWidth = 280.dp.roundToPx()))
            layout(0, 0) { p.place(if (toEnd) -p.width else -p.width / 2, 7.dp.roundToPx()) }
        }.background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(9.dp)).border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), RoundedCornerShape(9.dp)).padding(horizontal = 9.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun TvClock(modifier: Modifier, ink: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)) {
    val format = android.text.format.DateFormat.getTimeFormat(androidx.compose.ui.platform.LocalContext.current)
    val now by produceState(format.format(java.util.Date())) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000 + 50); value = format.format(java.util.Date()) }
    }
    Text(now, modifier, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
}
