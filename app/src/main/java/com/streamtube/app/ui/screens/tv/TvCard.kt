package com.streamtube.app.ui.screens.tv

import com.streamtube.app.ui.components.relief
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.LocalContainer
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.VideoThumbnail
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.theme.StreamTubeTheme
import kotlinx.coroutines.delay

/**
 * How fast a held direction moves on. A remote repeats some twenty times a second, more than a list can follow;
 * at this pace each step is seen and the row glides. Single presses are never held back.
 */
internal class TvPace {
    private var last = 0L
    fun tooSoon(k: android.view.KeyEvent): Boolean {
        if (k.action != KeyEvent.ACTION_DOWN || k.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) return false
        if (k.repeatCount > 0 && k.eventTime - last in 0 until STEP) return true
        last = k.eventTime
        return false
    }
    companion object { const val STEP = 95L }
}


/**
 * A video on the TV: a pane of glass that rises to the remote, with a lit rim, its own edge below it and a soft
 * light in the accent colour around it. All of that is drawn, never blurred, and only for the one in focus.
 */
@Composable
fun TvCard(video: VideoItem, progress: Float, modifier: Modifier = Modifier, width: Dp? = 200.dp, fromHistory: Boolean = false, playlistId: Long? = null, menu: Boolean = true, onReach: () -> Unit = {}, onClick: () -> Unit) {
    val actions = LocalActions.current
    val c = LocalContainer.current
    val lowMemory = remember(c) {
        c.context.getSystemService(android.app.ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass in 1..128 } == true
    }
    val rounded = LocalSettings.current.roundedThumbnails
    val corner = if (rounded) 20.dp else 0.dp
    val posterShape = RoundedCornerShape(corner)
    var focused by remember { mutableStateOf(false) }
    // Read only while drawing: a card that rises is never built anew.
    val rise = animateFloatAsState(if (focused) 1f else 0f, if (lowMemory) androidx.compose.animation.core.snap() else spring(dampingRatio = 1f, stiffness = 570f), label = "tvCard")
    var quality by remember(video.id) { mutableIntStateOf(TvQuality.known(c, video.id)) }
    LaunchedEffect(focused, video.id, lowMemory) { if (focused && menu && !lowMemory) { delay(240); TvQuality.find(c, video).let { if (it > quality) quality = it } } }
    Column(
        modifier.zIndex(if (focused) 1f else 0f).then(if (width == null) Modifier.fillMaxWidth() else Modifier.width(width))
            .onFocusChanged { if (it.isFocused && !focused) onReach(); focused = it.isFocused }
            .then(if (lowMemory) Modifier else Modifier.graphicsLayer {
                val r = rise.value
                scaleX = 1f + 0.028f * r; scaleY = scaleX
            })
            .then(if (lowMemory) Modifier else Modifier.lifted(corner, rise::value))
            .relief(corner)
            .border(if (focused && lowMemory) 2.dp else 1.dp,
                MaterialTheme.colorScheme.onSurface.copy(alpha = if (focused && lowMemory) 0.95f else if (focused) 0.24f else 0.10f), posterShape)
            // Menu and Info do what holding OK does.
            .onPreviewKeyEvent {
                val code = it.nativeKeyEvent.keyCode
                if (!menu || (code != KeyEvent.KEYCODE_MENU && code != KeyEvent.KEYCODE_INFO)) false
                else { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) actions.showVideoMenu(video, playlistId, fromHistory); true }
            }
            .pressable(onClick = onClick, onLongClick = if (menu) ({ actions.showVideoMenu(video, playlistId, fromHistory) }) else null, corner = corner, sink = 0.96f, highlight = false, ring = false),
    ) {
        VideoThumbnail(video, Modifier.fillMaxWidth(), shape = posterShape, progress = progress) { if (focused && !lowMemory) Sheen() }
        val ink = MaterialTheme.colorScheme.onBackground
        Text(
            video.title.replace('\n', ' '), Modifier.padding(start = 8.dp, end = 8.dp, top = 9.dp), color = if (focused) ink else ink.copy(alpha = 0.92f), fontSize = 16.sp, lineHeight = 20.sp,
            // The same weight in either state: a title that grew bold would break its lines anew.
            fontWeight = FontWeight.SemiBold, maxLines = if (width == null) 2 else 1, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 8.dp).height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(video.channelName, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (quality > 0) QualityTag(quality, Modifier.padding(start = 8.dp))
        }
    }
}

/** The light around a thumbnail in focus, at the top of the item it is drawn behind. */
@Composable
private fun Modifier.lifted(cornerRadius: Dp, rise: () -> Float): Modifier {
    val glow = StreamTubeTheme.extra.glow
    // White around a picture is lost on a light page: there it is the accent.
    val light = !StreamTubeTheme.extra.isDark
    return drawWithCache {
        val poster = Size(size.width, size.width * 9f / 16f)
        val corner = cornerRadius.toPx()
        val halo = 12.dp.toPx()
        val ring = halo / RINGS
        val stroke = Stroke(ring * 1.6f)
        val edge = 2.dp.toPx()
        val deep = 3.dp.toPx()
        val top = if (light) glow.first() else Color.White
        val rim = Brush.verticalGradient(listOf(top, lerp(top, if (light) glow.last() else glow.first(), 0.35f)), endY = poster.height)
        val slab = Brush.verticalGradient(listOf(glow.first(), lerp(glow.last(), Color.Black, 0.45f)), endY = poster.height + deep)
        val aura = Brush.linearGradient(glow, Offset.Zero, Offset(poster.width, poster.height))
        fun DrawScope.around(by: Float, brush: Brush, alpha: Float, down: Float = 0f, stroke: Stroke? = null) = drawRoundRect(
            brush, Offset(-by, -by + down), Size(poster.width + 2 * by, poster.height + 2 * by), CornerRadius(corner + by), alpha, stroke ?: androidx.compose.ui.graphics.drawscope.Fill,
        )
        onDrawBehind {
            val r = rise().coerceIn(0f, 1f)
            if (r <= 0.01f) return@onDrawBehind
            // Thin rings that fade outwards look like light, for a small part of what a blur costs.
            for (i in 0 until RINGS) { val far = 1f - i / RINGS.toFloat(); around(edge + ring * (i + 0.5f), aura, 0.26f * far * far * r, deep * 0.6f, stroke) }
            around(edge, slab, r, deep * r)
            around(edge, rim, r)
        }
    }
}

private const val RINGS = 4

/** Light that runs over the glass once, when the remote rests on it: passing by costs nothing. */
@Composable
private fun BoxScope.Sheen() {
    val at = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(440); at.animateTo(1f, tween(340, easing = FastOutSlowInEasing)) }
    Box(Modifier.matchParentSize().drawBehind {
        val t = at.value
        if (t <= 0f || t >= 1f) return@drawBehind
        val band = size.width * 0.42f
        val x = -band + (size.width + band) * t
        drawRect(Brush.linearGradient(0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.30f), 1f to Color.Transparent, start = Offset(x, 0f), end = Offset(x + band, band * 0.45f)))
    })
}
