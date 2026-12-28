package com.streamtube.app

import com.streamtube.app.data.innertube.Items
import com.streamtube.app.data.model.MediaStream
import com.streamtube.app.player.DashManifest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class Release307Test {
    @Test fun durationFallbacksRespectLiveBadges() {
        fun parse(fields: String) = Items.videoRenderer(Json.parseToJsonElement("""{"videoId":"abcdefghijk",$fields}"""))!!.durationSec
        assertEquals(71L, parse(""""durationMs":"71299""""))
        assertEquals(96L, parse(""""durationSeconds":96"""))
        assertEquals(69L, parse(""""thumbnail":{"badgeViewModel":{"badgeText":{"content":"1:09"}}}"""))
        assertEquals(0L, parse(""""durationSeconds":96,"thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"style":"LIVE"}}]"""))
    }

    @Test fun onlyUseLengthsForTheRequestedRecording() {
        fun length(fields: String) = com.streamtube.app.data.innertube.VideoLengths.seconds(
            "abcdefghijk", Json.parseToJsonElement("""{"videoDetails":{"lengthSeconds":"73",$fields}}"""))
        assertEquals(73L, length(""""videoId":"abcdefghijk""""))
        assertEquals(0L, length(""""videoId":"abcdefghijk","isLive":true"""))
        assertEquals(0L, length(""""videoId":"anotherfilm""""))
    }

    @Test fun shortsUseStructuredLength() {
        val item = Json.parseToJsonElement("""{"videoId":"abcdefghijk","lengthText":{"content":"0:37"}}""")
        assertEquals(37L, Items.shortsLockup(item)!!.durationSec)
    }

    @Test fun keepHdrAndSdrInSeparateAdaptiveGroups() {
        val sdr = MediaStream("https://example.org/test", 1, "video/webm", "vp09.00", 5000000,
            width = 3840, height = 2160, initEnd = 10, indexStart = 11, indexEnd = 20)
        val hdr = sdr.copy(itag = 2, codec = "vp09.02", qualityLabel = "2160p60 HDR")
        val mpd = DashManifest.build(120, listOf(sdr, hdr), emptyList(), emptyList())
        assertEquals(2, "<AdaptationSet ".toRegex().findAll(mpd).count())
    }
}
