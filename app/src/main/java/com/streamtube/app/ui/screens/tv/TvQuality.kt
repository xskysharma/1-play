package com.streamtube.app.ui.screens.tv

import android.net.ConnectivityManager
import android.os.SystemClock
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
