package com.streamtube.app.ui.screens.tv

import com.streamtube.app.ui.components.relief
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.sp
import com.streamtube.app.ui.components.pressable

/** True where buttons lie on the picture, which is dark at its edges in either theme. */
val LocalOverVideo = staticCompositionLocalOf { false }

/** True inside a pane that several buttons share: they have no glass of their own there. */
val LocalInPane = staticCompositionLocalOf { false }

/** One pane of glass under a group of buttons. Drawn behind them, not cut to it: the name of the one in focus stands over its edge. */
@Composable
fun TvPane(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) = Row(
    Modifier.drawBehind {
        val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(PaneShade, cornerRadius = round)
        drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.03f))), cornerRadius = round)
        val w = 1.dp.toPx()
        drawRoundRect(PaneRim, androidx.compose.ui.geometry.Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), round, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
    }.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    androidx.compose.runtime.CompositionLocalProvider(LocalInPane provides true) { content() }
}

private val PaneShade = Color(0xFF0B0C10).copy(alpha = 0.78f)
private val PaneRim = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.50f), Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.30f)))

/** A round glass button; the remote fills it with white light. In a pane its name stands over it, elsewhere beside its sign. */
@Composable
fun TvRound(icon: ImageVector?, label: String, modifier: Modifier = Modifier, named: Boolean = false, grows: Boolean = true, on: Boolean = false, size: androidx.compose.ui.unit.Dp = 46.dp, visibleLabel: String = label, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val grow = animateFloatAsState(if (focused) 1.04f else 1f, spring(dampingRatio = 0.80f, stiffness = 580f), label = "tvButton")
    val base = if (LocalOverVideo.current) Color.White else androidx.compose.material3.MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(percent = 50)
    val bare = LocalInPane.current
    Box {
        Row(
            modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value }.onFocusChanged { focused = it.isFocused }.height(size).defaultMinSize(minWidth = size).clip(shape)
                .drawBehind {
                    if (focused) drawRect(base.copy(alpha = 0.97f))
                    else if (on || !bare) drawRect(base.copy(alpha = if (on) 0.26f else 0.12f))
                }
                .then(if (bare || focused) Modifier else Modifier.border(1.dp, base.copy(alpha = 0.22f), shape))
                .pressable(onClick = onClick, corner = size / 2, highlight = false, ring = false).semantics { contentDescription = label }.padding(horizontal = (size - 24.dp) / 2),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            val ink = if (focused) (if (LocalOverVideo.current) Color(0xFF0B0D12) else androidx.compose.material3.MaterialTheme.colorScheme.background) else base
            if (icon != null) Icon(icon, null, Modifier.size(24.dp), tint = ink)
            if (named) Text(visibleLabel, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = if (icon != null) 8.dp else 4.dp, end = 4.dp))
        }
        if ((bare || grows) && focused && !named) TvOverName(label)
    }
}

/** A name over the button it belongs to, which takes no room of its own. */
@Composable
internal fun BoxScope.TvOverName(text: String) = Text(
    text, Modifier.align(Alignment.TopCenter).layout { inner, _ ->
        val p = inner.measure(androidx.compose.ui.unit.Constraints())
        layout(0, 0) { p.place(-p.width / 2, -p.height - 9.dp.roundToPx()) }
    }.background(Color(0xF01A1E27), RoundedCornerShape(10.dp)).border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 3.dp),
    color = Color.White, fontSize = 13.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
)

/** The channel in a row of buttons: its picture and its name, as wide as [nameWidth] allows. */
@Composable
fun TvChannel(name: String, avatar: String?, nameWidth: androidx.compose.ui.unit.Dp, size: androidx.compose.ui.unit.Dp = 46.dp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val grow = animateFloatAsState(if (focused) 1.03f else 1f, spring(dampingRatio = 0.88f, stiffness = 520f), label = "tvChannel")
    Box {
        Row(
            Modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value }.onFocusChanged { focused = it.isFocused }
                .height(size).relief(size / 2).drawBehind { if (focused) drawRect(Color.White.copy(alpha = 0.97f)) }
                .pressable(onClick = onClick, corner = size / 2, highlight = false, ring = false).semantics { contentDescription = "Open the channel $name" }.padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.streamtube.app.ui.components.Avatar(avatar, 34.dp, Modifier.border(1.dp, Color.White.copy(alpha = 0.5f), androidx.compose.foundation.shape.CircleShape), name = name)
            if (nameWidth >= 48.dp) Text(name, Modifier.padding(start = 9.dp).widthIn(max = nameWidth), color = if (focused) Color(0xFF0B0D12) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (focused) TvOverName("Open the channel")
    }
}
