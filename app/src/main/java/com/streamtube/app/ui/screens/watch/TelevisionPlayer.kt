package com.streamtube.app.ui.screens.watch

import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Forum
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.data.innertube.QualityBadges
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.player.PlayerManager
import com.streamtube.app.player.PlayerState
import com.streamtube.app.player.Progress
import com.streamtube.app.player.TrackOption
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.screens.tv.TvCard
import com.streamtube.app.ui.screens.tv.TvChannel
import com.streamtube.app.ui.screens.tv.TvClock
import com.streamtube.app.ui.screens.tv.TvPane
import com.streamtube.app.ui.screens.tv.TvRound
import com.streamtube.app.ui.screens.tv.fits
import com.streamtube.app.ui.theme.StreamTubeTheme
import com.streamtube.app.util.Format
import com.streamtube.app.util.speed
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun remoteSeekMs(code: Int, repeat: Int): Long {
    val direction = when (code) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> -1
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 1
        else -> return 0
    }
    // Held down, the steps grow, so a film can be crossed in seconds.
    return direction * when { repeat >= 24 -> 60_000L; repeat >= 8 -> 30_000L; else -> 10_000L }
}

/** The same steps while the key moves only the mark on the timeline: held on, they grow with the video. */
internal fun scrubStepMs(code: Int, repeat: Int, lengthMs: Long): Long {
    val step = remoteSeekMs(code, repeat)
    return if (repeat < 40) step else if (step < 0) minOf(step, -lengthMs / 50) else maxOf(step, lengthMs / 50)
}

/** 0 to 9 for the remote's number keys, null for every other key. */
internal fun digitOf(code: Int): Int? = when (code) {
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

/** The captions to turn on: the ones used last, else the language from Settings (or of the device), else the first. */
internal fun captionToShow(captions: List<TrackOption>, last: TrackOption?, language: String): TrackOption? =
    captions.firstOrNull { it.id == last?.id && it.language == last.language }
        ?: last?.language?.let { l -> captions.firstOrNull { it.language == l } }
        ?: captions.firstOrNull { it.language?.substringBefore('-') == language.substringBefore('-') }
        ?: captions.firstOrNull()

/** Kept while the app runs, so the captions key brings back the language it turned off, on the next video too. */
private var lastCaption: TrackOption? = null

/** What the buttons depend on, so that they are not built anew with every tick of the time. */
private data class Rail(val live: Boolean, val seek: Boolean, val behind: Boolean, val shown: Boolean)

private fun railOf(p: Progress, isLive: Boolean): Rail {
    val live = p.live || isLive
    val seek = !live || p.canRewindLive
    return Rail(live, seek, live && seek && !p.atLiveEdge, seek && p.railEndMs > 0)
}

private val SPEEDS = listOf(1f, 1.25f, 1.5f, 1.75f, 2f, 0.75f)
internal fun nextSpeed(now: Float): Float = SPEEDS[(SPEEDS.indexOfFirst { it == now } + 1) % SPEEDS.size]

/**
 * The TV's full-screen player. With the picture alone, left and right seek, OK pauses and up or down
 * brings the controls: the timeline, a row of buttons and, below them, what comes next. Up from the
 * timeline opens the chapters. The video seeks once, when the key that moved the mark is let go.
 */
@Composable
internal fun TelevisionPlayer(manager: PlayerManager, state: PlayerState, settings: () -> Unit,
                              exit: () -> Unit, modifier: Modifier, panel: WatchPanel? = null, onPanel: (WatchPanel?) -> Unit = {},
                              onWindow: (() -> Unit)? = null, onStop: () -> Unit = {}) {
    // Read where the time is shown, never here: the whole player would be built anew five times a second.
    val progress = manager.progress.collectAsState()
    val isLive = state.current?.isLive == true
    val rail by remember(progress, isLive) { derivedStateOf { railOf(progress.value, isLive) } }
    val scope = rememberCoroutineScope()
    val prefs = LocalSettings.current
    val picture = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val timeline = remember { FocusRequester() }
    val mainButton = remember { FocusRequester() }
    val quickFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    var visible by remember { mutableStateOf(true) }
    // When a key was last pressed. Not a state: nothing on the screen changes with it.
    val pressed = remember { longArrayOf(android.os.SystemClock.uptimeMillis()) }
    // The release of a key that was used up here must not press the button that got the focus meanwhile.
    var swallow by remember { mutableIntStateOf(0) }
    var lower by remember { mutableStateOf(false) }
    var onRail by remember { mutableStateOf(false) }
    var onButtons by remember { mutableStateOf(false) }
    /** The row above the timeline: chapters, or quality, speed and captions. */
    var quick by remember { mutableStateOf(false) }
    var inQuick by remember { mutableStateOf(false) }
    /** A second quick press of down asks for the videos that come next. */
    var toNext by remember { mutableStateOf(false) }
    val shownAt = remember { longArrayOf(-10_000L) }
    var held by remember { mutableStateOf(true) }
    val (live, seek, behind, railed) = rail
    val skip = state.skipPrompt

    // Where a held key has moved the mark to. The video follows once, when the key is let go; Back drops it.
    val scrub = remember { mutableStateOf<Long?>(null) }
    val scrubbing by remember { derivedStateOf { scrub.value != null } }
    val landing = remember { arrayOfNulls<Job>(1) }
    val scrubVideo = remember { arrayOfNulls<String>(1) }
    val dropped = remember { booleanArrayOf(false) }
    fun dropScrub() { landing[0]?.cancel(); landing[0] = null; scrub.value = null; scrubVideo[0] = null }
    fun land() {
        val current = manager.state.value.current
        val actual = manager.progress.value
        val end = if ((actual.live || current?.isLive == true) && !actual.canRewindLive) 0L else actual.railEndMs
        val to = com.streamtube.app.ui.screens.tv.tvPendingSeek(scrubVideo[0], current?.id, scrub.value, end)
        dropScrub()
        if (to != null) manager.seekTo(to)
    }
    fun landIn(ms: Long) { landing[0]?.cancel(); landing[0] = scope.launch { delay(ms); landing[0] = null; land() } }
    fun scrubBy(delta: Long) {
        val id = state.current?.id ?: return
        if (id != manager.state.value.current?.id) { dropScrub(); return }
        if (scrubVideo[0] != id) { dropScrub(); scrubVideo[0] = id }
        val p = progress.value
        visible = true
        if (p.railEndMs <= 0) { manager.seekBy(delta); return }
        scrub.value = ((scrub.value ?: p.positionMs) + delta).coerceIn(0L, p.railEndMs)
        // Some remotes never tell that a key was let go.
        landIn(1_500)
    }
    LaunchedEffect(state.current?.id) { dropScrub() }

    // The media keys leave the picture alone: a small sign in the middle, not all the controls.
    var cue by remember { mutableIntStateOf(0) }
    var cueShown by remember { mutableStateOf(false) }
    var cuePlays by remember { mutableStateOf(false) }
    val quietUntil = remember { longArrayOf(0L) }
    fun quietly(action: () -> Unit) {
        if (visible) return action()
        quietUntil[0] = android.os.SystemClock.uptimeMillis() + 1_500
        action()
        cuePlays = manager.player.playWhenReady; cue++
    }
    LaunchedEffect(cue) { if (cue > 0) { cueShown = true; delay(700); cueShown = false } }

    LaunchedEffect(state.selectedCaption, state.captions) { state.captions.firstOrNull { it.id == state.selectedCaption }?.let { lastCaption = it } }
    val captions: () -> Unit = {
        val language = prefs.captionLanguage.ifBlank { java.util.Locale.getDefault().language }
        manager.selectCaption(if (state.selectedCaption != null) null else captionToShow(state.captions, lastCaption, language)?.id)
    }

    fun takeRemote() {
        val order = when {
            state.error != null -> listOf(retryFocus, mainButton, picture)
            !visible -> listOf(picture)
            railed && !lower -> listOf(timeline, mainButton, picture)
            else -> listOf(mainButton, picture)
        }
        for (target in order) if (runCatching { target.requestFocus() }.getOrDefault(false)) break
    }
    // An open panel beside the picture has the remote to itself.
    LaunchedEffect(visible, panel, state.error) {
        if (panel != null) { dropScrub(); return@LaunchedEffect }
        if (!visible) { lower = false; quick = false; toNext = false; dropScrub() }
        // Focus nodes may not be attached until the next composition.
        withFrameNanos { }
        takeRemote()
    }
    // A button that goes away under the remote hands it on at once.
    LaunchedEffect(held, panel) { if (!held && panel == null) { withFrameNanos { }; if (!held) takeRemote() } }
    LaunchedEffect(quick) {
        if (!quick) return@LaunchedEffect
        repeat(8) { withFrameNanos { }; if (runCatching { quickFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
        quick = false
    }
    LaunchedEffect(toNext) {
        if (!toNext) return@LaunchedEffect
        for (i in 1..12) { lower = true; withFrameNanos { }; if (runCatching { nextFocus.requestFocus() }.getOrDefault(false)) break }
        toNext = false
    }
    // A pause brings the controls once. Hidden again with Back or Info, they stay away.
    LaunchedEffect(state.isPlaying, state.current?.id, panel) {
        if (panel != null) visible = false
        else if (!state.isPlaying && !state.buffering && android.os.SystemClock.uptimeMillis() >= quietUntil[0]) visible = true
    }
    LaunchedEffect(visible, state.isPlaying, state.current?.id, panel) {
        if (!visible || !state.isPlaying || panel != null) return@LaunchedEffect
        pressed[0] = android.os.SystemClock.uptimeMillis()
        while (true) {
            val left = pressed[0] + (if (lower || quick) 9_000L else 5_000L) - android.os.SystemClock.uptimeMillis()
            if (left <= 0) break
            delay(left)
        }
        visible = false
    }
    androidx.activity.compose.BackHandler(visible && panel == null && state.error == null) { visible = false }
    androidx.activity.compose.BackHandler(state.autoplayIn > 0) { manager.cancelAutoplay() }
    androidx.activity.compose.BackHandler(quick && inQuick && panel == null) { takeRemoteTo(timeline.takeIf { railed } ?: mainButton) }
    androidx.activity.compose.BackHandler(scrubbing) { dropped[0] = true; dropScrub() }
    val showMore = prefs.shows(PlayerShortcut.More)
    val next = remember(state.queue, state.queueIndex, state.details, showMore) {
        if (showMore) upNextList(state) else emptyList()
    }
    // Optional buttons use the same preferences as the phone/tablet.
    // Play, settings, Home and Stop are always present; remote transport
    // keys remain independent of which visual shortcuts have been chosen.
    val showSkip = prefs.shows(PlayerShortcut.Skip)
    val showSpeed = !live && prefs.shows(PlayerShortcut.Speed)
    val showCaptions = state.captions.isNotEmpty() && prefs.shows(PlayerShortcut.Captions)
    val showComments = !prefs.hideComments && prefs.shows(PlayerShortcut.Comments)
    val tvTools = prefs.orderedTopShortcuts().filter {
        (it == PlayerShortcut.Speed && showSpeed) || (it == PlayerShortcut.Captions && showCaptions)
    }

    BoxWithConstraints(modifier.fillMaxSize().onFocusChanged { held = it.hasFocus }.focusProperties { onExit = { if (panel == null) cancelFocusChange() } }.focusGroup().focusRequester(picture).onPreviewKeyEvent { event ->
        val key = event.nativeKeyEvent
        val code = key.keyCode
        val down = key.action == KeyEvent.ACTION_DOWN
        val jump = when (code) { KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> 30_000L; KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> -30_000L; else -> 0L }
        if (!down && scrubbing && (jump != 0L || remoteSeekMs(code, 0) != 0L)) {
            // A few taps in a row are one seek as well.
            if (code == swallow) swallow = 0
            landIn(280)
            return@onPreviewKeyEvent true
        }
        if (!down && code == swallow) { swallow = 0; return@onPreviewKeyEvent true }
        val once = down && key.repeatCount == 0
        val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        val side = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
        val upward = code == KeyEvent.KEYCODE_DPAD_UP
        val downward = code == KeyEvent.KEYCODE_DPAD_DOWN
        val delta = if (jump != 0L) jump else if (down) scrubStepMs(code, key.repeatCount, progress.value.railEndMs) else remoteSeekMs(code, 0)
        val digit = digitOf(code)
        if (down) pressed[0] = android.os.SystemClock.uptimeMillis()
        if (once) dropped[0] = false
        fun used(): Boolean { if (down) swallow = code; return true }
        when {
            // Keys with one meaning work whatever is on the screen.
            code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK -> { if (once) quietly { manager.togglePlay() }; used() }
            code == KeyEvent.KEYCODE_MEDIA_PLAY -> { if (once) quietly { if (!manager.player.isPlaying && !(manager.player.playWhenReady && manager.player.playbackState == androidx.media3.common.Player.STATE_BUFFERING)) manager.togglePlay() }; used() }
            code == KeyEvent.KEYCODE_MEDIA_PAUSE -> { if (once) quietly { manager.player.pause() }; used() }
            code == KeyEvent.KEYCODE_MEDIA_STOP -> { if (once) { dropScrub(); onStop() }; used() }
            code == KeyEvent.KEYCODE_MEDIA_NEXT || code == KeyEvent.KEYCODE_CHANNEL_UP -> { if (once && state.hasNext) { dropScrub(); manager.next() }; used() }
            code == KeyEvent.KEYCODE_MEDIA_PREVIOUS || code == KeyEvent.KEYCODE_CHANNEL_DOWN -> { if (once) { dropScrub(); manager.previous() }; used() }
            code == KeyEvent.KEYCODE_CAPTIONS -> { if (once) captions(); used() }
            code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS -> { if (once) settings(); used() }
            code == KeyEvent.KEYCODE_INFO -> { if (once) visible = !visible; used() }
            // While the next video counts down, OK starts it now and the arrows do nothing; Back stays with this one.
            state.autoplayIn > 0 && (ok || delta != 0L || upward || downward) -> { if (once && ok) manager.playUpNext(); used() }
            // 1 to 9 lead to a tenth to nine tenths of the video, 0 to its start.
            digit != null -> {
                val length = progress.value.durationMs
                if (once && !live && length > 0) { dropScrub(); manager.seekTo(length * digit / 10); visible = true }
                used()
            }
            // The arrows seek while the picture is alone or the timeline has the remote; elsewhere they move.
            delta != 0L && (!side || !visible || onRail) -> {
                if (down && !dropped[0]) { if (!seek) visible = true else if (key.repeatCount % 3 == 0) scrubBy(delta) }
                used()
            }
            ok && scrubbing -> { if (once) land(); used() }
            ok && !visible -> { if (once) { if (skip != null) manager.skipPrompted() else { manager.togglePlay(); visible = true } }; used() }
            ok && onRail -> { if (once) manager.togglePlay(); used() }
            !visible && (upward || downward) -> { if (once) { visible = true; if (downward) shownAt[0] = key.eventTime }; used() }
            downward && once && !lower && next.isNotEmpty() && key.eventTime - shownAt[0] < 700 -> { shownAt[0] = -10_000L; toNext = true; used() }
            upward && (onRail || (onButtons && !railed)) -> { if (once) quick = true; used() }
            downward && inQuick -> { if (once) takeRemoteTo(timeline.takeIf { railed } ?: mainButton); used() }
            else -> false
        }
    }.focusable().semantics { contentDescription = "Video. OK plays or pauses, left and right seek, up or down shows the controls" }) {
        val safe = maxOf(0.05f, prefs.tvEdge / 100f + 0.015f)
        val gutter = maxWidth * safe
        val low = maxHeight * safe
        val shortScreen = maxHeight < 480.dp
        if ((state.buffering || state.loading) && state.error == null) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        state.error?.let { message ->
            Column(Modifier.align(Alignment.Center).padding(horizontal = gutter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(message, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TvRound(Icons.Rounded.Refresh, "Try again", Modifier.focusRequester(retryFocus), named = true) { manager.retry() }
                if (com.streamtube.app.player.BOT_CHECK in message) {
                    RetryOnNewNetwork(manager)
                }
                val regional = com.streamtube.app.player.BLOCKED_HERE in message
                if (regional || com.streamtube.app.player.BOT_CHECK in message || message == com.streamtube.app.player.NO_PUBLIC_STREAM) {
                    val actions = com.streamtube.app.ui.LocalActions.current
                    state.current?.title?.takeIf { it.isNotBlank() }?.let { t -> TvRound(Icons.Rounded.Search, "Find other uploads", named = true) { actions.openSearch(t) } }
                    if (regional) TvRound(Icons.Rounded.Settings, "Set up another route", named = true) { actions.openSettings("network") }
                }
            }
        }
        AnimatedVisibility(visible, enter = fadeIn(tween(220)), exit = fadeOut(tween(340))) {
            Row(Modifier.fillMaxWidth().background(TopShade).padding(start = gutter, end = gutter, top = low, bottom = 72.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(state.current?.title.orEmpty(), color = Color.White, maxLines = if (lower || quick || shortScreen) 1 else 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp)
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Format.meta(state.current?.channelName, state.queueTitle), Modifier.weight(1f, fill = false), color = Color.White.copy(alpha = 0.84f), fontSize = 16.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val hasPicture = !state.audioOnly && state.error == null
                        if (prefs.shows(PlayerShortcut.Quality)) {
                            PlayingResolution(state.playingQuality, state.renderedSize, !hasPicture,
                                modifier = Modifier.padding(start = 12.dp), television = true, automatic = state.selectedQuality == 0)
                            if (hasPicture && state.selectedQuality > 0 && state.playingQuality != state.selectedQuality)
                                Text("${QualityBadges.name(state.selectedQuality)?.takeIf { state.selectedQuality >= 2000 } ?: "${state.selectedQuality}p"} chosen", Modifier.padding(start = 10.dp), color = Color.White.copy(alpha = 0.84f), fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
                TvClock(Modifier.padding(start = 24.dp, top = 5.dp), Color.White.copy(alpha = 0.84f))
            }
        }
        AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 14 }, exit = fadeOut(tween(340))) {
            Column(Modifier.fillMaxWidth().background(BottomShade).padding(top = 72.dp, bottom = low)) {
                val long by remember(progress) { derivedStateOf { progress.value.railEndMs >= 3_600_000 } }
                // Both times have a place of their own, so the line between them never moves.
                val aside = if (live) 0.dp else if (long) 76.dp else 56.dp
                TvScrubBubble(scrub, progress, state, live, prefs.seekbarThumbnails, gutter + aside)
                if (quick) TvQuickRow(manager, state, live, progress, quickFocus, gutter, settings, captions,
                    Modifier.onFocusChanged { if (inQuick && !it.hasFocus) quick = false; inQuick = it.hasFocus })
                TvMoment(progress, scrub, state, live, seek, Modifier.padding(horizontal = gutter))
                if (railed) Row(Modifier.padding(horizontal = gutter).height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!live) TvTime(aside, false) { progress.value.let { Format.position(scrub.value ?: it.positionMs) } }
                    Box(Modifier.weight(1f).fillMaxHeight().focusRequester(timeline).onFocusChanged { onRail = it.isFocused; if (it.isFocused) lower = false }.focusable().semantics { contentDescription = "Timeline" }) {
                        TvTimeline(progress, scrub, if (prefs.sbEnabled) state.segments else emptyList(), if (prefs.seekbarChapters) state.details?.chapters.orEmpty() else emptyList(), live, onRail, manager::seekTo)
                    }
                    if (!live) TvTime(aside, true) { Format.position(progress.value.durationMs) }
                }
                val c = com.streamtube.app.ui.LocalContainer.current
                val actions = com.streamtube.app.ui.LocalActions.current
                val channel = state.details?.channelUrl?.ifBlank { null } ?: state.current?.channelUrl.orEmpty()
                val subscribed by remember(channel) { c.library.isSubscribed(channel) }.collectAsState(null)
                BoxWithConstraints(Modifier.padding(top = 20.dp)) {
                val followed = subscribed.takeIf { channel.isNotBlank() }
                // The buttons take a little of the edge's room too, and are as large as all of them together allow.
                val side = gutter - 16.dp
                val room = maxWidth - side * 2
                val previous = showSkip && state.hasPrevious
                val ahead = showSkip && (state.hasNext || state.loading)
                val window = onWindow?.takeIf { prefs.shows(PlayerShortcut.Pip) }
                val count = 5 + listOf(previous, ahead, showCaptions, showSpeed, showComments, window != null).count { it }
                // Speed carries a compact value (1× / 1.25×), rather than only
                // a tooltip. Reserve room before calculating the other buttons.
                val rest = 72.dp + 4.dp * (count - 4) + (if (showSpeed) 48.dp else 0.dp) +
                    (if (behind) 220.dp else 0.dp) + (if (followed != null) (if (followed) 120.dp else 112.dp) + 61.dp else 0.dp)
                val size = ((room - rest - if (followed != null) 104.dp else 0.dp) / count).coerceIn(44.dp, 52.dp)
                Row(
                    Modifier.padding(horizontal = side).fillMaxWidth().onFocusChanged { onButtons = it.hasFocus; if (it.hasFocus) lower = true }.focusRestorer(mainButton).focusGroup().fits(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) {
                    // What plays.
                    TvPane {
                        if (previous) TvRound(Icons.Rounded.SkipPrevious, "Previous video", size = size) { manager.previous() }
                        TvRound(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", Modifier.focusRequester(mainButton), on = true, size = size) { manager.togglePlay() }
                        // While the next video loads nothing is known to follow it yet: the button keeps its place, and the remote.
                        if (ahead) TvRound(Icons.Rounded.SkipNext, "Next video", size = size) { manager.next() }
                        if (behind) {
                            TvCatchUp(manager, state.catchingUp, progress, size)
                            TvRound(Icons.Rounded.Sensors, "Go live", named = true, size = size) {
                                // This button goes away with the press.
                                runCatching { mainButton.requestFocus() }
                                manager.goLive()
                            }
                        }
                    }
                    // How it plays.
                    TvPane {
                        TvRound(Icons.Rounded.Tune, if (prefs.shows(PlayerShortcut.Quality)) "Quality and settings" else "Player settings", size = size) { settings() }
                        for (tool in tvTools) key(tool.key) {
                            when (tool) {
                                PlayerShortcut.Speed -> TvRound(Icons.Rounded.Speed, "Speed ${Format.speed(state.speed)}",
                                    named = true, visibleLabel = Format.speed(state.speed).replace('x', '×'),
                                    on = state.speed != 1f, size = size) { manager.setSpeed(nextSpeed(state.speed)) }
                                PlayerShortcut.Captions -> TvRound(Icons.Rounded.ClosedCaption, "Captions ${if (state.selectedCaption != null) "on" else "off"}",
                                    on = state.selectedCaption != null, size = size) { captions() }
                                else -> Unit
                            }
                        }
                    }
                    // Whose it is.
                    if (followed != null) TvPane {
                        val name = state.details?.channelName?.ifBlank { null } ?: state.current?.channelName.orEmpty()
                        val picture = state.details?.channelAvatar ?: state.current?.channelAvatar
                        // The name has what the other buttons leave: nothing is ever pushed off the screen.
                        TvChannel(name, picture, (room - rest - size * count).coerceIn(48.dp, 200.dp), size) { actions.openChannel(channel, name) }
                        TvRound(null, if (followed) "Subscribed" else "Subscribe", named = true, on = !followed, size = size) {
                            c.scope.launch { actions.toast(c.engagement.subscribe(channel, name, picture, !followed) ?: if (followed) "Unsubscribed from $name" else "Subscribed to $name") }
                        }
                    }
                    // What there is to read.
                    TvPane {
                        if (showComments) TvRound(Icons.Rounded.Forum, if (live) "Live chat" else "Comments", size = size) { onPanel(if (live) WatchPanel.LiveChat else WatchPanel.Comments) }
                        TvRound(Icons.Rounded.Info, "Details", size = size) { onPanel(WatchPanel.Description) }
                    }
                    // Where to go from here.
                    TvPane {
                        if (window != null) TvRound(Icons.Rounded.PictureInPictureAlt, "Small window over other apps", size = size, onClick = window)
                        TvRound(Icons.Rounded.Home, "Home, the video goes on below", size = size) { actions.goHome() }
                        TvRound(Icons.Rounded.Stop, "Stop", size = size, onClick = onStop)
                    }
                }
                }
                AnimatedVisibility(lower && next.isNotEmpty(), enter = fadeIn(tween(240)) + expandVertically(tween(240)), exit = fadeOut(tween(160)) + shrinkVertically(tween(200))) {
                    Column {
                        Text(state.queueTitle ?: "Up next", color = Color.White.copy(alpha = 0.92f), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = gutter, top = 16.dp))
                        com.streamtube.app.ui.theme.DarkOverlay {
                            LazyRow(Modifier.focusRequester(nextFocus).onFocusChanged { if (it.hasFocus) lower = true }.focusRestorer().focusGroup(), contentPadding = PaddingValues(start = gutter, end = gutter, top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                items(next.size, key = { next[it].id }) { i -> TvCard(next[i], 0f, width = 164.dp) { manager.playFrom(state, next[i]) } }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(cueShown && !visible, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.size(84.dp).clip(RoundedCornerShape(42.dp)).background(Color(0x99101318)), contentAlignment = Alignment.Center) {
                Icon(if (cuePlays) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, Modifier.size(46.dp), tint = Color.White)
            }
        }
        // These come by themselves, so they show over the bare picture too.
        if (skip != null && !visible) TvNotice("Skip ${skip.category.label.lowercase()}", "Press OK", Modifier.align(Alignment.BottomEnd).padding(end = gutter, bottom = low + 24.dp))
    }
}

private fun com.streamtube.app.data.model.Chapter.startMs(): Long = startSec * 1000L

/** What the row under the buttons holds: the rest of the queue, then related videos. */
internal fun upNextList(state: PlayerState): List<VideoItem> =
    (state.queue.drop(state.queueIndex + 1) + state.details?.related.orEmpty().filterIsInstance<VideoItem>()).filter { it.id != state.current?.id && !it.isShort }.distinctBy { it.id }.take(24)

internal fun PlayerManager.playFrom(state: PlayerState, video: VideoItem) {
    val i = state.queue.indexOfFirst { it.id == video.id }
    if (i >= 0) playQueueIndex(i) else play(video)
}

/** Hands the remote to [place], if that is on the screen. */
private fun takeRemoteTo(place: FocusRequester) { runCatching { place.requestFocus() } }

private val TopShade = Brush.verticalGradient(0f to Color(0xDB05070C), 0.45f to Color(0x9905070C), 1f to Color.Transparent)
private val BottomShade = Brush.verticalGradient(0f to Color.Transparent, 0.2f to Color(0x9005070C), 0.5f to Color(0xC405070C), 1f to Color(0xF205070C))

/** A time at one end of the line. Written anew only when the words change. */
@Composable
private fun TvTime(width: Dp, end: Boolean, words: () -> String) {
    val time by remember(words) { derivedStateOf(words) }
    Text(
        time, Modifier.width(width), color = Color.White.copy(alpha = if (end) 0.8f else 1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        textAlign = if (end) TextAlign.End else TextAlign.Start, style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
    )
}

/** Over the line: the chapter, or how far a live stream is behind. */
@Composable
private fun TvMoment(progress: State<Progress>, scrub: State<Long?>, state: PlayerState, live: Boolean, seek: Boolean, modifier: Modifier) {
    val waiting = state.loading || state.buffering
    val chapters = state.details?.chapters.orEmpty()
    val atEdge by remember(progress, scrub) { derivedStateOf { scrub.value == null && progress.value.atLiveEdge } }
    val words by remember(progress, scrub, live, seek, waiting, chapters) {
        derivedStateOf {
            val p = progress.value
            val at = scrub.value ?: p.positionMs
            when {
                live && !seek -> if (waiting) "Connecting…" else "No rewind on this stream"
                live -> if (scrub.value == null && p.atLiveEdge) "" else Format.position((p.railEndMs - at).coerceAtLeast(0)) + " behind"
                // The bubble over the mark says it while the mark moves.
                scrub.value != null -> ""
                else -> chapters.lastOrNull { it.startMs() <= at }?.title.orEmpty()
            }
        }
    }
    if (!live && chapters.isEmpty()) return
    Row(modifier.height(24.dp), verticalAlignment = Alignment.CenterVertically) {
        if (live) Row(
            Modifier.clip(RoundedCornerShape(7.dp)).background(if (atEdge || !seek) Color(0xFFE5173F) else Color.White.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically,
        ) { Text("LIVE", color = Color.White, fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp) }
        if (words.isNotEmpty()) Text(words, Modifier.padding(start = if (live) 10.dp else 0.dp), color = Color.White.copy(alpha = 0.9f), fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A thin line of glass with a gap at each chapter. The time is read only while it is drawn, so nothing is built anew as it runs. */
@Composable
private fun TvTimeline(progress: State<Progress>, scrub: State<Long?>, segments: List<com.streamtube.app.data.services.Segment>, chapters: List<com.streamtube.app.data.model.Chapter>, live: Boolean, reached: Boolean, onSeek: (Long) -> Unit) {
    val swell = animateFloatAsState(if (reached) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 500f), label = "timeline")
    val glow = StreamTubeTheme.extra.glow
    val length by remember(progress) { derivedStateOf { progress.value.railEndMs.coerceAtLeast(1) } }
    Box(Modifier.fillMaxSize()
        // An air mouse can point at it.
        .pointerInput(onSeek) { detectTapGestures { o -> onSeek((o.x / size.width * length).toLong().coerceIn(0, length)) } }
        .semantics { contentDescription = if (live) "Rewind live stream" else "Seek video"; setProgress { f -> onSeek((f.coerceIn(0f, 1f) * length).toLong()); true } }
        .drawWithCache {
            val end = length.toFloat()
            val path = Path()
            val gap = 3.dp.toPx()
            val cuts = listOf(0f) + chapters.map { it.startMs() / end }.filter { it in 0.003f..0.997f }.sorted() + listOf(1f)
            var drawn = -1f
            onDrawBehind {
                val p = progress.value
                val tall = (4.dp + 3.dp * swell.value).toPx()
                val y = (size.height - tall) / 2
                if (drawn != tall) {
                    drawn = tall
                    path.reset()
                    for (i in 0 until cuts.size - 1) {
                        val from = cuts[i] * size.width + if (i > 0) gap / 2 else 0f
                        val to = cuts[i + 1] * size.width - if (i < cuts.size - 2) gap / 2 else 0f
                        if (to > from) path.addRoundRect(RoundRect(from, y, to, y + tall, CornerRadius(tall / 2)))
                    }
                }
                val at = scrub.value ?: if (live && p.atLiveEdge) p.railEndMs else p.positionMs
                val x = (at / end).coerceIn(0f, 1f) * size.width
                clipPath(path) {
                    drawRect(Color.White.copy(alpha = 0.22f), Offset(0f, y), Size(size.width, tall))
                    drawRect(Color.White.copy(alpha = 0.26f), Offset(0f, y), Size((p.bufferedMs / end).coerceIn(0f, 1f) * size.width, tall))
                    drawRect(Color.White.copy(alpha = 0.96f), Offset(0f, y), Size(x, tall))
                    for (s in segments) {
                        val from = s.startMs / end * size.width
                        drawRect(Color(s.category.color).copy(alpha = 0.92f), Offset(from, y), Size((s.endMs / end * size.width - from).coerceAtLeast(3.dp.toPx()), tall))
                    }
                }
                // The mark: a bead in the accent's light while the remote is on the line.
                val r = 9.dp.toPx() * swell.value
                if (r > 0.5f) {
                    val middle = Offset(x, size.height / 2)
                    drawCircle(Brush.radialGradient(listOf(glow.first().copy(alpha = 0.75f), Color.Transparent), middle, r * 2f), r * 2f, middle)
                    drawCircle(Color.White, r, middle)
                }
            }
        })
}

/** Over the mark while a key moves it: the picture there, the time, how far that is, and the chapter. */
@Composable
private fun TvScrubBubble(scrub: State<Long?>, progress: State<Progress>, state: PlayerState, live: Boolean, pictures: Boolean, side: Dp) {
    val at = scrub.value ?: return
    val now = progress.value
    val end = now.railEndMs.coerceAtLeast(1)
    val boards = state.details?.storyboards.orEmpty()
    val board = remember(boards, pictures) { if (!pictures) null else boards.filter { it.frameWidth > 0 }.minByOrNull { kotlin.math.abs(it.frameWidth - 200) } }
    val chapter = state.details?.chapters.orEmpty().lastOrNull { it.startMs() <= at }?.title
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = side)) {
        val width = 172.dp
        val mark = maxWidth * (at.toFloat() / end).coerceIn(0f, 1f)
        val x = (mark - width / 2).coerceIn(-side / 2, (maxWidth - width + side / 2).coerceAtLeast(0.dp))
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.offset(x = x).padding(bottom = 10.dp).width(width).clip(shape).background(Color(0xE8141821)).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.Transparent)))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.32f))), shape).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (board != null) StoryboardFrame(board, at, Modifier.clip(RoundedCornerShape(13.dp)))
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                Text(if (live) "-" + Format.position((end - at).coerceAtLeast(0)) else Format.position(at), color = Color.White, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                val by = at - now.positionMs
                if (kotlin.math.abs(by) >= 1_000) Text((if (by > 0) "+" else "-") + Format.position(kotlin.math.abs(by)), Modifier.padding(start = 8.dp, bottom = 1.dp), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            if (chapter != null && !live) Text(chapter, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 2.dp), color = Color.White.copy(alpha = 0.86f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TvCatchUp(manager: PlayerManager, on: Boolean, progress: State<Progress>, size: Dp) {
    val left by remember(progress) { derivedStateOf { Format.position(progress.value.catchUpMs) } }
    TvRound(Icons.Rounded.FastForward, if (on) "1.5x • live in $left" else "Catch up", named = true, on = on, size = size) { manager.catchUp(!on) }
}

/** Above the timeline: the chapters, or where there are none the quality, the speed and the captions. */
@Composable
private fun TvQuickRow(manager: PlayerManager, state: PlayerState, live: Boolean, progress: State<Progress>, focus: FocusRequester, gutter: androidx.compose.ui.unit.Dp,
                       settings: () -> Unit, captions: () -> Unit, modifier: Modifier) {
    val chapters = if (live) emptyList() else state.details?.chapters.orEmpty()
    if (chapters.isEmpty()) {
        val prefs = LocalSettings.current
        Row(modifier.focusGroup().padding(start = gutter, end = gutter, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val qualityLabel = if (prefs.shows(PlayerShortcut.Quality)) {
                "Quality" + (if (state.playingQuality > 0) "  ${state.playingQuality}p" else "")
            } else "Player settings"
            // Always a focusable entry, even if every optional control is hidden.
            TvRound(Icons.Rounded.Tune, qualityLabel, Modifier.focusRequester(focus), named = true, grows = false, onClick = settings)
            for (tool in prefs.orderedTopShortcuts()) key(tool.key) {
                when (tool) {
                    PlayerShortcut.Speed -> {
                        if (!live && prefs.shows(tool))
                            TvRound(Icons.Rounded.Speed, "Speed  " + Format.speed(state.speed), named = true, grows = false, on = state.speed != 1f) { manager.setSpeed(nextSpeed(state.speed)) }
                        Unit
                    }
                    PlayerShortcut.Captions -> {
                        if (state.captions.isNotEmpty() && prefs.shows(tool))
                            TvRound(Icons.Rounded.ClosedCaption, "Captions  " + (state.captions.firstOrNull { it.id == state.selectedCaption }?.label ?: "Off"), named = true, grows = false, on = state.selectedCaption != null, onClick = captions)
                        Unit
                    }
                    else -> Unit
                }
            }
        }
        return
    }
    val here = remember(chapters) { chapters.indexOfLast { it.startMs() <= progress.value.positionMs }.coerceAtLeast(0) }
    LazyRow(modifier.focusGroup().padding(bottom = 10.dp), rememberLazyListState(here), contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(chapters.size) { i ->
            val chapter = chapters[i]
            var focused by remember { mutableStateOf(false) }
            val ink = if (focused) Color(0xFF0B0D12) else Color.White
            Column(
                (if (i == here) Modifier.focusRequester(focus) else Modifier).onFocusChanged { focused = it.isFocused }.width(184.dp).clip(RoundedCornerShape(16.dp))
                    .drawBehind { drawRect(Color.White.copy(alpha = if (focused) 0.95f else if (i == here) 0.28f else 0.14f)) }
                    .pressable(onClick = { manager.seekTo(chapter.startMs()) }, corner = 16.dp, highlight = false, ring = false)
                    .semantics { contentDescription = "Chapter ${i + 1}, ${chapter.title}" }.padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(Format.position(chapter.startMs()), color = ink.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(chapter.title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TvNotice(title: String, text: String, modifier: Modifier) {
    Column(modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xE6101318)).border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(text, color = Color.White.copy(alpha = 0.92f), fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
