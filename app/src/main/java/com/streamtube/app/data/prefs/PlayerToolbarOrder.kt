package com.streamtube.app.data.prefs

/** Stable keys for the configurable top-toolbar zone; unknown keys never hide new defaults. */
object PlayerToolbarOrder {
    val defaults = listOf("moment", "autoplay", "captions", "headphones", "speed")

    fun read(encoded: String): List<String> =
        (encoded.split(',').filter { it in defaults } + defaults).distinct()

    fun move(encoded: String, id: String, delta: Int, within: List<String> = defaults): String {
        val order = read(encoded).toMutableList()
        // A TV only presents a subset; one move swaps neighbours in that subset
        // without moving the other platform's tools.
        val positions = order.indices.filter { order[it] in within }
        val from = positions.indexOf(order.indexOf(id))
        if (from < 0 || delta !in listOf(-1, 1)) return order.joinToString(",")
        val to = from + delta
        if (to !in positions.indices) return order.joinToString(",")
        val source = positions[from]
        val destination = positions[to]
        order[source] = order[destination]
        order[destination] = id
        return order.joinToString(",")
    }
}
