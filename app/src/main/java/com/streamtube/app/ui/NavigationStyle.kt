package com.streamtube.app.ui

/** Platform-independent inputs for the navigation-only material. */
internal object NavigationStyle {
    const val baseArgb = 0xFF09090CL
    const val solidArgb = 0xFF282B32L
    const val selectionTopArgb = 0x35FFFFFFL
    const val selectionBottomArgb = 0x20FFFFFFL
    const val surfaceTopArgb = 0xED343942L
    const val surfaceMiddleArgb = 0xD9242931L
    const val surfaceBottomArgb = 0xCF15181FL

    // Phone/tablet frosted graphite: lighter than the television material without losing
    // the contrast needed for white text even over a bright video thumbnail.
    const val mobileBaseArgb = 0xFF181E28L
    const val mobileSolidArgb = 0xFF303743L
    const val mobileSurfaceTopArgb = 0xF53E4652L
    const val mobileSurfaceMiddleArgb = 0xF0313945L
    const val mobileSurfaceBottomArgb = 0xEA222B37L

    fun mobileTint(writing: Boolean) = if (writing) 0.85f else 0.74f

    /** Smaller text keeps a stronger dark veil than monochrome glyphs alone. */
    fun tint(writing: Boolean) = if (writing) 0.81f else 0.69f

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
