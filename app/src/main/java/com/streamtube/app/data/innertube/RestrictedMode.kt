package com.streamtube.app.data.innertube

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

/** Anonymous, per-playback verification. No age, identity or decision history is stored. */
internal object RestrictedMode {
    class Blocked : java.io.IOException("Restricted mode could not verify this video")

    fun allowed(response: JsonObject, id: String): Boolean =
        J.s(response, "/playabilityStatus/status") == "OK" &&
            J.s(response, "/videoDetails/videoId") == id &&
            J.bool(J.at(response, "/microformat/playerMicroformatRenderer/isFamilySafe")) == true &&
            J.bool(J.at(response, "/videoDetails/isFamilySafe")) != false

    suspend fun check(id: String) {
        if (!InnerTube.restricted) return
        val response = InnerTube.call("player") { put("videoId", id) }
        if (!allowed(response, id)) throw Blocked()
    }
}
