package com.streamtube.app.ui.components

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import com.streamtube.app.data.db.DownloadEntity
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.widthIn

import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.R
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.NavigationStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A screen whose header slides away while scrolling down and comes back on any scroll up,
 * then settles fully shown or hidden, like YouTube's top bar.
 */
@Composable
fun HideOnScrollScaffold(
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    var headerHeight by remember { mutableIntStateOf(0) }
    // Written straight from the scroll: a coroutine for each of its steps came a frame late and cost one.
    var offset by remember { mutableFloatStateOf(0f) }
    // A finger that takes over ends the settling: whoever came last moves the header.
    val turn = remember { intArrayOf(0) }
    suspend fun settle(to: Float) {
        val mine = ++turn[0]
        androidx.compose.animation.core.animate(offset, to, animationSpec = tween(180)) { v, _ -> if (turn[0] == mine) offset = v }
    }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                turn[0]++
                offset = (offset + available.y).coerceIn(-headerHeight.toFloat(), 0f)
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val h = headerHeight.toFloat()
                if (offset != 0f && offset != -h) settle(if (offset < -h / 2) -h else 0f)
                return Velocity.Zero
            }
        }
    }
    // Tapping the current tab again scrolls to the top: bring the header back too.
    val reselect = com.streamtube.app.ui.LocalTabReselect.current
    androidx.compose.runtime.LaunchedEffect(reselect) { reselect.collect { settle(0f) } }
    val density = LocalDensity.current
    Box(modifier.fillMaxSize().nestedScroll(connection)) {
        val top = with(density) { headerHeight.toDp() }
        val backdrop = LocalNavigationBackdrop.current
        // Keep the scroll subtree at the same composition position when
        // capture is enabled/disabled, including the moment a player opens.
        Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.hazeSource(backdrop) else Modifier)) {
            content(PaddingValues(top = top))
        }
        Box(
            Modifier.fillMaxWidth()
                .offset { IntOffset(0, offset.roundToInt()) }
                .onSizeChanged { headerHeight = it.height }
                .background(MaterialTheme.colorScheme.background).pageLight()
        ) { header() }
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.background).pageLight())
    }
}

@Composable
internal fun PlayMark(modifier: Modifier = Modifier) {
    // Crop the adaptive icon's 1080-unit canvas to the original 696-unit badge.
    Box(modifier.clip(RoundedCornerShape(24)).background(Color.Black)) {
        Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_background),
            contentDescription = null, modifier = Modifier.fillMaxSize().scale(1080f / 696f))
    }
}

@Composable
fun AppLogo(modifier: Modifier = Modifier, premium: Boolean = false, under: Boolean = true) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        PlayMark(Modifier.size(32.dp))
        Spacer(Modifier.width(6.dp))
        // On a TV the badge stands under the name: the bar beside it is full.
        androidx.compose.foundation.layout.Column {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) { append("1-") }
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) { append("play") }
                },
                fontSize = 19.sp, lineHeight = if (under) 21.sp else androidx.compose.ui.unit.TextUnit.Unspecified, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
            )
            if (premium) PremiumBadge(Modifier.padding(start = 1.dp), small = true)
        }

    }
}

/** "Premium" on rose glass, beside the app's name. */
@Composable
fun PremiumBadge(modifier: Modifier = Modifier, small: Boolean = false) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val body = androidx.compose.runtime.remember(dark) { Brush.verticalGradient(if (dark) listOf(Color(0xFF51323D), Color(0xFF31212A)) else listOf(Color(0xFFFFF5F8), Color(0xFFF4DFE8))) }
    val edge = androidx.compose.runtime.remember(dark) { Brush.verticalGradient(if (dark) listOf(Color(0xCCA87E90), Color(0x557A485C)) else listOf(Color(0xFFFFFFFF), Color(0xFFE7CCD8))) }
    Text(
        "Premium", fontSize = if (small) 10.sp else 13.sp, lineHeight = if (small) 12.sp else 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.1.sp, maxLines = 1, softWrap = false,
        color = if (dark) Color(0xFFF6F0FF) else Color(0xFF2B1D26),
        modifier = modifier.background(body, CircleShape).border(1.dp, edge, CircleShape).padding(horizontal = if (small) 8.dp else 12.dp, vertical = if (small) 1.5.dp else 4.dp),
    )
}

/** Shows [content] only where the row has room for all of it: a narrow phone keeps its name and buttons whole. */
@Composable
private fun WhereItFits(modifier: Modifier, content: @Composable () -> Unit) = androidx.compose.ui.layout.Layout(content, modifier) { parts, limits ->
    val placed = parts.map { it.measure(androidx.compose.ui.unit.Constraints()) }
    val across = placed.sumOf { it.width }
    layout(limits.maxWidth, placed.maxOfOrNull { it.height } ?: 0) { if (across <= limits.maxWidth) placed.forEach { it.placeRelative(0, 0) } }
}

/** Top bar of the four main tabs: logo, search and settings. */
@Composable
fun MainTopBar(extraActions: @Composable RowScope.() -> Unit = {}) {
    val actions = LocalActions.current
    val navGlass = com.streamtube.app.ui.LocalSettings.current.glassBar
    val backdrop = LocalNavigationBackdrop.current
    val navInk = adaptiveNavigationInk()
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).height(60.dp).padding(horizontal = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 320) 4.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val downloads by com.streamtube.app.ui.LocalContainer.current.downloads.downloads.collectAsState(emptyList())
        val active = downloads.filter { it.status == DownloadEntity.RUNNING || it.status == DownloadEntity.MERGING }
        Box(Modifier.weight(1f)) {
            if (active.isEmpty()) AppLogo(Modifier.fillMaxWidth(), premium = true, under = true)
            else Row(Modifier.navigationSurface(CircleShape, navGlass, adaptivePhone = true).clickable { actions.openDownloads() }
                .animateContentSize().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(com.streamtube.app.ui.icons.AppIcons.Download, "Active downloads", Modifier.size(18.dp), tint = navInk)
                val percent = (100 * active.map { it.progress.coerceIn(0f, 1f) }.average()).toInt()
                Text("  ${active.size} · $percent%", color = navInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        extraActions()
        if (com.streamtube.app.ui.LocalSettings.current.incognito) {
            val c = com.streamtube.app.ui.LocalContainer.current
            IconButton(onClick = {
                c.scope.launch { c.settings.set(com.streamtube.app.data.prefs.K.incognito, false) }
                actions.toast("Incognito is off")
            }, modifier = Modifier.size(48.dp).navigationSurface(CircleShape, navGlass, adaptivePhone = true)) {
                Icon(Icons.Outlined.VisibilityOff, "Incognito is on. Turn it off", tint = navInk)
            }
        }
        // Search and the microphone are in the bar at the foot of the screen.
        val television = com.streamtube.app.ui.LocalTelevision.current
        val actionFace = if (television) 50.dp else NavigationStyle.mobileActionFaceDp.dp
        val shape = androidx.compose.foundation.shape.CircleShape
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val current by rememberUpdatedState(actions)
        var over by remember { mutableIntStateOf(-1) }
        var finger by remember { mutableFloatStateOf(Float.NaN) }
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        val selectionInk = adaptiveNavigationSelection()
        val island = Modifier.pointerInput(rtl) {
            fun follow(x: Float) {
                val margin = 3.dp.toPx()
                val hit = NavigationStyle.sweep(x - margin, size.width - margin * 2, 4, rtl)
                if (hit == null) { over = -1; finger = Float.NaN; return }
                if (over >= 0 && hit.selected != over) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                over = hit.selected
                finger = hit.position
            }
            fun clear() { over = -1; finger = Float.NaN }
            detectHorizontalDragGestures(
                onDragStart = { follow(it.x) },
                onDragCancel = ::clear,
                onDragEnd = {
                    val target = over
                    clear()
                    when (target) {
                        0 -> current.openDownloads()
                        1 -> current.moveChannels()
                        2 -> current.openNotices()
                        3 -> current.openSettings()
                    }
                }
            ) { change, _ -> change.consume(); follow(change.position.x) }
        }.drawBehind {
            // Pointer state is only read here, not animated separately for every crossed icon.
            val pos = finger
            if (pos.isFinite()) {
                val margin = 3.dp.toPx()
                val w = ((size.width - margin * 2) / 4).coerceAtLeast(0f)
                val at = if (rtl) 3f - pos else pos
                val h = (actionFace.toPx() - 4.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(selectionInk, Offset(margin + at * w, (size.height - h) / 2), Size(w, h), CornerRadius(h / 2))
            }
        }
        Box(Modifier.height(if (television) 50.dp else NavigationStyle.mobileActionTouchDp.dp)) {
            // Exact same four 48dp action cells and sweep track; only the visible shell is slimmer.
            val face = Modifier.align(Alignment.Center).width((48 * 4 + 6).dp).height(actionFace)
                .shadow(3.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = .25f),
                    spotColor = Color.Black.copy(alpha = .28f))
            ClearPane(face, shape, actionFace / 2, backdrop) {
                Row(Modifier.height(if (television) 50.dp else NavigationStyle.mobileActionTouchDp.dp).then(island).padding(horizontal = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { actions.openDownloads() }, Modifier.size(48.dp)) { Icon(com.streamtube.app.ui.icons.AppIcons.Download, "Downloads", Modifier.glassInk().size(if (television) 23.dp else 21.dp), tint = navInk) }
                    IconButton(onClick = { actions.moveChannels() }, Modifier.size(48.dp)) { Icon(Icons.Outlined.QrCodeScanner, "Move channels by QR code", Modifier.glassInk().size(if (television) 22.dp else 20.dp), tint = navInk) }
                    NoticeBell()
                    IconButton(onClick = { actions.openSettings() }, Modifier.size(48.dp)) { Icon(Icons.Outlined.Settings, stringResource(R.string.action_settings), Modifier.glassInk().size(if (television) 22.dp else 20.dp), tint = navInk) }
                }
            }
        }
    }
}

/** The way to the notification centre: how many are new, and a ring that fills while an update is fetched. */
@Composable
private fun NoticeBell() {
    val navInk = adaptiveNavigationInk()
    val c = com.streamtube.app.ui.LocalContainer.current
    val actions = LocalActions.current
    val news by androidx.compose.runtime.remember { c.notices.unread }.collectAsState(0)
    val update by c.updater.state.collectAsState()
    val available = update is com.streamtube.app.data.update.UpdateState.Available ||
        update is com.streamtube.app.data.update.UpdateState.Ready
    val getting = update as? com.streamtube.app.data.update.UpdateState.Downloading
    val accent = MaterialTheme.colorScheme.primary
    val track = navInk.copy(alpha = 0.20f)
    IconButton(onClick = { actions.openNotices() }, Modifier.size(48.dp)) {
        Box(
            Modifier.size(34.dp).drawBehind {
                if (getting == null) return@drawBehind
                val line = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                val at = Offset(1.dp.toPx(), 1.dp.toPx()); val room = androidx.compose.ui.geometry.Size(size.width - at.x * 2, size.height - at.y * 2)
                drawArc(track, 0f, 360f, false, at, room, style = line)
                drawArc(accent, -90f, 360f * getting.progress.coerceAtLeast(0.02f), false, at, room, style = line)
            },
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (news > 0) Icons.Filled.Notifications else Icons.Outlined.Notifications, if (news > 0) "Notifications, $news new" else if (available) "Notifications, update available" else "Notifications", Modifier.glassInk().size(if (getting != null) 18.dp else if (com.streamtube.app.ui.LocalTelevision.current) 22.dp else 20.dp), tint = navInk)
            if (available && news == 0) Box(Modifier.align(Alignment.TopEnd).size(10.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(accent))
            if (news > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-1).dp).defaultMinSize(16.dp, 16.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(accent).padding(horizontal = 4.dp).clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) { Text(if (news > 99) "99+" else "$news", color = MaterialTheme.colorScheme.onPrimary, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** Top bar of secondary pages: back arrow, title and actions. */
@Composable
fun BackTopBar(title: String, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val app = LocalActions.current
    // The remote has its own Back key.
    if (com.streamtube.app.ui.LocalTelevision.current) return com.streamtube.app.ui.screens.tv.TvHeader(title, subtitle, actions)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(62.dp).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { app.back() }, Modifier.size(48.dp).navigationSurface(CircleShape, com.streamtube.app.ui.LocalSettings.current.glassBar, adaptivePhone = true)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = adaptiveNavigationInk()) }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = if (subtitle == null) MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.7).sp) else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        actions()
    }
}

@Composable
internal fun PlayIdentity() {
    PlayMark(Modifier.size(112.dp))
    Spacer(Modifier.height(14.dp))
    Text("1-play", fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1).sp, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(6.dp))
    PremiumBadge()
}

@Composable
internal fun WelcomeToPlay(onContinue: () -> Unit) {
    val tv = com.streamtube.app.ui.LocalTelevision.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onContinue) {
        val colours = MaterialTheme.colorScheme
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(30.dp)
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(shape)
                .background(Brush.verticalGradient(listOf(
                    androidx.compose.ui.graphics.lerp(colours.surface, colours.primary, .065f),
                    colours.surface)))
                .border(1.dp, colours.onSurface.copy(alpha = .13f), shape)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
        ) {
            PlayIdentity()
            Text("A new home for YouTube", style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = colours.onSurface,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text("BBM-Tube is now 1-play", color = colours.onSurface, fontWeight = FontWeight.SemiBold)
            Text("If you’ve updated, your subscriptions, playlists and settings are still here. You can keep watching without an account.", color = colours.onSurfaceVariant)
            Text(if (tv) "Choose the microphone in the top menu to search by voice. Open Downloads to manage saved videos."
                else "Use the microphone above Search to find videos by voice. Tap the download bar to see your transfers.",
                color = colours.onSurfaceVariant)
            androidx.compose.material3.Button(onClick = onContinue, modifier = Modifier.fillMaxWidth().focusRequester(focus)) {
                Text("Continue", fontWeight = FontWeight.Bold)
            }
        }
        if (tv) androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    }
}
