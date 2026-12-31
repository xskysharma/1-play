package com.streamtube.app

import com.streamtube.app.data.prefs.WatchButton
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchButtonTest {
    @Test fun nothingStoredMeansTheUsualOrder() = assertEquals(WatchButton.entries, WatchButton.order(""))

    @Test fun aNewerOrOlderAppsListLosesNoButton() {
        val order = WatchButton.order("share,teleport,share,rate")
        assertEquals(listOf(WatchButton.Share, WatchButton.Rate, WatchButton.Pip), order.take(3))
        assertEquals(WatchButton.entries.toSet(), order.toSet())
        assertEquals(WatchButton.entries.size, order.size)
    }

    @Test fun movingStopsAtBothEnds() {
        val once = WatchButton.move("", WatchButton.Share, -1)
        assertEquals(listOf(WatchButton.Rate, WatchButton.Share, WatchButton.Pip), WatchButton.order(once).take(3))
        val first = WatchButton.move(once, WatchButton.Share, -1)
        assertEquals(WatchButton.Share, WatchButton.order(first).first())
        assertEquals(first, WatchButton.move(first, WatchButton.Share, -1))
        assertEquals(WatchButton.order(""), WatchButton.order(WatchButton.move("", WatchButton.Queue, 1)))
    }
}
