package com.streamtube.app.player

/**
 * Notices when a device or a connection can't keep up with a video. The player then takes the next
 * lower quality for this video: an even 1080p is better to watch than a 4K that stutters.
 */
class SmoothPlayback {
    private var lastBad = NEVER
    private var lastShare = 0f
    private val stalls = ArrayDeque<Long>()

    /** After [dropped] said so: more than half of the pictures were left out. That is no quality anybody chose. */
    var slideshow = false; private set

    fun reset() { lastBad = NEVER; stalls.clear() }

    /**
     * [dropped] pictures were left out during [elapsedMs] of a video with [fps] played at [speed]. True: step down.
     * What counts is what is still seen: 60 pictures a second at 2x are 120, half of which no 60 Hz screen could
     * show anyway, so leaving those out is no stutter.
     */
    fun dropped(dropped: Int, elapsedMs: Long, fps: Float, now: Long, speed: Float = 1f): Boolean {
        if (elapsedMs < 500) return false
        val rate = (if (fps > 1f) fps else 30f)
        val source = rate * speed.coerceAtLeast(0.1f)
        val due = minOf(source, maxOf(rate, 60f))
        val share = 1f - ((source - dropped * 1000f / elapsedMs) / due).coerceIn(0f, 1f)
        if (share < 0.12f) return false
        // Once can be a seek or another app starting; twice within half a minute is the video itself.
        if (now - lastBad in 1..30_000) { val worst = minOf(share, lastShare); reset(); slideshow = worst > 0.5f; return true }
        lastBad = now
        lastShare = share
        return false
    }

    /** The video had to wait for the connection, not after a seek. True: step down. */
    fun stalled(now: Long): Boolean {
        stalls += now
        while (stalls.isNotEmpty() && now - stalls.first() > 90_000) stalls.removeFirst()
        if (stalls.size < 3) return false
        reset()
        return true
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2

        /**
         * Whether the quality may be lowered at all. What somebody chose for this video stays, and so does 1080p or more
         * set as the usual quality; [stepped] is what this class took itself, from where it may go down once more.
         */
        fun may(selected: Int, stepped: Int, byHand: Boolean): Boolean = !byHand && (selected < 1080 || selected == stepped)

        /** The next lower quality worth taking, or null: below 480p a picture isn't worth the evenness. */
        fun lower(heights: List<Int>, now: Int): Int? = heights.filter { it in 480 until now }.maxOrNull()
    }
}

/**
 * Notices a video that says it plays while nothing moves: the decoder of a TV can stop without an error, most of all
 * with 4K and 8K, and so can its sound. [frames] is how many pictures were shown so far, or -1 where none are expected.
 */
class StillWatch {
    enum class Still { Picture, Everything }

    private var position = Long.MIN_VALUE
    private var shown = Int.MIN_VALUE
    private var movedAt = 0L
    private var shownAt = 0L

    fun reset() { position = Long.MIN_VALUE; shown = Int.MIN_VALUE }

    fun look(now: Long, at: Long, frames: Int): Still? {
        if (position == Long.MIN_VALUE) { position = at; shown = frames; movedAt = now; shownAt = now; return null }
        if (at != position) { position = at; movedAt = now }
        if (frames < 0 || frames != shown) { shown = frames; shownAt = now }
        val still = if (now - movedAt >= 6_000) Still.Everything else if (now - shownAt >= 5_000) Still.Picture else null
        if (still != null) reset()
        return still
    }
}
