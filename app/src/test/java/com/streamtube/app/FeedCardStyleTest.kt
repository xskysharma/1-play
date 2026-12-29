package com.streamtube.app

import com.streamtube.app.ui.components.feedCardStyle
import org.junit.Assert.*
import org.junit.Test

class FeedCardStyleTest {
    @Test fun roundFrameAndPosterKeepConsistentInset() {
        for (width in listOf(150f, 264f, 300f, 340f, 420f, 560f)) {
            val style = feedCardStyle(width, true, false)
            assertEquals(style.inset, style.outerRadius - style.posterRadius)
            assertTrue(style.side > 0)
            assertTrue(style.gap > 0)
        }
    }
    @Test fun compactGridMovesActionButtonsBelowTitle() {
        assertTrue(feedCardStyle(180f, true, false).compact)
        assertTrue(feedCardStyle(299f, false, false).compact)
        assertFalse(feedCardStyle(300f, true, false).compact)
        assertFalse(feedCardStyle(560f, true, true).compact)
        assertTrue(feedCardStyle(90f, true, false).stacked)
        assertFalse(feedCardStyle(180f, true, false).stacked)
    }
    @Test fun squarePreferenceIsPreservedAtEveryWidth() {
        for (width in listOf(160f, 320f, 640f)) {
            val style = feedCardStyle(width, false, false)
            assertEquals(0, style.side)
            assertEquals(0, style.inset)
            assertEquals(0, style.outerRadius)
            assertEquals(0, style.posterRadius)
        }
    }
}
