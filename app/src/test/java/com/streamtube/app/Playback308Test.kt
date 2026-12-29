package com.streamtube.app

import com.streamtube.app.player.earlyStreamEnd
import com.streamtube.app.player.finiteVideoAspect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Playback308Test {
    @Test fun malformedAspectRatioFallsBackBeforeLayout() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 0f, -0.5f)) {
            assertEquals(16f / 9f, finiteVideoAspect(bad), 0f)
        }
        assertEquals(9f / 16f, finiteVideoAspect(9f / 16f), 0f)
        assertEquals(21f / 9f, finiteVideoAspect(21f / 9f), 0f)
    }

    @Test fun interruptionDoesNotCompleteATrack() {
        assertTrue(earlyStreamEnd(75_000, 180_000, false))
        assertTrue(earlyStreamEnd(0, 180_000, false))
        assertFalse(earlyStreamEnd(179_500, 180_000, false))
        assertFalse(earlyStreamEnd(180_000, 180_000, false))
    }

    @Test fun liveAndUnknownDurationsAreExcluded() {
        assertFalse(earlyStreamEnd(5_000, 30_000, true))
        assertFalse(earlyStreamEnd(5_000, 0, false))
    }
}
