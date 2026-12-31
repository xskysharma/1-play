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
    // the picture reaches the edges of its card
    val inset = 0
    val outer = if (!rounded) 0 else if (compact) 16 else 20
    return FeedCardStyle(side, if (compact) 5 else 8, inset, outer, outer - inset, compact, width - 2 * (side + inset) < 116f)
}
