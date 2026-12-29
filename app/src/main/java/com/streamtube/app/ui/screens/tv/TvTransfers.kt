package com.streamtube.app.ui.screens.tv

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.streamtube.app.AppContainer
import com.streamtube.app.R
import com.streamtube.app.data.db.DownloadEntity
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.data.update.UpdateState
import com.streamtube.app.data.update.about
import com.streamtube.app.download.Pace
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.LocalContainer
import com.streamtube.app.ui.components.OnPanel
import com.streamtube.app.ui.components.Poster
import com.streamtube.app.ui.components.WovenIcon
import com.streamtube.app.ui.components.glassRim
import com.streamtube.app.ui.components.panel
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.components.remoteLands
import com.streamtube.app.ui.theme.StreamTubeTheme
import com.streamtube.app.util.Format
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is on its way to this TV: videos, and a new version of the app. It leaves by itself soon after the end. */
@Stable
internal class TvTransfers {
    private val seen = HashSet<Long>()
    private val leaving = HashMap<Long, Long>()
    private var all = emptyList<DownloadEntity>()
    private var given: UpdateState = UpdateState.Idle

    var downloads by mutableStateOf(emptyList<DownloadEntity>()); private set
    var update by mutableStateOf<UpdateState>(UpdateState.Idle); private set
    /** While the remote is on it, or its panel is open, nothing leaves. */
    var held by mutableStateOf(false)
    var open by mutableStateOf(false)

    val any by derivedStateOf { downloads.isNotEmpty() || update !is UpdateState.Idle }

    fun take(list: List<DownloadEntity>, now: Long = System.currentTimeMillis()) {
        all = list
        for (d in list) when {
            d.status == DownloadEntity.PAUSED -> leaving -= d.id
            d.status in DownloadEntity.ACTIVE -> { seen += d.id; leaving -= d.id }
            // A file that was here before is no news.
            d.id in seen -> leaving.getOrPut(d.id) { now + if (d.status == DownloadEntity.DONE) SAVED else FAILED }
        }
        sweep(now)
    }

    fun take(state: UpdateState, now: Long = System.currentTimeMillis()) {
        given = state
        sweep(now)
    }

    /** Lets go of what ended a while ago, and says when to look again. */
    fun sweep(now: Long = System.currentTimeMillis()): Long? {
        fun stays(until: Long?) = until == null || held || open || now < until
        downloads = all.filter { d ->
            if (d.status in DownloadEntity.ACTIVE) d.status != DownloadEntity.PAUSED || d.id in seen
            else d.id in seen && stays(leaving[d.id])
        }.sortedBy { it.createdAt }
        update = when (val s = given) {
            is UpdateState.Available, is UpdateState.Downloading, is UpdateState.Installing -> s
            // It waits to be installed, however long that takes.
            is UpdateState.Ready -> s
            is UpdateState.Error -> if (s.release != null) s else UpdateState.Idle
            else -> UpdateState.Idle
        }
        return (downloads.mapNotNull { leaving[it.id] } + emptyList<Long>()).minOrNull()
    }

    companion object {
        internal const val SAVED = 9_000L
        private const val FAILED = 20_000L
    }
}

@Composable
internal fun rememberTvTransfers(): TvTransfers {
    val c = LocalContainer.current
    val t = remember { TvTransfers() }
    LaunchedEffect(t) { c.downloads.downloads.collect { t.take(it) } }
    LaunchedEffect(t) { c.updater.state.collect { t.take(it) } }
    LaunchedEffect(t, t.downloads, t.update, t.held, t.open) {
        if (t.held || t.open) return@LaunchedEffect
        while (true) { val next = t.sweep() ?: break; delay((next - System.currentTimeMillis()).coerceAtLeast(0) + 50) }
    }
    return t
}

/** The state in a word, how far it is, and its sign, for the capsule. */
private class Brief(val text: String, val progress: Float?, val sign: ImageVector?, val count: Int)

private fun brief(downloads: List<DownloadEntity>, update: UpdateState): Brief {
    val busy = downloads.filter { it.status in DownloadEntity.ACTIVE && it.status != DownloadEntity.PAUSED }
    val coming = update as? UpdateState.Downloading
    val count = busy.size + if (coming != null) 1 else 0
    if (count > 0) {
        // Percentages of unrelated files are not additive. Show a count while several run.
        val running = busy.filter { it.status == DownloadEntity.RUNNING }
        val app = coming?.takeUnless { it.waiting }
        val active = running.size + if (app == null) 0 else 1
        val done = (app?.progress ?: running.singleOrNull()?.progress)?.takeIf { active == 1 && it > 0f && it.isFinite() }
        val text = when {
            active > 1 -> "Active"
            done != null -> percent(done)
            active == 1 -> "Starting"
            busy.any { it.status == DownloadEntity.MERGING } -> "Saving"
            busy.isEmpty() -> "Waiting"
            else -> "Queued"
        }
        return Brief(text, done, if (count > 1) null else if (coming != null) Icons.Rounded.SystemUpdateAlt else com.streamtube.app.ui.icons.AppIcons.Download, count)
    }
    if (downloads.any { it.status == DownloadEntity.FAILED }) return Brief("Failed", null, Icons.Rounded.PriorityHigh, 1)
    downloads.filter { it.status == DownloadEntity.PAUSED }.let { l -> if (l.isNotEmpty()) return Brief("Paused", l.singleOrNull()?.progress, Icons.Rounded.Pause, l.size) }
    if (downloads.isNotEmpty()) return Brief("Saved", 1f, Icons.Rounded.Check, downloads.size)
    return when (update) {
        is UpdateState.Ready -> Brief("Install", 1f, Icons.Rounded.Check, 1)
        is UpdateState.Installing -> Brief("Installing", null, Icons.Rounded.SystemUpdateAlt, 1)
        is UpdateState.Error -> Brief("Update", null, Icons.Rounded.PriorityHigh, 1)
        else -> Brief("Update", null, Icons.Rounded.SystemUpdateAlt, 1)
    }
}

/** What the capsule says under itself: the title of the one thing, or how many there are. */
internal fun TvTransfers.title(): String {
    val app = if (update !is UpdateState.Idle) "1-play ${update.about?.version.orEmpty()}".trim() else null
    val n = downloads.size + if (app != null) 1 else 0
    return if (n > 1) "$n downloads" else app ?: downloads.firstOrNull()?.title.orEmpty()
}

private fun percent(p: Float) = "${(p.coerceIn(0f, 1f) * 100).toInt()}%"

/**
 * Downloads in the bar: a plain sign while nothing goes on, and a capsule with a ring that fills while something
 * does. It is one place for the remote in both, so nothing is lost when the last one ends.
 */
@Composable
internal fun TvTransferCapsule(t: TvTransfers, modifier: Modifier, chosen: Boolean, onReach: (Boolean) -> Unit, page: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val any = t.any
    val b = if (any) brief(t.downloads, t.update) else null
    val scheme = MaterialTheme.colorScheme
    val glow = StreamTubeTheme.extra.glow
    val ink = if (focused) scheme.background else scheme.onSurface
    Row(
        modifier.onFocusChanged { focused = it.isFocused; t.held = it.isFocused; onReach(it.isFocused) }.height(38.dp).then(if (b == null) Modifier.width(38.dp) else Modifier).clip(CircleShape)
            .drawBehind {
                // The bar's own light lies under it while the remote is here.
                if (focused) Unit
                else if (b != null) drawRect(Brush.linearGradient(glow.map { it.copy(alpha = 0.24f) }))
                else if (chosen) drawRect(scheme.onSurface.copy(alpha = 0.18f))
            }
            .then(if (focused) Modifier.border(1.5.dp, scheme.onSurface.copy(alpha = 0.90f), CircleShape)
                else if (b != null) Modifier.border(1.dp, glassRim(StreamTubeTheme.extra.isDark, glow.last()), CircleShape)
                else Modifier)
            .pressable(onClick = { if (t.any) t.open = true else page() }, corner = 19.dp, highlight = false, ring = false)
            .semantics { contentDescription = if (b == null) "Downloads" else "Downloads, ${b.text}" }.padding(start = if (b == null) 0.dp else 6.dp, end = if (b == null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (b == null) Icon(com.streamtube.app.ui.icons.AppIcons.Download, null, Modifier.size(22.dp), tint = ink)
        else {
            Ring(b, ink, 26)
            Text(b.text, Modifier.padding(start = 8.dp), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
        }
    }
    if (t.open) TvTransferPanel(t) { t.open = false }
}

@Composable
private fun Ring(b: Brief, ink: Color, size: Int) {
    val glow = StreamTubeTheme.extra.glow
    val at = animateFloatAsState((b.progress ?: 0f).coerceIn(0f, 1f), spring(dampingRatio = 1f, stiffness = 120f), label = "ring")
    Box(Modifier.size(size.dp).drawBehind {
        val line = 2.5.dp.toPx()
        val box = Size(this.size.width - line, this.size.height - line)
        drawArc(ink.copy(alpha = 0.24f), 0f, 360f, false, Offset(line / 2, line / 2), box, style = Stroke(line))
        if (at.value > 0f) drawArc(Brush.linearGradient(glow), -90f, 360f * at.value, false, Offset(line / 2, line / 2), box, style = Stroke(line, cap = StrokeCap.Round))
    }, contentAlignment = Alignment.Center) {
        if (b.sign != null) Icon(b.sign, null, Modifier.size((size * 0.58f).dp), tint = ink)
        else Text("${b.count}", color = ink, fontSize = (size * 0.46f).sp, lineHeight = (size * 0.5f).sp, fontWeight = FontWeight.Bold)
    }
}

/** The panel of the capsule: each transfer is a large row whose OK does the next sensible thing. */
@Composable
internal fun TvTransferPanel(t: TvTransfers, onDismiss: () -> Unit) {
    // A window of its own would measure anew: it keeps the interface size of the page.
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides density, LocalConfiguration provides config) { OnPanel {
            Box(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp), contentAlignment = Alignment.TopEnd) { TransferList(t, Modifier.width(460.dp), onDismiss) }
        } }
    }
}

@Composable
private fun TransferList(t: TvTransfers, modifier: Modifier, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val pace by c.downloads.pace.collectAsState()
    // What was here when the panel opened may all have been cancelled.
    LaunchedEffect(t.any) { if (!t.any) { delay(250); onDismiss() } }
    Column(modifier.panel(RoundedCornerShape(28.dp)).remoteLands().padding(vertical = 20.dp)) {
        // Read here, not in the list: a row that comes while the list is being measured is then never missed.
        val rows = t.downloads
        val update = t.update
        val going = rows.count { it.status in DownloadEntity.ACTIVE && it.status != DownloadEntity.PAUSED } + if (update is UpdateState.Downloading) 1 else 0
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Downloads", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            if (going > 0) Text("$going under way", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
        LazyColumn(Modifier.weight(1f, fill = false).focusGroup(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.id }) { d ->
                DownloadRow(d, pace[d.id], pause = { c.scope.launch { if (d.status == DownloadEntity.PAUSED) c.downloads.resume(d) else c.downloads.pause(d) } },
                    retry = { c.scope.launch { c.downloads.retry(d) } },
                    play = {
                        val uri = c.downloads.uriFor(d)
                        if (uri != null) { onDismiss(); actions.playOffline(VideoItem(id = d.videoId, title = d.title, channelName = d.channelName, thumbnail = d.thumbnail, durationSec = d.durationSec), uri) }
                    },
                    remove = { c.scope.launch { c.downloads.delete(d) } })
            }
            if (update !is UpdateState.Idle) item(key = "app") { UpdateRow(c, update, onDismiss) }
        }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvPill("View all") { onDismiss(); actions.openDownloads() }
            TvPill("Close") { onDismiss() }
        }
    }
}

@Composable
private fun DownloadRow(d: DownloadEntity, pace: Pace?, pause: () -> Unit, retry: () -> Unit, play: () -> Unit, remove: () -> Unit) {
    val (sign, act) = when (d.status) {
        DownloadEntity.DONE -> Icons.Rounded.PlayArrow to "Play"
        DownloadEntity.FAILED -> Icons.Rounded.Refresh to "Try again"
        DownloadEntity.PAUSED -> Icons.Rounded.PlayArrow to "Resume"
        DownloadEntity.MERGING -> null to "Saving"
        else -> Icons.Rounded.Pause to "Pause"
    }
    val detail = when (d.status) {
        DownloadEntity.RUNNING -> Format.meta(if (d.progress > 0f) percent(d.progress) else "Downloading", pace?.bytesPerSec?.takeIf { it > 0 }?.let { Format.bytes(it) + "/s" }, d.qualityLabel)
        DownloadEntity.PAUSED -> Format.meta("Paused at ${percent(d.progress)}", d.qualityLabel)
        DownloadEntity.MERGING -> "Putting the file together"
        DownloadEntity.DONE -> Format.meta("Saved", d.totalBytes.takeIf { it > 0 }?.let(Format::bytes), d.qualityLabel)
        DownloadEntity.FAILED -> d.error?.ifBlank { null } ?: "The download failed"
        else -> Format.meta("Waiting for its turn", d.qualityLabel)
    }
    TransferRow(
        d.title, detail, d.progress.takeIf { d.status in DownloadEntity.ACTIVE }, sign, act,
        busy = d.status == DownloadEntity.MERGING || (d.status == DownloadEntity.RUNNING && d.progress <= 0f),
        quiet = d.status == DownloadEntity.PAUSED,
        onClick = { when (d.status) { DownloadEntity.DONE -> play(); DownloadEntity.FAILED -> retry(); DownloadEntity.MERGING -> Unit; else -> pause() } },
        // A finished file is removed on the Downloads page, where that is asked twice.
        second = if (d.status == DownloadEntity.DONE) null else ({ SecondAct(if (d.status == DownloadEntity.FAILED) Icons.Rounded.DeleteOutline else Icons.Rounded.Close, if (d.status == DownloadEntity.FAILED) "Remove" else "Cancel", d.status != DownloadEntity.FAILED, remove) }),
    ) {
        Box(Modifier.width(92.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(StreamTubeTheme.extra.skeleton).border(1.dp, glassRim(StreamTubeTheme.extra.isDark, StreamTubeTheme.extra.glow.last()), RoundedCornerShape(10.dp))) { Poster(d.thumbnail, Modifier.fillMaxSize()) }
    }
}

/**
 * A new version on its way floats over every page, with its progress: up from the menu leads to it, and OK does the
 * next sensible thing. "Hide" puts it away until something new happens; it stays in the bar.
 */
@Composable
internal fun TvUpdateCard(focus: androidx.compose.ui.focus.FocusRequester, inMenu: Boolean, onHere: (Boolean) -> Unit, leave: () -> Unit, modifier: Modifier) {
    val c = LocalContainer.current
    val state by c.updater.state.collectAsState()
    val later = com.streamtube.app.ui.LocalSettings.current.updateLater
    val release = state.about
    // What it was about when it was put away.
    var hidden by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    // An available version is actionable before the first download as well.
    var begun by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var reached by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0f) }
    (state as? UpdateState.Downloading)?.let { d -> androidx.compose.runtime.SideEffect { begun = d.release.version; if (d.progress > 0f || !d.waiting) reached = d.progress } }
    val stage = "${release?.version} ${state::class.simpleName}"
    var here by remember { mutableStateOf(false) }
    val shown = release != null && hidden != stage && when (state) {
        is UpdateState.Available, is UpdateState.Ready -> !com.streamtube.app.data.update.AppUpdater.reminderActive(later, release.version, System.currentTimeMillis())
        else -> true
    }
    LaunchedEffect(shown) { if (!shown && here) { here = false; onHere(false); leave() } }
    if (!shown || release == null) return
    androidx.activity.compose.BackHandler(here) { leave() }
    val width by androidx.compose.animation.core.animateDpAsState(if (here) 540.dp else 408.dp, spring(dampingRatio = 0.9f, stiffness = 420f), label = "updateCard")
    OnPanel {
        Column(
            modifier.width(width).onFocusChanged { here = it.hasFocus; onHere(it.hasFocus) }
                .onPreviewKeyEvent {
                    // It stands by itself: up and down lead back to the page, left does so from its first button.
                    if (it.key != Key.DirectionUp && it.key != Key.DirectionDown) false
                    else { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) leave(); true }
                }
                .panel(RoundedCornerShape(28.dp)).focusGroup().padding(8.dp),
        ) {
            UpdateRow(c, state, onDismiss = {}, main = Modifier.focusRequester(focus), line = 8.dp, stopped = reached.takeIf { state is UpdateState.Available && begun == release.version }, floating = true) {
                if (here) {
                    SecondAct(Icons.Rounded.Info, "What's new", false) { c.updater.showDialog(true) }
                    SecondAct(Icons.Rounded.Close, "Hide", false) { leave(); hidden = stage }
                }
            }
            Text(
                if (here) "Press Back for your videos" else if (inMenu) "Press Up to reach this" else "To reach this: Back to the menu, then Up",
                Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1,
            )
        }
    }
}

@Composable
private fun UpdateRow(
    c: AppContainer, state: UpdateState, onDismiss: () -> Unit, main: Modifier = Modifier, line: androidx.compose.ui.unit.Dp = 4.dp, stopped: Float? = null, floating: Boolean = false,
    second: (@Composable RowScope.() -> Unit)? = null,
) {
    val release = state.about ?: return
    val (sign, act) = when (state) {
        is UpdateState.Downloading -> Icons.Rounded.Pause to "Pause"
        is UpdateState.Ready -> Icons.Rounded.InstallMobile to "Install"
        is UpdateState.Installing -> null to "Installing"
        is UpdateState.Error -> Icons.Rounded.Refresh to "Try again"
        else -> com.streamtube.app.ui.icons.AppIcons.Download to if (stopped != null) "Go on" else "Download"
    }
    val size = release.apkSize.takeIf { it > 0 }
    val detail = when (state) {
        is UpdateState.Downloading -> if (state.waiting) Format.meta("Waiting for the connection", percent(state.progress).takeIf { state.progress > 0f })
            else if (state.progress <= 0f) "Starting download" else Format.meta(percent(state.progress), size?.let { "${Format.bytes((it * state.progress).toLong())} of ${Format.bytes(it)}" })
        is UpdateState.Available if stopped != null -> "Paused at ${percent(stopped)}"
        is UpdateState.Ready -> "Ready to install"
        is UpdateState.Installing -> "Being installed"
        is UpdateState.Error -> state.message
        else -> Format.meta("New version", release.apkSize.takeIf { it > 0 }?.let(Format::bytes))
    }
    TransferRow(
        if (floating) "Update to 1-play ${release.version}" else "1-play ${release.version}", detail, (state as? UpdateState.Downloading)?.progress ?: stopped ?: if (floating && (state is UpdateState.Ready || state is UpdateState.Installing)) 1f else null, sign, act,
        onClick = {
            when (state) {
                is UpdateState.Downloading -> c.updater.stop()
                is UpdateState.Ready -> { onDismiss(); c.updater.install(release) }
                is UpdateState.Installing -> Unit
                else -> c.updater.fetch(release)
            }
        },
        second = second ?: { SecondAct(Icons.Rounded.Info, "What's new", false) { onDismiss(); c.updater.showDialog(true) } },
        main = main, line = line,
        busy = state is UpdateState.Installing || (state is UpdateState.Downloading && !state.waiting && state.progress <= 0f),
        quiet = stopped != null && state is UpdateState.Available || (state is UpdateState.Downloading && state.waiting),
    ) { Box(Modifier.width(if (floating) 52.dp else 92.dp).height(52.dp), contentAlignment = Alignment.Center) { WovenIcon(R.drawable.ic_logo_badge, 48.dp) } }
}

/** One transfer: its picture, its name, how far it is and what OK does; to its right, the other thing one may want. */
@Composable
private fun TransferRow(title: String, detail: String, progress: Float?, sign: ImageVector?, act: String, onClick: () -> Unit, second: (@Composable RowScope.() -> Unit)?, main: Modifier = Modifier, line: androidx.compose.ui.unit.Dp = 4.dp, busy: Boolean = false, quiet: Boolean = false, picture: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val ink = if (focused) scheme.background else scheme.onSurface
    val shape = RoundedCornerShape(20.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).then(main).onFocusChanged { focused = it.isFocused }.height(80.dp).clip(shape).drawBehind { drawRect(if (focused) scheme.onSurface else scheme.onSurface.copy(alpha = 0.07f)) }
                .pressable(onClick = onClick, corner = 20.dp, highlight = false, ring = false)
                .semantics { contentDescription = "$act: $title, $detail"; if (busy) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate else if (progress != null && progress.isFinite()) progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f) }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            picture()
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, color = ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, color = ink.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (progress != null || busy) com.streamtube.app.ui.components.DownloadTrack(
                    if (busy) null else progress, Modifier.padding(top = 7.dp).fillMaxWidth().height(line.coerceAtMost(5.dp)),
                    ink = ink, quiet = quiet || focused, describe = false,
                )
            }
            if (sign != null) Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(sign, null, Modifier.size(24.dp), tint = ink)
                Text(act, color = ink.copy(alpha = 0.86f), fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        second?.invoke(this)
    }
}

/** The button at the end of a row. What can't be taken back is asked once more, in the same place. */
@Composable
private fun SecondAct(icon: ImageVector, label: String, asks: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure, focused) { if (sure) { if (focused) delay(4_000); sure = false } }
    val scheme = MaterialTheme.colorScheme
    val lit = if (sure) scheme.error else scheme.onSurface
    val ink = if (!focused) scheme.onSurface else if (sure) scheme.onError else scheme.background
    val name = if (sure) "Sure?" else label
    Column(
        Modifier.width(64.dp).onFocusChanged { focused = it.isFocused }.height(80.dp).clip(RoundedCornerShape(20.dp)).drawBehind { drawRect(if (focused) lit else scheme.onSurface.copy(alpha = 0.07f)) }
            .pressable(onClick = { if (asks && !sure) sure = true else onClick() }, corner = 20.dp, highlight = false, ring = false).semantics { contentDescription = if (sure) "Press OK again to cancel" else label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = ink)
        Text(name, color = ink.copy(alpha = 0.86f), fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** The same, at the foot of the side menu. */
@Composable
internal fun TvTransferEntry(t: TvTransfers, open: Boolean, tall: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    if (!t.any) {
        // It may end while its panel is open or the remote is on it: neither is left behind for the next one.
        androidx.compose.runtime.SideEffect { t.open = false; t.held = false }
        return
    }
    val b = brief(t.downloads, t.update)
    var focused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val glow = StreamTubeTheme.extra.glow
    val ink = if (focused) scheme.background else scheme.onSurface
    Row(
        modifier.height(tall).onFocusChanged { focused = it.isFocused; t.held = it.isFocused }.clip(RoundedCornerShape(16.dp))
            .drawBehind { if (focused) drawRect(scheme.onSurface) else drawRect(Brush.linearGradient(glow.map { it.copy(alpha = 0.22f) })) }
            .pressable(onClick = { t.open = true }, corner = 16.dp, highlight = false, ring = false).semantics { contentDescription = "Downloads, ${b.text}" }.padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ring(b, ink, 26)
        if (open) Text(b.text, Modifier.padding(start = 16.dp), color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
    if (t.open) TvTransferPanel(t) { t.open = false }
}
