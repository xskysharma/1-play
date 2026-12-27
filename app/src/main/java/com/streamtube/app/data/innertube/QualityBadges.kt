package com.streamtube.app.data.innertube

import com.streamtube.app.data.model.VideoDetails
import java.util.concurrent.ConcurrentHashMap

/**
 * The best picture a video is known to have, by its id: from the 4K and 8K badges in YouTube's own answers, and
 * from the streams of videos that were read. A video that isn't here is unknown, never guessed at.
 */
object QualityBadges {
    private const val ROOM = 3_000
    private val best = ConcurrentHashMap<String, Int>()

    /** The height the video is offered in, or 0 where nothing is known. */
    fun of(id: String): Int = best[id] ?: 0

    /** Notes the streams of a video that was read, and says what is known now. */
    fun note(details: VideoDetails): Int {
        val height = details.videoStreams.asSequence().plus(details.muxedStreams.asSequence())
            .maxOfOrNull { heightOf(it.width, it.height) } ?: 0
        if (height > of(details.id)) put(details.id, height)
        return of(details.id)
    }

    /** Notes the badges of one item. */
    internal fun note(id: String, labels: Iterable<String?>) {
        val height = labels.maxOfOrNull(::heightOf) ?: 0
        if (height > of(id)) put(id, height)
    }

    /**
     * Reads the badges straight from a search answer's text: the extractor leaves them out. Looks only for the
     * badge itself and the item it stands in, so an answer without any costs a single pass.
     */
    fun scan(answer: String) {
        for (label in LABELS) {
            val badge = "\"label\":\"$label\""
            var at = answer.indexOf(badge)
            while (at >= 0) {
                val item = answer.lastIndexOf(ITEM, at)
                val id = if (item < 0) -1 else item + ITEM.length
                if (id > 0 && id + 11 < answer.length && answer[id + 11] == '"' && answer.lastIndexOf("\"metadataBadgeRenderer\"", at) > id)
                    note(answer.substring(id, id + 11), listOf(label))
                at = answer.indexOf(badge, at + badge.length)
            }
        }
    }

    /** What YouTube calls a picture of this size: a wide film of 3840 x 1600 is 2160p, an upright clip goes by its width. */
    fun heightOf(width: Int, height: Int): Int = when {
        height <= 0 -> 0
        width <= 0 -> height
        else -> maxOf(minOf(width, height), maxOf(width, height) * 9 / 16)
    }

    /** The short name of a height, for a tag. */
    fun name(height: Int): String? = when {
        height <= 0 -> null
        height >= 4000 -> "8K"
        height >= 2000 -> "4K"
        height >= 1300 -> "1440p"
        height == 1080 -> "1080p"
        height >= 700 -> "HD"
        else -> "${height}p"
    }

    private fun heightOf(label: String?) = when (label) { "8K" -> 4320; "4K", "2160p" -> 2160; "1080p" -> 1080; else -> 0 }

    private fun put(id: String, height: Int) {
        if (best.size >= ROOM) best.keys.take(ROOM / 3).forEach(best::remove)
        best[id] = height
    }

    private val LABELS = listOf("4K", "8K", "1080p", "2160p")
    private const val ITEM = "\"videoRenderer\":{\"videoId\":\""
}
