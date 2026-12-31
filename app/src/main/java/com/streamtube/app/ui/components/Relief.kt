package com.streamtube.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.LocalTelevision
import com.streamtube.app.ui.theme.StreamTubeTheme

// A glass tint is only a foreground layer. Forcing its alpha to one would
// turn the TV's faint white highlight into a solid white tile in night mode.
internal fun reliefFace(surface: Color, background: Color): Color =
    if (surface.alpha == 1f) surface else surface.compositeOver(background)

/** The one fine line around cards, pills, panels and pictures. On black it is what tells one card from the next. */
internal fun hairline(dark: Boolean): Color = if (dark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.10f)

/** What a card is filled with: a step lighter than a dark page, and clean white on a light or coloured one. */
internal val cardFace: Color
    @Composable get() =
        if (StreamTubeTheme.extra.isDark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest

/** A flat card: one plain colour and a fine outline, with no bevel, light or shadow. */
@Composable
internal fun Modifier.relief(corner: Dp, surface: Color = cardFace): Modifier {
    val shape = RoundedCornerShape(corner)
    val filled = clip(shape).background(reliefFace(surface, MaterialTheme.colorScheme.background))
    // A TV card shows where the remote is with its own frame.
    return if (LocalTelevision.current) filled else filled.border(1.dp, hairline(StreamTubeTheme.extra.isDark), shape)
}
