package com.streamtube.app

import com.streamtube.app.data.innertube.ChatEnded
import com.streamtube.app.data.innertube.InnerTube
import com.streamtube.app.data.innertube.Items
import com.streamtube.app.data.innertube.LiveChat
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.data.ytdlp.DownloadPlan
import com.streamtube.app.player.SmoothPlayback
import com.streamtube.app.ui.components.reliefFace
import com.streamtube.app.ui.theme.contrast
import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class Release313Test {
    private fun video(body: String) = Items.collect(InnerTube.parse("""{"videoRenderer":{"videoId":"jfKfPfyJRdk","title":{"simpleText":"Radio"},$body}}"""))
        .items.filterIsInstance<VideoItem>().single()

    /** The words on a badge follow the user's language. Its style doesn't. */
    @Test fun aLiveStreamIsKnownInEveryLanguage() {
        assertTrue(video(""""badges":[{"metadataBadgeRenderer":{"style":"BADGE_STYLE_TYPE_LIVE_NOW","label":"लाइव"}}]""").isLive)
        assertTrue(video(""""thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"style":"LIVE","text":{"simpleText":"EN DIRECTO"}}}]""").isLive)
        assertFalse(video(""""lengthText":{"simpleText":"3:33"},"thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"style":"DEFAULT","text":{"simpleText":"3:33"}}}]""").isLive)
        assertFalse("waiting for it is not watching it", Items.watching("12 waiting"))
    }

    /** A deleted message leaves the screen, and a chat that is over says so instead of looking quiet. */
    @Test fun chatFollowsModeratorsAndKnowsItsEnd() {
        val b = LiveChat.parse(InnerTube.parse("""{"continuationContents":{"liveChatContinuation":{
            "continuations":[{"invalidationContinuationData":{"continuation":"n","timeoutMs":10000}}],
            "actions":[{"removeChatItemAction":{"targetItemId":"m1"}},{"removeChatItemByAuthorAction":{"externalChannelId":"UCx"}}]}}}"""))
        assertEquals("n", b.next)
        assertTrue("m1" in b.removed)
        assertTrue("UCx" in b.removedAuthors)
        assertThrows(ChatEnded::class.java) { LiveChat.parse(InnerTube.parse("{}")) }
    }

    /** What yt-dlp would do with the filters of one quality. */
    private fun takes(tier: Int, w: Int, h: Int) = DownloadPlan.filters(tier).any { f ->
        Regex("""\[(aspect_ratio|width|height)(>=|<=|>|<)(\d+)]""").findAll(f).all { m ->
            val (what, how, than) = m.destructured
            val have = when (what) { "width" -> w.toDouble(); "height" -> h.toDouble(); else -> w.toDouble() / h }
            val n = than.toDouble()
            when (how) { ">=" -> have >= n; "<=" -> have <= n; ">" -> have > n; else -> have < n }
        }
    }

    @Test fun aDownloadTakesOnlyTheChosenQuality() {
        val sizes = mapOf(4320 to (7680 to 4320), 2160 to (3840 to 2160), 1440 to (2560 to 1440), 1080 to (1920 to 1080), 720 to (1280 to 720), 480 to (854 to 480), 360 to (640 to 360), 240 to (426 to 240), 144 to (256 to 144))
        for ((tier, _) in sizes) for ((other, size) in sizes) {
            assertEquals("$tier takes $other", tier == other, takes(tier, size.first, size.second))
            assertEquals("$tier takes upright $other", tier == other, takes(tier, size.second, size.first))
        }
        assertTrue("a wide film", takes(1080, 1920, 804))
        assertFalse(takes(720, 1920, 804))
        assertTrue("a square 4K film", takes(2160, 2880, 2160))
    }

    /** At twice the speed half of 60 pictures a second can't be shown by any 60 Hz screen: that is not a stutter. */
    @Test fun doubleSpeedIsNotMistakenForAStutter() {
        val s = SmoothPlayback()
        assertFalse(s.dropped(60, 1_000, 60f, 1_000, 2f)); assertFalse(s.dropped(60, 1_000, 60f, 5_000, 2f))
        assertFalse(s.dropped(95, 1_000, 60f, 10_000, 2f)); assertTrue("this one is", s.dropped(95, 1_000, 60f, 15_000, 2f))
    }

    /** 1, 2 and 3 GB televisions get the light path although they flag nothing; an ordinary phone keeps everything. */
    @Test fun smallTelevisionsAreKnownByTheirRealMemory() {
        val mb = 1_048_576L
        for (total in listOf(900, 1_450, 1_950, 2_850)) assertTrue("$total", com.streamtube.app.util.DeviceMemory.small(false, 256, total * mb, television = true))
        assertFalse(com.streamtube.app.util.DeviceMemory.small(false, 256, 3_800 * mb, television = true))
        assertFalse(com.streamtube.app.util.DeviceMemory.small(false, 256, 5_600 * mb, television = false))
        assertTrue(com.streamtube.app.util.DeviceMemory.small(false, 256, 1_900 * mb, television = false))
        assertFalse("unknown is not small", com.streamtube.app.util.DeviceMemory.small(false, 256, 0, television = true))
        for (heap in listOf(96, 192, 256, 512)) assertTrue(com.streamtube.app.util.DeviceMemory.videoBytes(heap * mb, true) <= com.streamtube.app.util.DeviceMemory.videoBytes(heap * mb, false))
    }

    /** Cards stand apart from the page by their colour or their outline, on black as on white. */
    @Test fun cardsStandApart() {
        for ((page, card, line) in listOf(Triple(Color.Black, Color(0xFF141417), Color.White.copy(alpha = 0.13f)), Triple(Color(0xFFFAFAFC), Color.White, Color.Black.copy(alpha = 0.10f))))
            assertTrue(contrast(reliefFace(line, card), page) >= 1.15f)
    }
}
