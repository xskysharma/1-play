package com.streamtube.app

import com.streamtube.app.player.earlyStreamEnd
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Playback308Test {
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
