package com.streamtube.app.data.net

import com.streamtube.app.data.innertube.InnerTube
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.downloader.Request as NpRequest

/** Bridges NewPipeExtractor's network calls to OkHttp. */
class NewPipeDownloader : Downloader() {
    override fun execute(request: NpRequest): Response {
        val locale = com.streamtube.app.data.innertube.contentLocaleState.current
        val method = request.httpMethod()
        val api = "/youtubei/v1/" in request.url()
        val data = request.dataToSend()?.let { raw ->
            if (!api || raw.firstOrNull()?.toInt() != '{'.code) raw
            else {
                val json = org.json.JSONObject(raw.decodeToString())
                val context = json.optJSONObject("context") ?: return@let raw
                context.optJSONObject("client")?.put("hl", locale.language)?.put("gl", locale.region)
                if (locale.restricted) {
                    val user = context.optJSONObject("user") ?: org.json.JSONObject()
                    context.put("user", user.put("enableSafetyMode", true).put("lockedSafetyMode", true))
                    json.remove("racyCheckOk")
                    json.remove("contentCheckOk")
                }
                json.toString().encodeToByteArray()
            }
        }
        val body = when {
            data != null -> data.toRequestBody()
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody()
            else -> null
        }
        val builder = Request.Builder()
            .url(request.url())
            .method(method, body)
            .header("User-Agent", Http.BROWSER_UA)
        for ((name, values) in request.headers()) {
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }
        if (api) builder.header("Accept-Language", locale.language).removeHeader("Content-Length")
        Http.client.newCall(builder.build()).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha challenge requested", request.url())
            }
            val text = response.body.string()
            if (com.streamtube.app.data.innertube.contentLocaleState.current !== locale) throw java.io.IOException("Content locale changed")
            if ("/search" in request.url()) runCatching { com.streamtube.app.data.innertube.QualityBadges.scan(text) }
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                text,
                response.request.url.toString(),
            )
        }
    }
}
