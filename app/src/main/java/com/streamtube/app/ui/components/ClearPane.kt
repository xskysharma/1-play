package com.streamtube.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.NavigationStyle
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** A flat field or bar in the page's own colours, for what is written in the page's ink. */
@Composable
internal fun Modifier.clearEdge(shape: Shape): Modifier {
    val ink = MaterialTheme.colorScheme.onSurface
    return background(ink.copy(alpha = 0.07f), shape).border(1.dp, ink.copy(alpha = 0.16f), shape)
}

/**
 * The dock's smoked glass. With a [source] the page behind it is blurred and darkened; without one it is the same
 * colour, solid. [writing] is for panes with words on them, which need a deeper tint than symbols do.
 */
@Composable
internal fun BoxScope.ClearPane(
    face: Modifier, shape: Shape, source: HazeState?, writing: Boolean = false,
    controls: @Composable BoxScope.() -> Unit,
) {
    if (source == null) Box(face.navigationSurface(shape))
    else {
        val base = Color(NavigationStyle.baseArgb)
        Box(face.clip(shape).hazeEffect(source) {
            backgroundColor = base
            // Half the size looks the same once it is blurred, for a quarter of the work in each frame.
            inputScale = HazeInputScale.Fixed(.5f)
            blurRadius = 18.dp
            noiseFactor = 0f
            tints = listOf(HazeTint(base.copy(alpha = NavigationStyle.tint(writing))))
            fallbackTint = HazeTint(Color(NavigationStyle.solidArgb))
        }.border(1.dp, NavigationLine, shape))
    }
    controls()
}
