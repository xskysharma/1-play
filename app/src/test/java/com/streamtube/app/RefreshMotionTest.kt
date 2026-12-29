package com.streamtube.app

import com.streamtube.app.ui.components.refreshMotion
import org.junit.Assert.*
import org.junit.Test

class RefreshMotionTest {
    @Test fun idleAndReducedMotionRemainNeutral() {
        val idle = refreshMotion(0f, 0f, true)
        assertEquals(1f, idle.scale, 0f)
        assertEquals(0f, idle.drop, 0f)
        assertEquals(idle, refreshMotion(1f, 2f, false))
    }
    @Test fun pullAndSpringAreBoundedEvenWithOvershoot() {
        val pull = refreshMotion(1f, 0f, true)
        val active = refreshMotion(1f, 1f, true)
        assertTrue(pull.scale > 1f)
        assertTrue(active.scale > pull.scale)
        for (distance in listOf(-20f, 0f, 1f, 100f, Float.NaN)) {
            for (settle in listOf(-20f, 0f, 1f, 100f, Float.POSITIVE_INFINITY)) {
                val m = refreshMotion(distance, settle, true)
                assertTrue(m.scale in 0.985f..1.17f)
                assertTrue(m.drop in -0.75f..8f)
            }
        }
    }
}
