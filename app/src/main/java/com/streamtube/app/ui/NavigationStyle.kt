package com.streamtube.app.ui

/** Platform-independent inputs for the navigation-only material. */
internal object NavigationStyle {
    const val baseArgb = 0xFF09090CL
    const val solidArgb = 0xFF282B32L
    const val selectionTopArgb = 0x35FFFFFFL
    const val selectionBottomArgb = 0x20FFFFFFL
    const val surfaceTopArgb = 0xCF212129L
    const val surfaceMiddleArgb = 0xC00B0B10L
    const val surfaceBottomArgb = 0xC4040407L

    // Phone/tablet frosted graphite: lighter than the television material without losing
    // the contrast needed for white text even over a bright video thumbnail.
    const val mobileBaseArgb = 0xFF181E28L
    const val mobileSolidArgb = 0xFF303743L
    const val mobileSurfaceTopArgb = 0xD324242BL
    const val mobileSurfaceMiddleArgb = 0xC50F0F13L
    const val mobileSurfaceBottomArgb = 0xC8050508L

    // Only the visible shell shrinks; existing layout reserves and touch regions stay put.
    const val mobileBarTouchDp = 52
    const val mobileSeekTouchDp = 50
    const val mobileActionTouchDp = 48
    const val mobileSeekGlyphDp = 24
    data class SeekInk(val foreground: Long, val outline: Long)
    fun mobileSeekInk(dark: Boolean) = if (dark) SeekInk(0xFFFFFFFFL, 0xFF000000L)
        else SeekInk(0xFF000000L, 0xFFFFFFFFL)
    const val mobileActionFaceDp = 40
    fun mobileBarFaceDp(labels: Boolean, fontScale: Float = 1f) = when {
        !labels -> 44
        fontScale >= 1.4f -> mobileBarTouchDp
        else -> 48
    }

    /** Theme-aware mobile chrome only. TV and other existing graphite surfaces retain their material. */
    data class MobilePalette(
        val dark: Boolean, val base: Long, val solid: Long, val top: Long, val middle: Long, val bottom: Long,
        val ink: Long, val selectionTop: Long, val selectionBottom: Long,
        private val iconTint: Float,
        private val labelTint: Float,
    ) {
        fun tint(writing: Boolean) = if (writing) labelTint else iconTint
    }

    private val lightPalette = MobilePalette(false, 0xFFF7F9FCL, 0xFFE7EBF1L,
        0xD9FFFFFFL, 0xCDEEF1F6L, 0xC7DFE5EDL, 0xFF131923L, 0x24192332L, 0x12192332L, 0.52f, 0.62f)
    private val darkPalette = MobilePalette(true, 0xFF0B0D12L, mobileSolidArgb,
        0xD5242931L, 0xCC15191FL, 0xC80B0D12L, 0xFFFFFFFFL, 0x28FFFFFFL, 0x15FFFFFFL, 0.62f, 0.74f)
    private val amoledPalette = MobilePalette(true, 0xFF050608L, 0xFF090A0DL,
        0xDD17191EL, 0xD0090A0DL, 0xC8020304L, 0xFFFFFFFFL, 0x28FFFFFFL, 0x15FFFFFFL, 0.61f, 0.73f)

    fun mobilePalette(dark: Boolean, amoled: Boolean): MobilePalette = when {
        !dark -> lightPalette
        amoled -> amoledPalette
        else -> darkPalette
    }

    // The dock and action island float across artwork, including on a light page.
    // Use the same white symbols everywhere. The page still sets the temperature
    // of the glass and the ink of controls floating directly over the content.
    private val daylightDock = MobilePalette(true, 0xFF0F1016L, 0xFF303138L,
        0xC5171820L, 0xB806070BL, 0xB6040508L, 0xFFFFFFFFL, 0x22FFFFFFL, 0x16FFFFFFL, 0.63f, 0.755f)
    private val midnightDock = MobilePalette(true, 0xFF08090CL, 0xFF1D1E24L,
        0xC516161CL, 0xB8050608L, 0xB6020305L, 0xFFFFFFFFL, 0x24FFFFFFL, 0x18FFFFFFL, 0.61f, 0.745f)
    private val oledDock = MobilePalette(true, 0xFF010102L, 0xFF080809L,
        0xC1111115L, 0xB6000000L, 0xB9000000L, 0xFFFFFFFFL, 0x26FFFFFFL, 0x19FFFFFFL, 0.60f, 0.73f)

    fun dockPalette(dark: Boolean, amoled: Boolean) = when {
        !dark -> daylightDock
        amoled -> oledDock
        else -> midnightDock
    }

    /** A sampled surface is optional: never capture a video or use expensive layers on low-RAM/old devices. */
    fun useMobileBackdrop(glassBar: Boolean, floating: Boolean, inShorts: Boolean, playing: Boolean, lowMemory: Boolean, sdk: Int) =
        captureBackdrop(glassBar, floating, inShorts) && !playing && !lowMemory && sdk >= 31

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
