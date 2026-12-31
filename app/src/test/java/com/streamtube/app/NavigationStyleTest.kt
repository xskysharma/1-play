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

    /** White symbols and names on the dock, and on the chosen place in it, over the whitest and the blackest page. */
    @Test fun theDockCarriesWhiteInkOverAnyPage() {
        val black = listOf(0.0, 0.0, 0.0)
        val ink = rgb(NavigationStyle.inkArgb)
        assertEquals(white, ink)
        for (page in listOf(black, white)) for (writing in listOf(false, true)) {
            val glass = over(rgb(NavigationStyle.baseArgb), NavigationStyle.tint(writing).toDouble(), page)
            val chosen = over(rgb(NavigationStyle.selectionArgb), alpha(NavigationStyle.selectionArgb), glass)
            for (ground in listOf(glass, chosen)) assertTrue("writing=$writing ${contrast(ink, ground)}", contrast(ink, ground) >= if (writing) 4.5 else 3.0)
        }
        val solid = rgb(NavigationStyle.solidArgb)
        assertTrue(contrast(ink, over(rgb(NavigationStyle.selectionArgb), alpha(NavigationStyle.selectionArgb), solid)) >= 7.0)
    }

    /** On a pure black page the dock and its outline are still there to be seen. */
    @Test fun theDockStandsOutOnBlack() {
        val black = listOf(0.0, 0.0, 0.0)
        val glass = over(rgb(NavigationStyle.baseArgb), NavigationStyle.tint(false).toDouble(), black)
        val line = over(rgb(NavigationStyle.lineArgb), alpha(NavigationStyle.lineArgb), glass)
        assertTrue(contrast(glass, black) >= 1.2)
        assertTrue(contrast(line, black) >= 1.7)
    }
    @Test fun mobileVisibleShellShrinksWithoutShrinkingTouchRegionOrLargeLabels() {
        assertEquals(44, NavigationStyle.mobileBarFaceDp(false))
        assertEquals(48, NavigationStyle.mobileBarFaceDp(true))
        assertEquals(52, NavigationStyle.mobileBarFaceDp(true, 1.5f))
        assertEquals(52, NavigationStyle.mobileBarTouchDp)
        assertEquals(50, NavigationStyle.mobileSeekTouchDp)
        assertEquals(48, NavigationStyle.mobileActionTouchDp)
        assertEquals(24, NavigationStyle.mobileSeekGlyphDp)
        assertEquals(40, NavigationStyle.mobileActionFaceDp)
        assertTrue(NavigationStyle.mobileBarFaceDp(false) < NavigationStyle.mobileBarTouchDp)
        assertTrue(NavigationStyle.mobileSeekGlyphDp < NavigationStyle.mobileSeekTouchDp)
        assertTrue(NavigationStyle.mobileActionFaceDp < NavigationStyle.mobileActionTouchDp)
    }

    @Test fun sampledGlassRequiresSafeMobileHardwareAndNoPlayback() {
        assertTrue(NavigationStyle.useMobileBackdrop(true, true, false, false, false, 31))
        assertTrue(NavigationStyle.useMobileBackdrop(true, true, false, false, false, 37))
        assertFalse(NavigationStyle.useMobileBackdrop(true, true, false, true, false, 37))
        assertFalse(NavigationStyle.useMobileBackdrop(true, true, false, false, true, 37))
        assertFalse(NavigationStyle.useMobileBackdrop(true, true, false, false, false, 30))
        assertFalse(NavigationStyle.useMobileBackdrop(false, true, false, false, false, 37))
        assertFalse(NavigationStyle.useMobileBackdrop(true, true, true, false, false, 37))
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
