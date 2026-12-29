package com.streamtube.app.ui

/** Platform-independent inputs for the navigation-only material. */
internal object NavigationStyle {
    const val baseArgb = 0xFF09090CL
    const val solidArgb = 0xFF141419L
    const val selectionTopArgb = 0x3AFFFFFFL
    const val selectionBottomArgb = 0x20FFFFFFL
    const val surfaceTopArgb = 0xDA27272DL
    const val surfaceMiddleArgb = 0xE8101015L
    const val surfaceBottomArgb = 0xF009090CL

    /** Smaller text keeps a stronger dark veil than monochrome glyphs alone. */
    fun tint(writing: Boolean) = if (writing) 0.84f else 0.76f

    /** No backdrop recording on TV, Shorts, pages without a floating dock or solid-navigation mode. */
    fun captureBackdrop(glassBar: Boolean, floating: Boolean, inShorts: Boolean): Boolean =
        glassBar && floating && !inShorts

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
