package com.streamtube.app.data.innertube

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.put

/** A single guest request at a time, only for cards still visible after scrolling. */
internal object VideoLengths {
    private val gate = Mutex()
    private data class Entry(val seconds: Long, val until: Long)
    private val cache = LinkedHashMap<String, Entry>()
    private val publicId = Regex("[A-Za-z0-9_-]{11}")

    fun seconds(id: String, response: JsonElement): Long {
        if (J.s(response, "/videoDetails/videoId") != id ||
            J.at(response, "/videoDetails/isLive")?.toString() == "true" ||
            J.at(response, "/videoDetails/isUpcoming")?.toString() == "true") return 0
        return J.long(J.at(response, "/videoDetails/lengthSeconds"))?.takeIf { it > 0 } ?: 0
    }

    suspend fun lookup(id: String): Long = gate.withLock {
        if (!publicId.matches(id)) return 0
        cache[id]?.takeIf { it.until > SystemClock.elapsedRealtime() }?.let { return it.seconds }
        val length = try {
            seconds(id, InnerTube.call("player") { put("videoId", id) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            0L
        }
        val ttl = if (length > 0) 3_600_000L else 120_000L
        cache[id] = Entry(length, SystemClock.elapsedRealtime() + ttl)
        if (cache.size > 512) cache.remove(cache.keys.first())
        length
    }
}
