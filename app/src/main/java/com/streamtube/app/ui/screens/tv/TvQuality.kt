package com.streamtube.app.ui.screens.tv

import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.AppContainer
import com.streamtube.app.data.innertube.QualityBadges
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.data.net.NetworkOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * How sharp a video is. Most answers of YouTube say so only for 4K and 8K, and only in a search. For the rest the
 * one video the remote rests on is read, as it would be when OK is pressed: the tag comes from its real streams,
 * and it starts at once. Moving on before that asks for nothing.
 */
internal object TvQuality {
    private const val REST = 1_500L
    private const val APART = 5_000L
    private const val PAUSE = 15 * 60_000L

    private val one = Mutex()
    private val asked = HashSet<String>()
    private var last = -APART
    private var quietUntil = 0L

    /** What is known without asking anyone. */
    fun known(c: AppContainer, id: String): Int {
        if (id.isBlank()) return 0
        return c.youtube.cachedDetails(id)?.let(QualityBadges::note) ?: QualityBadges.of(id)
    }

    /** Called while the remote is on [video], and cancelled as it leaves. */
    suspend fun find(c: AppContainer, video: VideoItem): Int {
        known(c, video.id).let { if (it > 0) return it }
        if (video.id.length != 11 || video.isLive || video.isUpcoming) return 0
        delay(REST)
        return one.withLock {
            delay((last + APART - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            if (!allowed(c) || video.id in asked) return known(c, video.id)
            last = SystemClock.elapsedRealtime()
            if (asked.size > 400) asked.clear()
            asked += video.id
            try { QualityBadges.note(c.youtube.video(video.id)) }
            catch (e: CancellationException) { throw e }
            // YouTube may be asking for patience: nothing more is read for a while.
            catch (_: Exception) { quietUntil = SystemClock.elapsedRealtime() + PAUSE; 0 }
        }
    }

    private fun allowed(c: AppContainer): Boolean {
        // The video that plays has the chip and the connection to itself.
        if (SystemClock.elapsedRealtime() < quietUntil || NetworkOptions.detoured || c.player.state.value.current != null) return false
        val net = c.context.getSystemService(ConnectivityManager::class.java) ?: return false
        return net.activeNetwork != null && !net.isActiveNetworkMetered
    }
}

/** One plain colour each: gold for 8K, blue for 4K, violet for 1440p, silver for HD, slate for the rest. */
private class Plate(val face: Color, val ink: Color)

private val Gold = Plate(Color(0xFFF6C244), Color(0xFF2E1B00))
private val Blue = Plate(Color(0xFF2468D8), Color.White)
private val Violet = Plate(Color(0xFF6C46D6), Color.White)
private val Silver = Plate(Color(0xFFD3DCE9), Color(0xFF17223A))
private val Slate = Plate(Color(0xFF566379), Color.White)

private fun plate(height: Int) = when { height >= 4000 -> Gold; height >= 2000 -> Blue; height >= 1300 -> Violet; height >= 700 -> Silver; else -> Slate }

/** How sharp the picture is. [large] is for the player and the big picture, [note] for a word beside it, such as Auto. */
@Composable
internal fun QualityTag(height: Int, modifier: Modifier = Modifier, large: Boolean = false, exact: Boolean = false, note: String? = null) {
    val name = QualityBadges.name(height)?.let { if (exact && height < 2000) "${height}p" else it } ?: return
    val p = plate(height)
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = listOfNotNull("Quality $name", note).joinToString(", ") }
            .background(p.face, RoundedCornerShape(if (large) 8.dp else 5.dp))
            .padding(horizontal = if (large) 10.dp else 6.dp, vertical = if (large) 4.dp else 1.5.dp).clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, color = p.ink, fontSize = if (large) 17.sp else 10.5.sp, lineHeight = if (large) 21.sp else 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp, maxLines = 1, softWrap = false)
        val beside = note ?: if (large && height >= 2000) "ULTRA HD" else null
        if (beside != null) Text(beside, Modifier.padding(start = 6.dp), color = p.ink, fontSize = if (large) 10.5.sp else 9.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false)
    }
}