package com.streamtube.app

import com.streamtube.app.player.carPage
import org.junit.Assert.assertEquals
import org.junit.Test

class CarPageTest {
    private val items = listOf("a", "b", "c")
    @Test fun hostCanRequestAnEntireShelfOrAPartialPage() {
        assertEquals(items, carPage(items, 0, Int.MAX_VALUE))
        assertEquals(listOf("c"), carPage(items, 1, 2))
        assertEquals(emptyList<String>(), carPage(items, 2, 2))
    }

    @Test fun invalidPageRequestsNeverWrapBackToTheStart() {
        for ((offset, size) in listOf(-1 to 2, 0 to 0, 0 to -1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            assertEquals(emptyList<String>(), carPage(items, offset, size))
        }
    }
}
