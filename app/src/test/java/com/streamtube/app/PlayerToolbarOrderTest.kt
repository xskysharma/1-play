package com.streamtube.app

import com.streamtube.app.data.prefs.PlayerToolbarOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerToolbarOrderTest {
    @Test fun oldOrMissingPreferenceKeepsOriginalOrder() {
        assertEquals(PlayerToolbarOrder.defaults, PlayerToolbarOrder.read(""))
    }

    @Test fun staleAndDuplicateKeysCannotRemoveTools() {
        assertEquals(listOf("speed", "moment", "autoplay", "captions", "headphones"),
            PlayerToolbarOrder.read("unknown,speed,speed"))
    }

    @Test fun reorderStaysInsideZoneAndSurvivesSerialization() {
        val moved = PlayerToolbarOrder.move("", "speed", -1)
        assertEquals(listOf("moment", "autoplay", "captions", "speed", "headphones"), PlayerToolbarOrder.read(moved))
        val next = PlayerToolbarOrder.move(moved, "speed", -1)
        assertEquals(listOf("moment", "autoplay", "speed", "captions", "headphones"), PlayerToolbarOrder.read(next))
        assertEquals(next, PlayerToolbarOrder.move(next, "pip", -1))
        assertEquals(next, PlayerToolbarOrder.move(next, "moment", -1))
        assertEquals(next, PlayerToolbarOrder.move(next, "headphones", 1))
    }
    @Test fun televisionMovesOnlyTheTwoVisibleTools() {
        val tv = listOf("speed", "captions")
        val moved = PlayerToolbarOrder.move("", "speed", -1, tv)
        assertEquals(listOf("moment", "autoplay", "speed", "headphones", "captions"), PlayerToolbarOrder.read(moved))
        assertEquals(PlayerToolbarOrder.defaults, PlayerToolbarOrder.read(PlayerToolbarOrder.move(moved, "speed", 1, tv)))
    }
}
