package com.streamtube.app.ui.screens.tv

/** TV previews are decorative: never decode a full 4K/8K display-sized frame. */
internal fun tvHeroDecodeSize(width: Int, height: Int, lowMemory: Boolean): Pair<Int, Int> {
    val limitWidth = if (lowMemory) 640 else 1280
    val limitHeight = if (lowMemory) 360 else 720
    val w = (width.coerceAtLeast(1) * 0.72).toInt().coerceIn(1, limitWidth)
    val h = (height.coerceAtLeast(1) * 0.68).toInt().coerceIn(1, limitHeight)
    return w to h
}

/** A delayed remote seek is only valid for the same video, still on a seekable rail. */
internal fun tvPendingSeek(videoId: String?, currentId: String?, position: Long?, end: Long): Long? =
    position?.takeIf { videoId != null && videoId == currentId && end > 0 }?.coerceIn(0, end)
