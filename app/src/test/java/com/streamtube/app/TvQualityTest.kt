package com.streamtube.app

import com.streamtube.app.data.innertube.InnerTube
import com.streamtube.app.data.innertube.Items
import com.streamtube.app.data.innertube.QualityBadges
import org.junit.Assert.assertEquals
import org.junit.Test

/** The resolution under a thumbnail is only ever what YouTube or the streams themselves say. */
class TvQualityTest {
    @Test fun durationFallbacks() {
        fun seconds(fields: String): Long {
            val page = Items.collect(InnerTube.parse("""{"videoRenderer":{"videoId":"sample12345",$fields}}"""))
            return (page.items.single() as com.streamtube.app.data.model.VideoItem).durationSec
        }
        assertEquals(3839L, seconds(""""lengthSeconds":"3839"""".trim()))
        assertEquals(75L, seconds(""""lengthText":{"simpleText":"HD"},"thumbnailOverlays":[
            {"thumbnailOverlayTimeStatusRenderer":{"text":{"simpleText":"CC"}}},
            {"thumbnailOverlayTimeStatusRenderer":{"text":{"simpleText":"1:15"}}}]"""))
        assertEquals(0L, seconds(""""lengthSeconds":30,"thumbnailOverlays":[{"thumbnailOverlayTimeStatusRenderer":{"style":"LIVE"}}]"""))
        assertEquals(0L, seconds(""""title":{"simpleText":"No duration"}"""))
    }

    private fun item(id: String, badges: String, title: String = "A video") =
        """{"videoRenderer":{"videoId":"$id","title":{"runs":[{"text":"$title"}]},"badges":[$badges]}}"""
    private fun badge(label: String) = """{"metadataBadgeRenderer":{"style":"BADGE_STYLE_TYPE_SIMPLE","label":"$label"}}"""

    @Test fun badgesInTheTextOfASearch() {
        QualityBadges.scan("[" + listOf(item("aaaaaaaaaa1", badge("4K") + "," + badge("CC")), item("aaaaaaaaaa2", badge("CC"), "Costa Rica in 4K"), item("aaaaaaaaaa3", badge("New") + "," + badge("8K"))).joinToString(",") + "]")
        assertEquals(listOf(2160, 0, 4320), listOf("aaaaaaaaaa1", "aaaaaaaaaa2", "aaaaaaaaaa3").map(QualityBadges::of))
    }

    @Test fun badgesInOtherAnswers() {
        Items.collect(InnerTube.parse("[" + item("bbbbbbbbbb1", badge("4K")) + "," + item("bbbbbbbbbb2", "", "8K test") + "]"))
        assertEquals(listOf(2160, 0), listOf("bbbbbbbbbb1", "bbbbbbbbbb2").map(QualityBadges::of))
    }

    @Test fun heightsGoByTheirNames() {
        assertEquals(2160, QualityBadges.heightOf(3840, 1600))
        assertEquals(1080, QualityBadges.heightOf(1080, 1920))
        assertEquals(1080, QualityBadges.heightOf(1440, 1080))
        assertEquals(listOf(null, "480p", "HD", "1080p", "1440p", "4K", "8K"), listOf(0, 480, 720, 1080, 1440, 2160, 4320).map(QualityBadges::name))
    }
}
