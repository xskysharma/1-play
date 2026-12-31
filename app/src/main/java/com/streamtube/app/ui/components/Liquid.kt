package com.streamtube.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.NavigationStyle
import com.streamtube.app.ui.theme.StreamTubeTheme
import dev.chrisbanes.haze.HazeState

/**
 * Navigation is one material on every theme: dark smoked glass with white symbols. The bar, search, the microphone,
 * the round buttons at the top and the small player all use it, so none of them can fade into a light, black or
 * coloured page.
 */
internal val NavigationInk = Color(NavigationStyle.inkArgb)
internal val NavigationSelection = Color(NavigationStyle.selectionArgb)
internal val NavigationLine = Color(NavigationStyle.lineArgb)

/** The same captured scroll content is shared by the top and bottom controls.
 * Null on playback, old/low-memory hardware and when navigation glass is off. */
internal val LocalNavigationBackdrop = staticCompositionLocalOf<HazeState?> { null }

/** The dock's material where nothing is blurred behind it. */
internal fun Modifier.navigationSurface(shape: Shape): Modifier =
    background(Color(NavigationStyle.solidArgb), shape).border(1.dp, NavigationLine, shape)

/** A quiet pill on the page itself: a plain veil of the text colour and a fine outline. */
@Composable
fun Modifier.capsule(shape: Shape = CircleShape): Modifier =
    clip(shape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)).border(1.dp, hairline(StreamTubeTheme.extra.isDark), shape)
