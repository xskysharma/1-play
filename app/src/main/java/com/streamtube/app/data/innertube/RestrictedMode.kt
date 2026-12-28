package com.streamtube.app.data.innertube

import com.streamtube.app.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Anonymous per-video verification. Never infer safety from missing metadata. */
internal object RestrictedMode {
    class Blocked : java.io.IOException("Restricted mode could not verify this video")

    internal fun rating(response: JsonObject, id: String): Boolean? {
        val status = J.s(response, "/playabilityStatus/status")
        val video = J.s(response, "/videoDetails/videoId")
        val flags = listOf(
            J.bool(J.at(response, "/microformat/playerMicroformatRenderer/isFamilySafe")),
            J.bool(J.at(response, "/videoDetails/isFamilySafe")),
        )
        if (false in flags || video != null && video != id ||
            J.bool(J.at(response, "/videoDetails/isAgeRestricted")) == true ||
            (J.long(J.at(response, "/videoDetails/ageLimit")) ?: 0) >= 18 ||
            status in setOf("AGE_CHECK_REQUIRED", "AGE_VERIFICATION_REQUIRED", "CONTENT_CHECK_REQUIRED")
        ) return false
        return if (status == "OK" && video == id && true in flags) true else null
    }

    fun allowed(response: JsonObject, id: String) = rating(response, id) == true

    internal fun watchRating(html: String, id: String): Boolean? {
        val json = EndScreen.extractObject(html, "ytInitialPlayerResponse") ?: return null
        return (InnerTube.parse(json) as? JsonObject)?.let { rating(it, id) }
    }

    private suspend fun watchPage(id: String) = withContext(Dispatchers.IO) {
        val url = "https://www.youtube.com/watch".toHttpUrl().newBuilder()
            .addQueryParameter("v", id).addQueryParameter("hl", InnerTube.language)
            .addQueryParameter("gl", InnerTube.region).build()
        val req = Request.Builder().url(url).header("User-Agent", Http.BROWSER_UA)
            .header("Accept-Language", InnerTube.language).build()
        Http.client.newCall(req).execute().use {
            if (it.isSuccessful) watchRating(it.body.string(), id) else null
        }
    }

    suspend fun check(id: String) {
        if (!InnerTube.restricted) return
        if (!Regex("[a-zA-Z0-9_-]{11}").matches(id)) throw Blocked()
        val first = try {
            rating(InnerTube.call("player") { put("videoId", id) }, id)
        } catch (_: java.io.IOException) { null }
        if ((first ?: watchPage(id)) != true) throw Blocked()
    }
}
