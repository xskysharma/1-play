package com.streamtube.app.ui.screens.tv

import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamtube.app.R
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.LocalContainer
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.Poster
import com.streamtube.app.ui.components.WovenIcon
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.screens.home.HomeTab
import com.streamtube.app.ui.screens.home.HomeViewModel
import com.streamtube.app.ui.theme.StreamTubeTheme
import com.streamtube.app.util.Format
import kotlin.math.ceil
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest

/** One line of the TV's side menu. */
class TvEntry(val key: String, val label: String, val woven: Int, val open: () -> Unit)

val TvRailWidth = 76.dp
val TvRailPinned = 196.dp

/** The side menu: stitched icons, which open out with their names as the remote reaches them. */
@Composable
internal fun TvRail(entries: List<TvEntry>, current: String?, modifier: Modifier = Modifier, transfers: TvTransfers, above: () -> Boolean, pinned: Boolean = false, edgeX: androidx.compose.ui.unit.Dp = 0.dp, edgeY: androidx.compose.ui.unit.Dp = 0.dp, here: FocusRequester = remember { FocusRequester() }, onLeave: () -> Unit = {}) {
    var reached by remember { mutableStateOf(false) }
    val open = reached || pinned
    val width by animateDpAsState(if (reached) 236.dp else if (pinned) TvRailPinned else TvRailWidth, spring(dampingRatio = 0.85f, stiffness = 420f), label = "rail")
    val page = MaterialTheme.colorScheme.background
    val lit = MaterialTheme.colorScheme.onSurface
    val glow = StreamTubeTheme.extra.glow
    // Every place fits on the screen, whatever the interface size.
    val lens = rememberTvLens()
    var onFirst by remember { mutableStateOf(false) }
    val row = ((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp - edgeY * 2 - 28.dp) / (entries.size + if (transfers.any) 1 else 0) - 5.dp).coerceIn(28.dp, 46.dp)
    Column(
        modifier.fillMaxHeight().width(edgeX + width + if (reached) 40.dp else 14.dp)
            .background(Brush.horizontalGradient(0f to page, 0.86f to page.copy(alpha = if (open) 0.985f else 0.86f), 1f to page.copy(alpha = 0f)))
            .onFocusChanged { reached = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.key == Key.DirectionUp && onFirst) { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) above(); true }
                else if (it.key != Key.DirectionRight) false else { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) onLeave(); true }
            }
            // Coming from the page, the remote lands on the place it is in.
            .focusRestorer(here).focusGroup()
            .padding(start = edgeX + 12.dp, top = edgeY + 14.dp, bottom = edgeY + 14.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).lensHost(lens, 16.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        entries.forEach { e ->
            val chosen = e.key == current
            var focused by remember { mutableStateOf(false) }
            val lift by animateFloatAsState(if (focused) 1.045f else 1f, spring(dampingRatio = 0.92f, stiffness = 500f), label = "railItem")
            Row(
                Modifier.width(width - 12.dp).height(row)
                    .then(if (chosen || (e === entries.first() && entries.none { it.key == current })) Modifier.focusRequester(here) else Modifier)
                    .onFocusChanged { focused = it.isFocused; if (e === entries.first()) onFirst = it.isFocused }.lensSpot(lens)
                    .clip(RoundedCornerShape(16.dp))
                    .drawBehind {
                        if (chosen && !focused) drawRect(Brush.horizontalGradient(glow.map { it.copy(alpha = 0.26f) }))
                    }
                    .border(1.5.dp, lit.copy(alpha = if (focused) 0.85f else 0f), RoundedCornerShape(16.dp))
                    .pressable(onClick = e.open, corner = 16.dp, highlight = false, ring = false)
                    .semantics { contentDescription = e.label; selected = chosen }
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WovenIcon(e.woven, minOf(34.dp, row - 6.dp), Modifier.graphicsLayer { scaleX = lift; scaleY = lift })
                AnimatedVisibility(open, enter = fadeIn(tween(160, delayMillis = 60)) + expandHorizontally(), exit = fadeOut(tween(60)) + shrinkHorizontally(tween(60))) {
                    Text(e.label, color = lensInk(focused, lit), fontWeight = if (focused || chosen) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 13.dp))
                }
            }
        }
        TvTransferEntry(transfers, open, row, Modifier.width(width - 12.dp))
    }
}

/** Compared by what it holds, so that a row which did not change is not drawn anew. */
@Immutable
private data class Shelf(val key: String, val title: String, val videos: List<VideoItem>, val loading: Boolean, val tab: HomeTab? = null)

// Reserve the rail and the focus halo, then fit a whole number of posters.
// Use the same width for skeletons and real cards so focus never jumps on load.
internal fun tvShelfWidth(usable: Dp, preferred: Dp, gap: Dp = 20.dp): Dp {
    val available = usable.coerceAtLeast(1.dp)
    val count = ceil((available + gap) / (preferred + gap)).toInt().coerceAtLeast(1)
    return minOf(preferred, (available - gap * (count - 1)) / count)
}

/** The TV's Home: the chosen video fills the top of the screen, and every topic has a row of its own. */
@Composable
fun TvHomeScreen(active: Boolean = true, barOnTop: Boolean = false, spare: Int = 0, onSpared: () -> Unit = {}, walking: () -> Boolean = { false }, inPage: Boolean = false, toDock: () -> Boolean = { false }, toMenu: () -> Unit = {}) {
    val c = LocalContainer.current
    val vm: HomeViewModel = viewModel { HomeViewModel(c) }
    val settings = LocalSettings.current
    val filter by vm.filter.collectAsState()
    val progress by vm.progress.collectAsState()
    val unfinished by vm.unfinished.collectAsState()
    val tabs = if (settings.hideExplore) vm.tabs.take(2) else vm.tabs
    val lists = tabs.map { it to vm.pager(it).state.collectAsState().value }
    // One after another, so that the first row is never held up by the others.
    LaunchedEffect(tabs.size) { tabs.forEach { vm.pager(it).load(); delay(350) } }
    val goOn = stringResource(R.string.home_continue)
    val names = tabs.map { if (it == HomeTab.ForYou) stringResource(R.string.tv_for_you) else stringResource(it.label) }
    val shelves = remember(unfinished, lists, filter, goOn, names) { buildList {
        if (unfinished.isNotEmpty()) add(Shelf("continue", goOn, unfinished, false))
        lists.forEachIndexed { i, (tab, state) ->
            val videos = (filter?.apply(state.items, allowShorts = false) ?: state.items).filterIsInstance<VideoItem>()
                // Upright clips of up to a minute come as ordinary videos in some lists.
                .filter { !it.isShort && (it.isLive || it.durationSec !in 1..61) }
            if (videos.isNotEmpty() || (state.loading && !state.loaded)) add(Shelf(tab.toString(), names[i], videos, state.loading, tab))
        }
    } }
    val failed = shelves.isEmpty() && lists.all { it.second.loaded || it.second.error != null }
    // The dial also uses local Watch Later and history when Home is offline.
    var sparing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(spare) { if (spare > 0) { sparing = true; onSpared() } }
    if (sparing) com.streamtube.app.ui.components.SparePanel(vm.homeVideos(), progress) { sparing = false }
    if (failed) return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!barOnTop) TvPill("Time to spare", Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 40.dp).background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f), RoundedCornerShape(21.dp)), Icons.Rounded.HourglassTop) { sparing = true }
        com.streamtube.app.ui.components.ErrorState(lists.firstNotNullOfOrNull { it.second.error } ?: stringResource(R.string.home_empty), onRetry = { tabs.forEach { vm.pager(it).load(refresh = true) } })
    }

    var shown by remember { mutableStateOf<VideoItem?>(null) }
    var reached by remember { mutableStateOf<VideoItem?>(null) }
    // The big picture follows once the remote rests, so moving fast stays smooth.
    val context = androidx.compose.ui.platform.LocalContext.current
    val lowMemory = remember(context) {
        context.getSystemService(android.app.ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass in 1..128 } == true
    }
    LaunchedEffect(settings.tvHero, active, lowMemory) {
        // Don't fetch decorative artwork when disabled, or over a playing video:
        // the player gets memory, network bandwidth and decoder time first.
        if (!settings.tvHero || !active) return@LaunchedEffect
        snapshotFlow { reached }.collectLatest {
            if (it == null) return@collectLatest
            delay(if (lowMemory) 500 else 320)
            if (!lowMemory) {
                val screen = context.resources.displayMetrics
                val (w, h) = tvHeroDecodeSize(screen.widthPixels, screen.heightPixels, false)
                kotlinx.coroutines.withTimeoutOrNull(1_200) { runCatching {
                    coil3.SingletonImageLoader.get(context).execute(coil3.request.ImageRequest.Builder(context).data(it.thumbnail).size(w, h).build())
                } }
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            shown = it
        }
    }
    val opening = shelves.firstNotNullOfOrNull { it.videos.firstOrNull() }
    val first = remember { FocusRequester() }
    val firstShelf = shelves.firstOrNull { it.videos.isNotEmpty() }?.key
    val ready = firstShelf != null
    // Only while Home is in front: the open player keeps the remote to itself.
    // And only once: coming back from a video, the remote stays where it was.
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(firstShelf, active) {
        if (ready && active && !landed) {
            // Not while somebody is walking along the menu.
            if (walking()) { landed = true; return@LaunchedEffect }
            repeat(5) {
                androidx.compose.runtime.withFrameNanos { }
                if (walking()) { landed = true; return@LaunchedEffect }
                if (runCatching { first.requestFocus() }.getOrDefault(false)) {
                    landed = true
                    return@LaunchedEffect
                }
                delay(40)
            }
        }
    }

    // Back leads to the video that plays below, if there is one, and then up to the menu, wherever in the rows the remote is.
    val rows = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.activity.compose.BackHandler(inPage) { if (!toDock()) toMenu() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val bar = if (barOnTop) TvBarHeight else 0.dp
        val available = maxWidth - LocalTvRail.current - 22.dp - 24.dp
        val textScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val rowSpace = 64.dp + 56.dp * textScale
        val limit = ((maxHeight - bar - rowSpace) * 16f / 9f).coerceAtLeast(112.dp)
        val tile = tvShelfWidth(available, minOf(tvCardWidth(settings), limit))
        val heroRoom = minOf(maxHeight * 0.50f, maxHeight - (tile * 9f / 16f + rowSpace))
        val showHero = settings.tvHero && heroRoom >= bar + 64.dp * textScale
        val top = if (showHero) heroRoom else bar + 4.dp
        if (showHero) TvHero({ shown ?: opening }, Modifier.fillMaxWidth().height(maxHeight * 0.68f), top, bar, artwork = active, lowMemory = lowMemory)
        // A row the remote reaches moves up until its title is at the top; within a row Android's own TV rule stays.
        val within = LocalBringIntoViewSpec.current
        val titleRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 34.dp.toPx() }
        val byRow = remember(titleRoom) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = offset - titleRoom
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides byRow) { LazyColumn(
            Modifier.fillMaxSize().padding(top = top).focusRestorer().focusGroup(),
            state = rows,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 60.dp),
        ) {
            items(shelves, key = { it.key }) { s ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides within) {
                    TvShelf(s, tile, progress, if (s.key == firstShelf) first else null, more = { s.tab?.let { vm.pager(it).loadMore() } }) { reached = it }
                }
            }
            // The videos to go on with come from this TV: that nothing else could be loaded is said below them.
            if (shelves.all { it.key == "continue" } && lists.all { it.second.error != null }) item(key = "failed") {
                Row(Modifier.padding(start = LocalTvRail.current + 22.dp, top = 10.dp, end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvPill("Try again", icon = Icons.Outlined.Refresh) { tabs.forEach { vm.pager(it).load(refresh = true) } }
                    Text(lists.firstNotNullOfOrNull { it.second.error }.orEmpty(), Modifier.padding(start = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        } }
        if (!barOnTop) TvPill("Time to spare", Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 40.dp).background(MaterialTheme.colorScheme.background.copy(alpha = 0.72f), RoundedCornerShape(21.dp)), Icons.Rounded.HourglassTop) { sparing = true }
        // Rows end softly above the video at the foot of the page.
        val wall = LocalTvWallpaper.current
        if (!active && wall != null) TvMelt(wall, androidx.compose.ui.platform.LocalWindowInfo.current.containerSize, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(40.dp))
        else if (!active) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
    }
}

@Composable
private fun TvHero(chosen: () -> VideoItem?, modifier: Modifier, textHeight: Dp, menuHeight: Dp, artwork: Boolean, lowMemory: Boolean) {
    val video = chosen()
    val page = MaterialTheme.colorScheme.background
    val glow = StreamTubeTheme.extra.glow
    val wall = LocalTvWallpaper.current
    Box(modifier) {
        // Only the picture fades from one to the next; the shades over it are drawn once.
        if (artwork) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val screen = context.resources.displayMetrics
            val (w, h) = tvHeroDecodeSize(screen.widthPixels, screen.heightPixels, lowMemory)
            val image = Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(0.72f)
                .then(if (wall != null && !lowMemory) Modifier.runsOut(menuHeight) else Modifier)
            @Composable fun Picture(url: String?, modifier: Modifier) {
                if (url != null) {
                    val request = remember(url, w, h) {
                        coil3.request.ImageRequest.Builder(context).data(url).size(w, h).build()
                    }
                    coil3.compose.AsyncImage(model = request, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        filterQuality = if (lowMemory) androidx.compose.ui.graphics.FilterQuality.Medium else androidx.compose.ui.graphics.FilterQuality.High,
                        modifier = modifier)
                }
            }
            // Weak TV hardware holds a single bounded bitmap, never two
            // crossfade frames or an off-screen wallpaper-masking buffer.
            if (lowMemory) Picture(video?.thumbnail, image)
            else Crossfade(video?.thumbnail, image, animationSpec = tween(420), label = "hero") { t ->
                Picture(t, Modifier.fillMaxSize())
            }
        }
        val shades = remember(page, glow) {
            listOf(
                Brush.horizontalGradient(0f to page, 0.28f to page, 0.62f to page.copy(alpha = 0.35f), 1f to page.copy(alpha = 0.05f)),
                // The menu stays readable over a bright picture.
                Brush.verticalGradient(0f to page.copy(alpha = 0.86f), 0.32f to page.copy(alpha = 0.82f), 0.52f to Color.Transparent),
                Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 0.9f to page),
                Brush.radialGradient(listOf(glow.first().copy(alpha = 0.16f), Color.Transparent), center = androidx.compose.ui.geometry.Offset.Zero, radius = 900f),
            )
        }
        // On the wallpaper the picture itself runs out instead, so nothing dark lies over the colours.
        if (wall == null || lowMemory) Box(Modifier.fillMaxSize().drawBehind { shades.forEach { drawRect(it) } })
        video.let { v ->
            // With a large interface there is only room for the name and its line, clear of the bar.
            val room = (textHeight - menuHeight) / androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val tight = room < (if (v?.isLive == true) 148.dp else 120.dp)
            Box(Modifier.fillMaxSize()) {
                if (v != null) Column(Modifier.height(textHeight).fillMaxWidth(0.56f).padding(start = LocalTvRail.current + 22.dp, bottom = if (tight) 8.dp else 16.dp), verticalArrangement = Arrangement.Bottom) {
                    if (v.isLive && !tight) Text(stringResource(R.string.meta_live_badge), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFE5173F)).padding(horizontal = 8.dp, vertical = 3.dp))
                    Text(v.title.replace('\n', ' '), color = MaterialTheme.colorScheme.onBackground, fontSize = if (tight) 22.sp else 27.sp, lineHeight = if (tight) 27.sp else 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = if (tight) 1 else ((room - (if (v.isLive) 110.dp else 82.dp)) / 32.dp).toInt().coerceIn(1, 3), overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = if (tight) 0.dp else 8.dp))
                    val res = androidx.compose.ui.platform.LocalContext.current.resources
                    Row(Modifier.padding(top = if (tight) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvQuality.known(LocalContainer.current, v.id).let { if (it > 0) QualityTag(it, Modifier.padding(end = 10.dp), large = true) }
                    Text(
                        Format.meta(v.channelName, if (v.viewCount < 0) null else if (v.isLive) Format.watching(res, v.viewCount) else Format.views(res, v.viewCount), Format.uploadTime(res, v.uploadedAt, v.uploadedText), Format.duration(v.durationSec)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    }
                    if (!tight) Text("OK plays  •  hold OK for more", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun TvShelf(shelf: Shelf, tile: Dp, progress: Map<String, Float>, first: FocusRequester?, more: () -> Unit, onReach: (VideoItem) -> Unit) = Column(Modifier.padding(bottom = 12.dp)) {
    val actions = LocalActions.current
    Text(shelf.title, color = MaterialTheme.colorScheme.onBackground, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = LocalTvRail.current + 22.dp, bottom = 2.dp))
    LazyRow(
        Modifier.padding(start = LocalTvRail.current + 6.dp, end = 8.dp).focusRestorer().focusGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (shelf.videos.isEmpty() && shelf.loading) items(5) {
            Box(Modifier.width(tile).aspectRatio(16f / 9f).clip(RoundedCornerShape(if (LocalSettings.current.roundedThumbnails) 20.dp else 0.dp)).background(StreamTubeTheme.extra.skeleton))
        }
        items(shelf.videos.size, key = { shelf.videos[it].id }) { i ->
            val v = shelf.videos[i]
            if (i >= shelf.videos.size - 4) LaunchedEffect(shelf.videos.size) { more() }
            TvCard(v, progress[v.id] ?: 0f, Modifier.then(if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier), width = tile, onReach = { onReach(v) }) {
                actions.playVideo(v, shelf.videos, shelf.title)
            }
        }
    }
}
