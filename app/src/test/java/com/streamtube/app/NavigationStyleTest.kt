package com.streamtube.app

import com.streamtube.app.ui.NavigationStyle
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationStyleTest {
    private fun rgb(argb: Long) = List(3) { i -> ((argb shr (16 - i * 8)) and 0xff).toDouble() / 255 }
    private fun alpha(argb: Long) = ((argb shr 24) and 0xff).toDouble() / 255
    private fun over(top: List<Double>, opacity: Double, bottom: List<Double>) =
        top.zip(bottom) { a, b -> a * opacity + b * (1 - opacity) }
    private fun lum(rgb: List<Double>) = rgb.map { c ->
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }.zip(listOf(0.2126, 0.7152, 0.0722)) { c, w -> c * w }.sum()
    private fun contrast(ink: List<Double>, ground: List<Double>): Double {
        val a = lum(ink); val b = lum(ground)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }
    private val white = listOf(1.0, 1.0, 1.0)

    @Test fun navigationGlassDoesNotDependOnPageTheme() {
        assertTrue(NavigationStyle.captureBackdrop(true, true, false))
        assertFalse(NavigationStyle.captureBackdrop(false, true, false))
        assertFalse(NavigationStyle.captureBackdrop(true, false, false))
        assertFalse(NavigationStyle.captureBackdrop(true, true, true))
        assertEquals(1.0, alpha(NavigationStyle.solidArgb), 0.001)
    }

    @Test fun sweepTracksIntermediatePositionsAndCancelsOutside() {
        val a = NavigationStyle.sweep(55f, 200f, 4, false)!!
        val b = NavigationStyle.sweep(70f, 200f, 4, false)!!
        assertEquals(1, a.selected)
        assertEquals(1, b.selected)
        assertTrue(b.position > a.position)
        assertEquals(2, NavigationStyle.sweep(55f, 200f, 4, true)!!.selected)
        assertEquals(3, NavigationStyle.sweep(200f, 200f, 4, false)!!.selected)
        assertTrue(NavigationStyle.sweep(-1f, 200f, 4, false) == null)
        assertTrue(NavigationStyle.sweep(201f, 200f, 4, false) == null)
    }

    @Test fun navContrastEvenOnTheBrightestBackdropAndSelectedLens() {
        for (writing in listOf(false, true)) {
            val backdrop = over(rgb(NavigationStyle.baseArgb), NavigationStyle.tint(writing).toDouble(), white)
            val sheen = over(white, 0.07, backdrop)
            val selected = over(rgb(NavigationStyle.selectionTopArgb), alpha(NavigationStyle.selectionTopArgb), sheen)
            val ink = if (writing) white else over(white, 0.93, selected)
            assertTrue("writing=$writing contrast=${contrast(ink, selected)}",
                contrast(ink, selected) >= if (writing) 4.5 else 3.0)
        }
        for (argb in listOf(NavigationStyle.surfaceTopArgb, NavigationStyle.surfaceMiddleArgb, NavigationStyle.surfaceBottomArgb, NavigationStyle.solidArgb)) {
            val panel = over(rgb(argb), alpha(argb), white)
            val selected = over(rgb(NavigationStyle.selectionTopArgb), alpha(NavigationStyle.selectionTopArgb), panel)
            assertTrue("fallback contrast=${contrast(white, selected)}", contrast(white, selected) >= 4.5)
        }
    }

    @Test fun mobileFrostedMaterialMaintainsTextContrast() {
        for (writing in listOf(false, true)) {
            val backdrop = over(rgb(NavigationStyle.mobileBaseArgb), NavigationStyle.mobileTint(writing).toDouble(), white)
            val sheen = over(white, 0.07, backdrop)
            val selected = over(rgb(NavigationStyle.selectionTopArgb), alpha(NavigationStyle.selectionTopArgb), sheen)
            val ink = if (writing) white else over(white, 0.93, selected)
            assertTrue(contrast(ink, selected) >= if (writing) 4.5 else 3.0)
        }
        for (argb in listOf(NavigationStyle.mobileSurfaceTopArgb, NavigationStyle.mobileSurfaceMiddleArgb, NavigationStyle.mobileSurfaceBottomArgb, NavigationStyle.mobileSolidArgb)) {
            val panel = over(rgb(argb), alpha(argb), white)
            val selected = over(rgb(NavigationStyle.selectionTopArgb), alpha(NavigationStyle.selectionTopArgb), panel)
            assertTrue(contrast(white, selected) >= 4.5)
        }
    }

    @Test fun scrollCollapsesAndReverseExpandsWithoutOldMomentum() {
        var state = NavigationStyle.Scroll(false, 0f)
        state = NavigationStyle.scroll(state, -20f)
        assertFalse(state.compact)
        state = NavigationStyle.scroll(state, -14f)
        assertTrue(state.compact)
        assertEquals(0f, state.distanceDp)
        state = NavigationStyle.scroll(state, -200f)
        state = NavigationStyle.scroll(state, 8f)
        assertTrue(state.compact)
        state = NavigationStyle.scroll(state, 8f)
        assertFalse(state.compact)
        assertEquals(0f, state.distanceDp)
        assertEquals(state, NavigationStyle.scroll(state, Float.NaN))
    }
}
