package com.streamtube.app.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.data.innertube.QualityBadges

/** Metal and enamel: gold for 8K, blue for 4K, violet for 1440p, silver for HD, slate for the rest. */
private class Plate(val top: Color, val middle: Color, val low: Color, val side: Color, val ink: Color, val under: Color)

private val Gold = Plate(Color(0xFFFFF0BF), Color(0xFFF6C244), Color(0xFFD08A12), Color(0xFF7A4B04), Color(0xFF2E1B00), Color(0x8CFFF6D8))
private val Blue = Plate(Color(0xFF8CC8FF), Color(0xFF2F7DF0), Color(0xFF1A50C4), Color(0xFF0B2A72), Color.White, Color(0xB3082560))
private val Violet = Plate(Color(0xFFC9B4FF), Color(0xFF7D57E8), Color(0xFF5230B8), Color(0xFF2A1569), Color.White, Color(0xB3240F60))
private val Silver = Plate(Color(0xFFFFFFFF), Color(0xFFD3DCE9), Color(0xFFA3B0C5), Color(0xFF5C6A82), Color(0xFF17223A), Color(0xA6FFFFFF))
private val Slate = Plate(Color(0xFF8E9BB2), Color(0xFF5F6D86), Color(0xFF465268), Color(0xFF232B3A), Color.White, Color(0x99161D2B))

private fun plate(height: Int) = when { height >= 4000 -> Gold; height >= 2000 -> Blue; height >= 1300 -> Violet; height >= 700 -> Silver; else -> Slate }

/**
 * How sharp the picture is, as a small raised plate: it has a side, a face that catches the light and engraved letters.
 * [large] is for the player and the big picture, [note] for a word beside it, such as Auto. Everything is drawn once, nothing moves.
 */
@Composable
internal fun QualityTag(height: Int, modifier: Modifier = Modifier, large: Boolean = false, exact: Boolean = false, note: String? = null, word: Boolean = true) {
    val name = QualityBadges.name(height)?.let { if (exact && height < 2000) "${height}p" else it } ?: return
    val p = plate(height)
    val deep = if (large) 3.dp else 2.dp
    val round = if (large) 8.dp else 5.dp
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = listOfNotNull("Quality $name", note).joinToString(", ") }.drawWithCache {
            val d = deep.toPx(); val r = CornerRadius(round.toPx()); val face = Size(size.width, size.height - d); val line = 1.dp.toPx()
            val body = Brush.verticalGradient(0f to p.top, 0.46f to p.middle, 1f to p.low, endY = face.height)
            val gloss = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.06f)), endY = face.height * 0.5f)
            val edge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.12f)), endY = face.height)
            onDrawBehind {
                drawRoundRect(Color.Black.copy(alpha = 0.16f), Offset(0f, d * 1.7f), face, r)
                drawRoundRect(p.side, Offset(0f, d), face, r)
                drawRoundRect(body, Offset.Zero, face, r)
                drawRoundRect(gloss, Offset(line * 1.5f, line * 1.5f), Size(face.width - line * 3, face.height * 0.46f), CornerRadius((r.x - line * 1.5f).coerceAtLeast(0f)))
                drawRoundRect(edge, Offset(line / 2, line / 2), Size(face.width - line, face.height - line), r, style = Stroke(line))
            }
        }.padding(start = if (large) 10.dp else 6.dp, end = if (large) 10.dp else 6.dp, top = if (large) 3.dp else 0.5.dp, bottom = (if (large) 3.dp else 0.5.dp) + deep).clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val cut = TextStyle(shadow = Shadow(p.under, Offset(0f, if (large) 2.5f else 1.5f), 0.5f))
        Text(name, color = p.ink, fontSize = if (large) 17.sp else 10.5.sp, lineHeight = if (large) 21.sp else 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp, maxLines = 1, softWrap = false, style = cut)
        val beside = note ?: if (large && word && height >= 2000) "ULTRA HD" else null
        if (beside != null) Text(beside, Modifier.padding(start = 6.dp), color = p.ink.copy(alpha = 0.9f), fontSize = if (large) 10.5.sp else 9.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false)
    }
}
