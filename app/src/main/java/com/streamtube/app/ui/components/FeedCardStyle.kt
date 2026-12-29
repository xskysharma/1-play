package com.streamtube.app.ui.components

/** Layout in dp. Artwork and frame have a matched radius/inset, including in compact grids. */
internal data class FeedCardStyle(
    val side: Int,
    val gap: Int,
    val inset: Int,
    val outerRadius: Int,
    val posterRadius: Int,
    val compact: Boolean,
    val stacked: Boolean,
)

internal fun feedCardStyle(width: Float, rounded: Boolean, edgeToEdge: Boolean): FeedCardStyle {
    val compact = width < 300f
    val side = if (!rounded) 0 else if (edgeToEdge || compact) 6 else 12
    val inset = if (!rounded) 0 else if (compact) 4 else 5
    val outer = if (!rounded) 0 else if (compact) 18 else 24
    return FeedCardStyle(side, if (compact) 5 else 7, inset, outer, outer - inset, compact, width - 2 * (side + inset) < 116f)
}
