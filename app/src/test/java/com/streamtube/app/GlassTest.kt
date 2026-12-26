package com.streamtube.app

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import com.streamtube.app.ui.components.GlassLook
import com.streamtube.app.ui.components.beadAccent
import com.streamtube.app.ui.components.beadInk
import com.streamtube.app.ui.components.liquidBase
import com.streamtube.app.ui.components.liquidTint
import com.streamtube.app.ui.screens.watch.VideoGlassBase
import com.streamtube.app.ui.screens.watch.videoTint
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Text on glass can be read whatever picture lies behind it. */
@RunWith(RobolectricTestRunner::class)
class GlassTest {
    private val accents = listOf(0xFFFF0033, 0xFF1E88E5, 0xFF00C853, 0xFFFFD600, 0xFFFFFFFF, 0xFF7C4DFF, 0xFFFF6D00, 0xFF00E5FF).map { Color(it) }

    @Test fun textKeepsItsContrast() {
        for (look in listOf("clear", "balanced", "solid")) for (accent in accents) for (behind in listOf(Color.White, Color.Black, Color(0xFFFFEB3B), Color(0xFF808080))) {
            for (base in listOf(Color(0xFF212121), Color(0xFF121212), Color.Black)) {
                val glass = GlassLook.over(behind, base, accent, look, dark = true)
                check("dark $look $accent on $behind", Color(0xFFF1F1F1), glass)
                check("dark grey $look $accent on $behind", GlassLook.secondaryText(true), glass)
                check("accent $look $accent", GlassLook.readable(accent, glass), glass)
            }
            val glass = GlassLook.over(behind, Color(0xFFF2F2F2), accent, look, dark = false)
            check("light $look $accent on $behind", Color(0xFF0F0F0F), glass)
            check("light grey $look $accent on $behind", GlassLook.secondaryText(false), glass)
        }
    }

    /** The clear glass of the bar and its panes, with the chosen place on it, over the worst picture. */
    @Test fun clearGlassKeepsItsContrast() {
        for (look in listOf("clear", "balanced", "solid")) for (dark in listOf(true, false)) {
            val ink = if (dark) Color(0xFFF1F1F1) else Color(0xFF0F0F0F)
            val pane = liquidBase(dark).copy(alpha = liquidTint(look)).compositeOver(if (dark) Color.White else Color.Black)
            // The light from above has mostly gone where the writing stands.
            val ground = Color.White.copy(alpha = 0.04f).compositeOver(pane)
            check("$look dark=$dark", ink.copy(alpha = 0.86f).compositeOver(ground), ground)
            for (accent in accents) {
                val veil = (if (dark) Color.White else Color.Black).copy(alpha = beadInk()).compositeOver(ground)
                check("$look dark=$dark chosen $accent", ink, accent.copy(alpha = beadAccent(dark) / 2).compositeOver(veil))
            }
        }
    }

    /** The player's glass over a white picture: icons at 3:1, writing at 4.5:1. */
    /** What stands on the accent stays easy to see from one end of its gradient to the other, for every accent. */
    @Test fun theAccentAndItsCompanionCarryTheSameInk() {
        for (bg in listOf(Color.Black, Color(0xFFFAFAFC))) for (plain in accents) {
            val accent = com.streamtube.app.ui.theme.readable(plain, bg)
            val ink = com.streamtube.app.ui.theme.onColorFor(accent); val other = com.streamtube.app.ui.theme.companion(accent)
            for (t in listOf(0f, 0.5f, 1f)) org.junit.Assert.assertTrue("$plain on $bg at $t", com.streamtube.app.ui.theme.contrast(ink, androidx.compose.ui.graphics.lerp(accent, other, t)) >= 2.9f)
        }
    }

    @Test fun videoGlassKeepsItsContrast() {
        for (look in listOf("clear", "balanced", "solid")) for (writing in listOf(true, false)) {
            val ground = VideoGlassBase.copy(alpha = videoTint(look, writing)).compositeOver(Color.White)
            val c = GlassLook.contrast(Color.White, ground)
            assertTrue("$look writing=$writing: $c", c >= if (writing) 4.5f else 3f)
        }
    }

    /** The TV's wallpaper and the panes on it, at their brightest and darkest spots, for every accent. */
    @Test fun wallpaperKeepsItsContrast() {
        for (dark in listOf(true, false)) for (accent in accents) {
            val bg = if (dark) Color(0xFF0C0C10) else Color(0xFFFAFAFC)
            val own = com.streamtube.app.ui.theme.readable(accent, bg)
            val picture = com.streamtube.app.ui.screens.tv.wallpaper(dark, own).asAndroidBitmap()
            val spots = (0 until picture.height).flatMap { y -> (0 until picture.width).map { x -> Color(picture.getPixel(x, y)) } }
            for (spot in listOf(spots.maxBy { it.luminance() }, spots.minBy { it.luminance() })) {
                val pane = Color.White.copy(alpha = if (dark) 0.05f else 0.2f).compositeOver(com.streamtube.app.ui.screens.tv.paneColour(dark).compositeOver(spot))
                for (ground in listOf(spot, pane)) {
                    check("dark=$dark $accent", if (dark) Color(0xFFF1F1F1) else Color(0xFF0F0F0F), ground)
                    check("grey dark=$dark $accent", if (dark) Color(0xFFC4CDDD) else Color(0xFF46536A), ground)
                }
            }
        }
    }

    /** A panel on the TV that shows the page behind it: writing stays readable over any page. */
    @Test fun frostKeepsItsContrast() {
        for (dark in listOf(true, false)) for (behind in accents + listOf(Color.White, Color.Black, Color(0xFF808080))) {
            val base = if (dark) Color(0xFF1B1D24) else Color(0xFFF2F4F8)
            val soft = Color(com.streamtube.app.ui.screens.tv.calmed(behind.toArgb(), dark))
            for (ground in listOf(soft, base.copy(alpha = 0.35f).compositeOver(soft))) {
                check("dark=$dark $behind", if (dark) Color(0xFFF1F1F1) else Color(0xFF0F0F0F), ground)
                check("grey dark=$dark $behind", if (dark) Color(0xFFC4CDDD) else Color(0xFF46536A), ground)
            }
        }
    }

    private fun check(what: String, text: Color, ground: Color) {
        val c = GlassLook.contrast(text, ground)
        assertTrue("$what: $c", c >= 4.5f)
    }
}
