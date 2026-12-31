package com.streamtube.app

import com.streamtube.app.data.account.AccountRepository
import com.streamtube.app.data.account.MemorySecureStore
import com.streamtube.app.data.innertube.InnerTube
import com.streamtube.app.data.innertube.SearchFilters
import com.streamtube.app.data.innertube.YouTubeWeb
import com.streamtube.app.data.model.ChannelItem
import com.streamtube.app.data.model.VideoItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The requests ported from the desktop app, against live YouTube. */
@RunWith(RobolectricTestRunner::class)
class LiveInnerTubeTest {

    @Test fun searchFilterEncoding() {
        // Matches the desktop app's encoder: date=this week, type=video.
        assertEquals("EgQIAxAB", SearchFilters(date = 3, type = 1).encode())
        assertEquals("CAI%3D".replace("%3D", "="), SearchFilters(sort = 2).encode())
        assertNull(SearchFilters().encode())
        assertEquals("EgJAAQ==", SearchFilters(live = true).encode())
    }

    @Test fun filteredSearch() = runBlocking {
        val all = YouTubeWeb.search("lofi hip hop", SearchFilters())
        assertTrue("results", all.items.size >= 10)
        assertNotNull("continuation", all.continuation)
        val channels = YouTubeWeb.search("marques brownlee", SearchFilters(type = 2))
        assertTrue("only channels: ${channels.items.map { it::class.simpleName }}", channels.items.isNotEmpty() && channels.items.all { it is ChannelItem })
        val recent = YouTubeWeb.search("news", SearchFilters(date = 2, type = 1))
        val videos = recent.items.filterIsInstance<VideoItem>()
        assertTrue("videos from today", videos.size >= 5)
        assertTrue("uploaded today: ${videos.map { it.uploadedText }}", videos.count { it.uploadedText?.let { t -> "hour" in t || "minute" in t || "second" in t } == true } >= videos.size * 3 / 4)
        val more = YouTubeWeb.searchMore(all.continuation!!)
        assertTrue("next page", more.items.isNotEmpty())
    }

    @Test fun aChannelsLiveAddressLeadsToItsStream() = runBlocking {
        assertNotNull(YouTubeWeb.liveNow("https://www.youtube.com/@NASA/live"))
    }

    @Test fun shortsFeed() = runBlocking {
        val (first, token) = YouTubeWeb.shortsFeed(null, null)
        // The first Short comes alone so that it can play at once; the sequence behind it brings the rest.
        assertTrue("shorts: $first", first.isNotEmpty())
        assertTrue(first.all { it.isShort && it.id.length == 11 })
        assertNotNull(token)
        val (next, _) = YouTubeWeb.shortsFeed(token, null)
        assertTrue("more shorts: $next", (first + next).distinctBy { it.id }.size >= 3)
        val (seeded, _) = YouTubeWeb.shortsFeed(null, first.first().id)
        assertTrue("seeded shorts", seeded.isNotEmpty())
    }

    @Test fun channelHome() = runBlocking {
        val home = YouTubeWeb.channelHome("UCBJycsmduvYEL83R_U4JriQ")
        assertTrue("shelves: ${home.shelves.map { it.title }}", home.shelves.size >= 2)
        assertTrue(home.shelves.all { it.title.isNotBlank() && it.items.isNotEmpty() })
    }

    @Test fun commentsSortAndImages() = runBlocking {
        val entry = YouTubeWeb.commentsEntry("q6fgVVmdpgY")
        assertNotNull(entry.token)
        val top = YouTubeWeb.comments(entry.token!!)
        assertTrue("comments", top.comments.size >= 10)
        assertNotNull("sort top", top.sortTopToken)
        assertNotNull("sort newest", top.sortNewToken)
        assertTrue(top.comments.all { it.id.isNotEmpty() && it.author.isNotEmpty() })
        assertTrue("signed out: no own-comment commands", top.comments.all { it.edit == null && it.deleteActions.isEmpty() })
        val newest = YouTubeWeb.comments(top.sortNewToken!!)
        assertTrue("newest", newest.comments.isNotEmpty())
        assertTrue("different order", newest.comments.map { it.id } != top.comments.map { it.id })
        val withReplies = top.comments.first { it.repliesToken != null }
        val replies = YouTubeWeb.comments(withReplies.repliesToken!!)
        assertTrue("replies", replies.comments.isNotEmpty())
        println("images on first page: " + top.comments.count { it.image != null })
        val more = YouTubeWeb.comments(top.continuation!!)
        assertTrue(more.comments.isNotEmpty())
    }

    @Test fun tvSignInCode() = runBlocking {
        val repo = AccountRepository(MemorySecureStore())
        val code = repo.startTvSignIn()
        assertTrue("user code ${code.userCode}", Regex("[A-Z0-9]{3,4}(-[A-Z0-9]{3,4}){1,2}").matches(code.userCode))
        assertTrue(code.activateUrl.startsWith("https://www.youtube.com/activate?user_code="))
        // Nobody approves it here: YouTube keeps answering "pending".
        assertEquals(com.streamtube.app.data.account.PollResult.Pending, repo.pollTvSignIn(code))
        assertNull(repo.tv.value)
        assertNull(repo.tvAuth())
    }

    @Test fun sapisidHashFormat() {
        val h = InnerTube.sapisidHash(mapOf("SAPISID" to "abc", "__Secure-3PAPISID" to "def"), nowSec = 1700000000)!!
        // SHA-1 of "1700000000 abc https://www.youtube.com"
        val expected = java.security.MessageDigest.getInstance("SHA-1").digest("1700000000 abc https://www.youtube.com".toByteArray()).joinToString("") { "%02x".format(it) }
        assertTrue(h.startsWith("SAPISIDHASH 1700000000_$expected"))
        assertTrue(h.contains("SAPISID3PHASH 1700000000_"))
        assertNull(InnerTube.sapisidHash(emptyMap()))
    }

    /** A real live stream, found and opened the way the app does, must reach back for hours. */
    @Test fun liveStreamsReachBack() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<StreamTubeApp>().container
        val live = app.youtube.search("news live 24/7", com.streamtube.app.data.SearchFilter.All).items
            .filterIsInstance<com.streamtube.app.data.model.VideoItem>().filter { it.isLive }
        val reach = live.take(4).map { v ->
            val dash = com.streamtube.app.data.innertube.YouTubeWeb.liveDash(v.id) ?: return@map v.id to "no DASH"
            val url = com.streamtube.app.player.LiveManifestParser.url(dash)
            val xml = com.streamtube.app.data.net.Http.mediaClient.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.body.bytes() }
            val m = com.streamtube.app.player.LiveManifestParser().parse(android.net.Uri.parse(url), xml.inputStream())
            v.id to (m.periodCount to m.timeShiftBufferDepthMs / 60_000)
        }
        println("LIVE-REACH $reach")
        org.junit.Assert.assertTrue("$reach", reach.any { (_, r) -> r is Pair<*, *> && (r.second as Long) >= 60 })
    }

    /**
     * YouTube sometimes stops handing out the far-reaching address. A live stream must then still open from
     * its other manifest, be known as live, and offer real qualities to choose from.
     */
    @Test fun liveStreamsAlwaysOpenWithQualities() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<StreamTubeApp>().container
        val live = app.youtube.search("news live 24/7", com.streamtube.app.data.SearchFilter.All).items
            .filterIsInstance<com.streamtube.app.data.model.VideoItem>().filter { it.isLive }.take(4)
        assertTrue("the search shows live streams as live", live.isNotEmpty())
        val seen = live.map { v ->
            val d = runCatching { app.youtube.video(v.id, forceRefresh = true) }.getOrElse { return@map "${v.id} failed ${it.message}" to false }
            val hls = d.hlsUrl?.let { u -> com.streamtube.app.data.net.Http.mediaClient.newCall(okhttp3.Request.Builder().url(u).build()).execute().use { it.body.string() } }.orEmpty()
            val heights = Regex("RESOLUTION=\\d+x(\\d+)").findAll(hls).map { it.groupValues[1].toInt() }.toSortedSet()
            "${v.id} live=${d.isLive} dash=${d.dashUrl != null} hls=$heights" to (d.isLive && com.streamtube.app.player.MediaSources.playable(d) && (heights.size > 1 || d.dashUrl != null))
        }
        println("LIVE-QUALITIES ${seen.map { it.first }}")
        assertTrue("${seen.map { it.first }}", seen.any { it.second })
    }

    /** A 4K upload has to come with every quality that YouTube lists for it, for playing and for saving. */
    @Test fun aFourKVideoOffersEveryQuality() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<StreamTubeApp>().container
        val seen = listOf("LXb3EKWsInQ", "aqz-KE-bpKQ").map { id ->
            val d = runCatching { app.youtube.video(id, forceRefresh = true) }.getOrElse { return@map "$id failed ${it.message}" to 0 }
            "$id ${d.videoStreams.map { it.height }.toSortedSet()} indexed ${d.videoStreams.filter { it.hasIndex }.map { it.height }.toSortedSet()}" to (d.videoStreams.maxOfOrNull { it.height } ?: 0)
        }
        println("QUALITIES ${seen.map { it.first }}")
        assertTrue("${seen.map { it.first }}", seen.any { it.second >= 2160 })
    }
}