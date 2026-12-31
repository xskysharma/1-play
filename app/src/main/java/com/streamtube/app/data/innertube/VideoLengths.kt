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
    /** What a card shows for a video whose list said nothing of it: its length, or that it is (or will be) on air. */
    data class Fact(val seconds: Long = 0, val live: Boolean = false, val upcoming: Boolean = false)

    private data class Entry(val fact: Fact, val until: Long)
    private val cache = LinkedHashMap<String, Entry>()
    private val publicId = Regex("[A-Za-z0-9_-]{11}")

    fun seconds(id: String, response: JsonElement): Long = fact(id, response).seconds

    fun fact(id: String, response: JsonElement): Fact {
        if (J.s(response, "/videoDetails/videoId") != id) return Fact()
        fun yes(path: String) = J.at(response, path)?.toString() == "true"
        if (yes("/videoDetails/isUpcoming")) return Fact(upcoming = true)
        if (yes("/videoDetails/isLive") || yes("/microformat/playerMicroformatRenderer/liveBroadcastDetails/isLiveNow")) return Fact(live = true)
        return Fact(J.long(J.at(response, "/videoDetails/lengthSeconds"))?.takeIf { it > 0 } ?: 0)
    }

    suspend fun lookup(id: String): Fact = gate.withLock {
        if (!publicId.matches(id)) return Fact()
        cache[id]?.takeIf { it.until > SystemClock.elapsedRealtime() }?.let { return it.fact }
        val fact = try {
            fact(id, InnerTube.call("player") { put("videoId", id) })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Fact()
        }
        // A length never changes; a stream ends, and one that waits begins.
        val ttl = if (fact.seconds > 0) 3_600_000L else 120_000L
        cache[id] = Entry(fact, SystemClock.elapsedRealtime() + ttl)
        if (cache.size > 512) cache.remove(cache.keys.first())
        fact
    }
}
