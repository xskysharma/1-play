package com.streamtube.app.ui

/** Platform-independent inputs for the navigation-only material. */
internal object NavigationStyle {
    /** Smoked graphite. Light enough to stand out from a pure black page, dark enough for white symbols over a white one. */
    const val baseArgb = 0xFF2A2A30L
    /** Where nothing can be blurred behind it. */
    const val solidArgb = 0xFF2A2A30L
    const val inkArgb = 0xFFFFFFFFL
    /** The chosen place. */
    const val selectionArgb = 0x2EFFFFFFL
    const val lineArgb = 0x26FFFFFFL

    /** Words need more behind them than symbols do. */
    fun tint(writing: Boolean) = if (writing) 0.87f else 0.72f
    // Only the visible shell shrinks; existing layout reserves and touch regions stay put.
    const val mobileBarTouchDp = 52
    const val mobileSeekTouchDp = 50
    const val mobileActionTouchDp = 48
    const val mobileSeekGlyphDp = 24
    const val mobileActionFaceDp = 40
    fun mobileBarFaceDp(labels: Boolean, fontScale: Float = 1f) = when {
        !labels -> 44
        fontScale >= 1.4f -> mobileBarTouchDp
        else -> 48
    }

    /** A sampled surface is optional: never capture a video or use expensive layers on low-RAM/old devices. */
    fun useMobileBackdrop(glassBar: Boolean, floating: Boolean, inShorts: Boolean, playing: Boolean, lowMemory: Boolean, sdk: Int) =
        captureBackdrop(glassBar, floating, inShorts) && !playing && !lowMemory && sdk >= 31

    /** No backdrop recording on TV, Shorts, pages without a floating dock or solid-navigation mode. */
    fun captureBackdrop(glassBar: Boolean, floating: Boolean, inShorts: Boolean): Boolean =
        glassBar && floating && !inShorts

    /** Only a user's vertical movement can change the collapsed dock. */
    data class Scroll(val compact: Boolean, val distanceDp: Float)
    fun scroll(previous: Scroll, deltaDp: Float): Scroll {
        if (!deltaDp.isFinite() || deltaDp == 0f) return previous
        val distance = if (previous.distanceDp * deltaDp < 0f) deltaDp
            else (previous.distanceDp + deltaDp).coerceIn(-400f, 400f)
        val next = when {
            distance < -32f -> true
            distance > 14f -> false
            else -> previous.compact
        }
        // Reset after transition so old momentum never delays reversing direction.
        return Scroll(next, if (next != previous.compact) 0f else distance)
    }

    data class Sweep(val selected: Int, val position: Float)

    /** One continuous lens position, with discrete selection only for release and haptics. */
    fun sweep(x: Float, width: Float, count: Int, rtl: Boolean): Sweep? {
        if (!x.isFinite() || !width.isFinite() || width <= 0f || count <= 0 || x !in 0f..width) return null
        val scaled = x / width * count
        val physical = scaled.toInt().coerceIn(0, count - 1)
        val position = (scaled - 0.5f).coerceIn(0f, count - 1f)
        return if (rtl) Sweep(count - 1 - physical, count - 1f - position) else Sweep(physical, position)
    }
}
