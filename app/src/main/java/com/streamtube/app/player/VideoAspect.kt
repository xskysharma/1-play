package com.streamtube.app.player

/** Media metadata can contain invalid sample aspect ratios. Never pass them
 * into Compose dimensions, window measurements or Android PiP parameters. */
internal fun finiteVideoAspect(ratio: Float): Float =
    ratio.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)
