package com.streamtube.app.ui.components

/** Indicator motion only. The Material3 pull distance still owns refresh threshold and request. */
internal data class RefreshMotion(val scale: Float, val drop: Float)

internal fun refreshMotion(distance: Float, settle: Float, animate: Boolean): RefreshMotion {
    if (!animate) return RefreshMotion(1f, 0f)
    val pull = if (distance.isFinite()) distance.coerceIn(0f, 1f) else 0f
    val spring = if (settle.isFinite()) settle.coerceIn(-0.15f, 1.15f) else 0f
    // Small rise on drag, a springy pulse on release, no layout resizing.
    return RefreshMotion(
        (1f + pull * 0.055f + spring * 0.095f).coerceIn(0.985f, 1.17f),
        (pull * 2f + spring * 5f).coerceIn(-0.75f, 8f),
    )
}
