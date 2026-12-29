package com.streamtube.app.ui.screens.tv

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import com.streamtube.app.ui.components.relief
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.data.prefs.AppSettings
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.player.PlayerManager
import com.streamtube.app.ui.screens.watch.PlayerShortcut
import com.streamtube.app.ui.screens.watch.shows
import com.streamtube.app.player.PlayerState
import com.streamtube.app.player.Progress
import com.streamtube.app.ui.theme.StreamTubeTheme
import com.streamtube.app.util.Format

/** How tall the picture in the dock is, from Settings › TV screen; smaller where its buttons would lose their place. */
@Composable
fun tvDockPicture(s: AppSettings): Dp {
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val bar = screen.screenWidthDp * (1f - s.tvEdge / 50f) - LocalTvRail.current.value - 34f
    val chosen = when (s.tvMini) { "small" -> 72f; "large" -> 118f; else -> 86f }
    return minOf(chosen, screen.screenHeightDp * 0.21f, (bar - 316f) * 9f / 16f).coerceAtLeast(70f).dp
}

/** The room the dock takes from the bottom of a page. */
@Composable
fun tvDockHeight(s: AppSettings): Dp = tvDockPicture(s) + 26.dp

/**
 * The playing video at the foot of the page. The page ends above it, so nothing is ever covered, and
 * its buttons are in the remote's reach: pause, back to the full screen, the next video, the window
 * over other apps, and stop. The picture itself is drawn over the space left on the left.
 */
@Composable
fun TvDock(manager: PlayerManager, state: PlayerState, picture: Dp, focus: FocusRequester, reached: Boolean, hint: String?, open: () -> Unit, window: (() -> Unit)?, stop: () -> Unit, modifier: Modifier) {
    // Read only where it is written or drawn, so that the buttons are not built anew with every tick.
    val progress = manager.progress.collectAsState()
    val glow = StreamTubeTheme.extra.glow
    val light = com.streamtube.app.ui.components.TvLight
    val rim = MaterialTheme.colorScheme.onSurface
    val context = androidx.compose.ui.platform.LocalContext.current
    val lowMemory = remember(context) {
        context.getSystemService(android.app.ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass in 1..128 } == true
    }
    val isLive = state.current?.isLive == true
    // At rest the bar keeps to itself; with the remote on it, it lights up as one.
    val near = animateFloatAsState(if (reached) 1f else 0f, if (lowMemory) androidx.compose.animation.core.snap() else spring(dampingRatio = 1f, stiffness = 420f), label = "dock")
    val wash = remember(light) { Brush.horizontalGradient(light.map { it.copy(alpha = 0.16f) }) }
    val quiet = if (lowMemory) Modifier else Modifier.graphicsLayer { alpha = 0.78f + 0.22f * near.value }
    val live by remember(progress, isLive) { derivedStateOf { progress.value.live || isLive } }
    Row(
        modifier.then(if (lowMemory) Modifier else Modifier.relief(32.dp)).tvGlass(RoundedCornerShape(32.dp))
            .background(Brush.horizontalGradient(light.map { it.copy(alpha = 0.06f) }))
            .drawBehind { if (near.value > 0f) drawRect(wash, alpha = near.value) }
            .drawWithContent {
                drawContent()
                if (near.value > 0f) drawRoundRect(rim.copy(alpha = 0.85f * near.value), Offset(1.dp.toPx(), 1.dp.toPx()), Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), CornerRadius(31.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
            .padding(start = picture * 16f / 9f + 22.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text(state.current?.title.orEmpty(), color = rim, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                DockTime(progress, state.current?.channelName, live, Modifier.weight(1f, fill = false))
                if (state.playingQuality > 0) QualityTag(state.playingQuality, Modifier.padding(start = 8.dp), exact = true)
                if (hint != null) BackSign(hint)
            }
            Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.94f).height(2.dp).clip(RoundedCornerShape(2.dp)).background(rim.copy(alpha = 0.16f)).drawBehind {
                val p = progress.value
                val done = size.width * if (live || p.durationMs <= 0) 1f else (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f)
                if (done > 0f) drawRect(Brush.horizontalGradient(glow, 0f, done), size = Size(done, size.height))
            })
            // The names give way before a button would leave the bar.
            if (picture > 90.dp) BoxWithConstraints(Modifier.padding(top = 9.dp)) {
                val names = maxWidth >= if (window != null) 440.dp else 385.dp
                Row(quiet.focusRestorer(focus).focusGroup(), horizontalArrangement = Arrangement.spacedBy(7.dp)) { Buttons(manager, state, focus, open, window, stop, names) }
            }
        }
        if (picture <= 90.dp) Row(Modifier.padding(start = 12.dp).then(quiet).focusRestorer(focus).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Buttons(manager, state, focus, open, window, stop, names = false) }
    }
}

/** The remote's Back button and what it does now, so that nobody has to guess how to reach the video. */
@Composable
private fun BackSign(text: String) {
    val rim = MaterialTheme.colorScheme.onSurface
    Row(Modifier.padding(start = 10.dp).clip(RoundedCornerShape(10.dp)).background(rim.copy(alpha = 0.14f)).padding(start = 3.dp, end = 9.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(Modifier.size(17.dp).clip(androidx.compose.foundation.shape.CircleShape).background(rim), contentAlignment = Alignment.Center) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.background)
        }
        Text(text, Modifier.padding(start = 6.dp), color = rim, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun DockTime(progress: State<Progress>, channel: String?, live: Boolean, modifier: Modifier) {
    val time by remember(progress, live) { derivedStateOf { if (live) "Live" else progress.value.let { "${Format.position(it.positionMs)} / ${Format.position(it.durationMs)}" } } }
    Text(Format.meta(channel, time), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

@Composable
private fun Buttons(manager: PlayerManager, state: PlayerState, focus: FocusRequester, open: () -> Unit, window: (() -> Unit)?, stop: () -> Unit, names: Boolean) {
    val prefs = LocalSettings.current
    TvRound(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", Modifier.focusRequester(focus), names, names) { manager.togglePlay() }
    TvRound(Icons.Rounded.Fullscreen, "Full screen", named = names, grows = names, onClick = open)
    if (state.hasNext && prefs.shows(PlayerShortcut.Skip)) TvRound(Icons.Rounded.SkipNext, "Next", grows = names) { manager.next() }
    if (window != null && prefs.shows(PlayerShortcut.Pip)) TvRound(Icons.Rounded.PictureInPictureAlt, "Over other apps", grows = names, onClick = window)
    TvRound(Icons.Rounded.Stop, "Stop", named = names, grows = names, onClick = stop)
}
