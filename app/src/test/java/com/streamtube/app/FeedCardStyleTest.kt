package com.streamtube.app

import com.streamtube.app.ui.components.feedCardStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.components.reliefFace
import com.streamtube.app.ui.screens.tv.paneColour
import com.streamtube.app.ui.screens.tv.tvShelfWidth
import com.streamtube.app.ui.theme.contrast
import org.junit.Assert.*
import org.junit.Test

class FeedCardStyleTest {
    @Test fun tvGlassPreservesContrastAcrossTheWholeCard() {
        for (bg in listOf(Color(0xFF0A101D), Color.Black, Color(0xFFEFF4FC))) {
            val dark = bg != Color(0xFFEFF4FC)
            val face = reliefFace(paneColour(dark), bg)
            assertEquals(1f, face.alpha, 0.001f)
            val title = if (dark) Color.White else Color(0xFF0F1A2E)
            val channel = if (dark) Color(0xFFC4CDDD) else Color(0xFF46536A)
            for (end in listOf(face, lerp(face, Color.White, if (dark) .052f else .54f),
                    lerp(face, if (dark) Color.Black else Color(0xFF526887), if (dark) .10f else .03f))) {
                assertTrue(contrast(title, end) >= 7f)
                assertTrue(contrast(channel, end) >= 4.5f)
            }
            assertEquals(face, reliefFace(face, bg))
        }
    }

    @Test fun wholePostersFitBetweenTheSafeMargins() {
        for (room in listOf(240, 423, 697, 811, 1240, 1733)) for (size in listOf(164, 200, 252)) {
            val width = tvShelfWidth(room.dp, size.dp).value
            val columns = (room + 20f) / (width + 20f)
            assertTrue(width in 1f..size.toFloat())
            assertEquals(kotlin.math.round(columns), columns, .001f)
        }
    }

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
