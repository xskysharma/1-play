package com.streamtube.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.theme.StreamTubeTheme

/** Outlines a pill or card that already has its own colour. */
@Composable
fun Modifier.raised(corner: Dp): Modifier = border(1.dp, hairline(StreamTubeTheme.extra.isDark), RoundedCornerShape(corner))
