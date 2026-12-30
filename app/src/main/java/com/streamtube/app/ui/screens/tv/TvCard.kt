package com.streamtube.app.ui.screens.tv

import com.streamtube.app.ui.components.relief
import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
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


/** Flat tile with an inset focus ring. Changing focus requires no extra render layer. */
@Composable
fun TvCard(video: VideoItem, progress: Float, modifier: Modifier = Modifier, width: Dp? = 200.dp, fromHistory: Boolean = false, playlistId: Long? = null, menu: Boolean = true, onReach: () -> Unit = {}, onClick: () -> Unit) {
    val actions = LocalActions.current
    val c = LocalContainer.current
    val lowMemory = remember(c) {
        c.context.getSystemService(android.app.ActivityManager::class.java)?.let { it.isLowRamDevice || it.memoryClass in 1..128 } == true
    }
    val rounded = LocalSettings.current.roundedThumbnails
    val corner = if (rounded) 22.dp else 0.dp
    val posterShape = RoundedCornerShape(corner)
    var focused by remember { mutableStateOf(false) }
    var quality by remember(video.id) { mutableIntStateOf(TvQuality.known(c, video.id)) }
    LaunchedEffect(focused, video.id, lowMemory) { if (focused && menu && !lowMemory) { delay(240); TvQuality.find(c, video).let { if (it > quality) quality = it } } }
    Column(
        modifier.zIndex(if (focused) 1f else 0f).then(if (width == null) Modifier.fillMaxWidth() else Modifier.width(width))
            .onFocusChanged { if (it.isFocused && !focused) onReach(); focused = it.isFocused }
            .relief(corner)
            .border(if (focused) 2.dp else 1.dp,
                MaterialTheme.colorScheme.onSurface.copy(alpha = if (focused) 0.95f else 0.14f), posterShape)
            // Menu and Info do what holding OK does.
            .onPreviewKeyEvent {
                val code = it.nativeKeyEvent.keyCode
                if (!menu || (code != KeyEvent.KEYCODE_MENU && code != KeyEvent.KEYCODE_INFO)) false
                else { if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) actions.showVideoMenu(video, playlistId, fromHistory); true }
            }
            .pressable(onClick = onClick, onLongClick = if (menu) ({ actions.showVideoMenu(video, playlistId, fromHistory) }) else null, corner = corner, sink = 0.96f, highlight = false, ring = false),
    ) {
        VideoThumbnail(video, Modifier.fillMaxWidth(), shape = posterShape, progress = progress)
        val ink = MaterialTheme.colorScheme.onSurface
        Text(
            video.title.replace('\n', ' '), Modifier.padding(start = 8.dp, end = 8.dp, top = 9.dp), color = ink, fontSize = 16.sp, lineHeight = 20.sp,
            // The same weight in either state: a title that grew bold would break its lines anew.
            fontWeight = FontWeight.SemiBold, maxLines = if (width == null) 2 else 1, overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.padding(start = 8.dp, end = 8.dp, top = 3.dp, bottom = 8.dp).heightIn(min = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(video.channelName, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (quality > 0) QualityTag(quality, Modifier.padding(start = 8.dp))
        }
    }
}
