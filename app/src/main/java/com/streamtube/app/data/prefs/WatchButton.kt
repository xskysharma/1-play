package com.streamtube.app.data.prefs

/** The buttons under a video: which of them there are, their order, and which are hidden. */
enum class WatchButton(val key: String, val title: String) {
    Rate("rate", "Like and dislike"),
    Pip("pip", "Small window"),
    Share("share", "Share"),
    Download("download", "Download"),
    Save("save", "Save to playlist"),
    Later("later", "Watch later"),
    Transcript("transcript", "Transcript"),
    Lyrics("lyrics", "Lyrics"),
    Audio("audio", "Audio only"),
    Queue("queue", "Queue");

    companion object {
        /** The stored order. Names it doesn't know are passed over, and buttons it doesn't have yet keep their usual place at the end. */
        fun order(encoded: String): List<WatchButton> =
            (encoded.split(',').mapNotNull { key -> entries.firstOrNull { it.key == key } } + entries).distinct()

        /** The order with [button] one place earlier (-1) or later (1). */
        fun move(encoded: String, button: WatchButton, delta: Int): String {
            val order = order(encoded).toMutableList()
            val from = order.indexOf(button)
            val to = from + delta
            if (to in order.indices) { order.removeAt(from); order.add(to, button) }
            return order.joinToString(",") { it.key }
        }
    }
}
