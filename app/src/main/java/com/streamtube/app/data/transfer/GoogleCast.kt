package com.streamtube.app.data.transfer

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.streamtube.app.data.net.Http
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject

/** A Chromecast, a TV with Google Cast built in, or a speaker group, as the home network tells of it. */
class CastDevice(val id: String, val name: String, val address: InetAddress, val port: Int)

/**
 * Google Cast without Google's own library. The app asks the device to open its YouTube receiver, and that receiver
 * to play a video. The device fetches the video from YouTube itself: at its own best quality, live streams included,
 * and the phone can be put away. Only the video's id and the position are sent, never an account, a cookie or an address
 * of a stream.
 */
object GoogleCast {
    class Session(val device: String, val videoId: String, val playing: Boolean)

    private const val YOUTUBE = "233637DE"
    private const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    private const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    private const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
    private const val MDX = "urn:x-cast:com.google.youtube.mdx"
    private const val BIND = "https://www.youtube.com/api/lounge/bc/bind"
    private val videoId = Regex("[A-Za-z0-9_-]{11}")

    private val _session = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _session
    private val one = Mutex()
    private var lounge: Lounge? = null

    /** The devices at home, for as long as somebody looks. */
    fun devices(context: Context): Flow<List<CastDevice>> = callbackFlow {
        val nsd = context.getSystemService(NsdManager::class.java) ?: run { close(); return@callbackFlow }
        val found = LinkedHashMap<String, CastDevice>()
        // Older Androids look up one name at a time.
        val waiting = ArrayDeque<NsdServiceInfo>()
        var busy = false
        fun next() {
            val info = synchronized(waiting) { if (busy) null else waiting.removeFirstOrNull()?.also { busy = true } } ?: return
            fun done() { synchronized(waiting) { busy = false }; next() }
            @Suppress("DEPRECATION")
            runCatching {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) = done()
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host
                        if (host != null && atHome(host)) {
                            fun text(key: String) = info.attributes[key]?.toString(Charsets.UTF_8)?.trim().orEmpty()
                            val id = text("id").ifEmpty { info.serviceName }
                            val list = synchronized(found) {
                                found[info.serviceName] = CastDevice(id, text("fn").ifEmpty { info.serviceName }.take(60), host, info.port)
                                found.values.distinctBy { it.id }.sortedBy { it.name.lowercase() }
                            }
                            trySend(list)
                        }
                        done()
                    }
                })
            }.onFailure { done() }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) { close() }
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { synchronized(waiting) { waiting.addLast(info) }; next() }
            override fun onServiceLost(info: NsdServiceInfo) {
                trySend(synchronized(found) { found.remove(info.serviceName); found.values.distinctBy { it.id }.sortedBy { it.name.lowercase() } })
            }
        }
        val started = runCatching { nsd.discoverServices("_googlecast._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }
        if (started.isFailure) close()
        awaitClose { if (started.isSuccess) runCatching { nsd.stopServiceDiscovery(listener) } }
    }

    /** Only devices on the home network are ever talked to. */
    internal fun atHome(a: InetAddress) = a.isSiteLocalAddress || a.isLinkLocalAddress || (a is java.net.Inet6Address && a.address[0].toInt() and 0xFE == 0xFC)

    /** Plays [video] on [device] from [seconds] on. */
    suspend fun play(context: Context, device: CastDevice, video: String, seconds: Long) = one.withLock {
        withContext(Dispatchers.IO) {
            require(videoId.matches(video) && atHome(device.address))
            val screen = open(context, device)
            val l = Lounge.join(screen)
            l.play(video, seconds)
            lounge = l
            _session.value = Session(device.name, video, playing = true)
        }
    }

    suspend fun resume(on: Boolean) = command { l -> l.send(if (on) "play" else "pause"); _session.value = _session.value?.let { Session(it.device, it.videoId, on) } }
    suspend fun seek(seconds: Long) = command { it.send("seekTo", "newTime" to seconds.coerceAtLeast(0).toString()) }
    suspend fun stop() = command { l -> try { l.send("stopVideo") } finally { lounge = null; _session.value = null } }

    private suspend fun command(block: (Lounge) -> Unit) = one.withLock { withContext(Dispatchers.IO) { block(lounge ?: throw IOException("Nothing is being cast")) } }

    /** Opens the YouTube receiver, and returns the name YouTube knows its screen by. */
    private fun open(context: Context, device: CastDevice): String {
        var failure: IOException? = null
        // Straight over the Wi-Fi first, which also gets past a VPN.
        for (way in HomeNetwork.ways(context)) {
            try {
                Socket().use { plain ->
                    way(plain)
                    plain.connect(InetSocketAddress(device.address, device.port), 4_000)
                    plain.soTimeout = 5_000
                    trusting.socketFactory.createSocket(plain, device.address.hostAddress, device.port, true).use { s ->
                        return screenOf(DataInputStream(s.getInputStream()), s.getOutputStream())
                    }
                }
            } catch (e: IOException) { failure = e }
        }
        throw failure ?: IOException("The device could not be reached")
    }

    /** The talk with the device, up to the name of its screen. */
    internal fun screenOf(from: DataInputStream, to: OutputStream): String {
        fun say(where: String, about: String, json: String) { to.write(frame("sender-0", where, about, json)); to.flush() }
        say("receiver-0", CONNECTION, """{"type":"CONNECT"}""")
        say("receiver-0", RECEIVER, """{"type":"LAUNCH","appId":"$YOUTUBE","requestId":1}""")
        var app: String? = null
        val until = System.nanoTime() + 25_000_000_000L
        while (System.nanoTime() < until) {
            val m = try { read(from) } catch (e: java.net.SocketTimeoutException) {
                say("receiver-0", HEARTBEAT, """{"type":"PING"}""")
                app?.let { say(it, MDX, """{"type":"getMdxSessionStatus"}""") }
                continue
            }
            val j = runCatching { JSONObject(m.payload) }.getOrNull() ?: continue
            when (j.optString("type")) {
                "PING" -> say(m.source, HEARTBEAT, """{"type":"PONG"}""")
                "LAUNCH_ERROR" -> throw IOException("The device could not open YouTube")
                "RECEIVER_STATUS" -> {
                    val apps = j.optJSONObject("status")?.optJSONArray("applications")
                    val mine = (0 until (apps?.length() ?: 0)).map { apps!!.getJSONObject(it) }.firstOrNull { it.optString("appId") == YOUTUBE }
                    val transport = mine?.optString("transportId").orEmpty()
                    if (app == null && transport.isNotEmpty()) {
                        app = transport
                        say(transport, CONNECTION, """{"type":"CONNECT"}""")
                        say(transport, MDX, """{"type":"getMdxSessionStatus"}""")
                    }
                }
                "mdxSessionStatus" -> j.optJSONObject("data")?.optString("screenId")?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        throw IOException("The device did not answer in time")
    }

    // ---- the frames of the Cast protocol: four bytes of length, then one small protobuf message

    internal class Message(val source: String, val about: String, val payload: String)

    internal fun frame(source: String, destination: String, about: String, payload: String): ByteArray {
        val body = java.io.ByteArrayOutputStream()
        fun number(n: Int) { var v = n; while (v > 0x7F) { body.write(v and 0x7F or 0x80); v = v ushr 7 }; body.write(v) }
        fun text(field: Int, s: String) { val b = s.toByteArray(); number(field shl 3 or 2); number(b.size); body.write(b) }
        number(1 shl 3); number(0) // protocol version 2.1.0
        text(2, source); text(3, destination); text(4, about)
        number(5 shl 3); number(0) // the payload is text
        text(6, payload)
        return java.nio.ByteBuffer.allocate(4 + body.size()).putInt(body.size()).put(body.toByteArray()).array()
    }

    internal fun read(from: DataInputStream): Message {
        val size = from.readInt()
        if (size !in 1..(256 * 1024)) throw IOException("Not a Cast device")
        val b = ByteArray(size).also(from::readFully)
        var at = 0
        fun number(): Long {
            var v = 0L; var shift = 0
            while (true) {
                if (at >= size || shift > 63) throw IOException("Broken message")
                val x = b[at++].toInt()
                v = v or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return v
                shift += 7
            }
        }
        val texts = HashMap<Int, String>()
        while (at < size) {
            val key = number().toInt()
            when (key and 7) {
                0 -> number()
                2 -> {
                    val n = number()
                    if (n !in 0..(size - at).toLong()) throw IOException("Broken message")
                    texts[key ushr 3] = String(b, at, n.toInt())
                    at += n.toInt()
                }
                else -> throw IOException("Broken message")
            }
        }
        return Message(texts[2].orEmpty(), texts[4].orEmpty(), texts[6].orEmpty())
    }

    /**
     * Every Cast device signs its own certificate, so there is no authority to ask. This is for the one socket to a
     * device at home and carries nothing private; everything to YouTube goes through the app's ordinary, checked client.
     */
    private val trusting: SSLContext by lazy {
        @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
        val any = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) = Unit
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(any), SecureRandom()) }
    }

    /** YouTube's side of it: what is played on a screen, and the remote control for it. */
    internal class Lounge private constructor(private val token: String, private val sid: String, private val group: String) {
        private var request = 1
        private var sent = 0

        fun play(video: String, seconds: Long) = send(
            "setPlaylist", "listId" to "", "currentTime" to seconds.coerceAtLeast(0).toString(), "currentIndex" to "-1", "audioOnly" to "false", "videoId" to video,
        )

        fun send(what: String, vararg with: Pair<String, String>) {
            val n = sent++
            val form = FormBody.Builder().add("count", "1").add("ofs", "$n").add("req0__sc", what)
            for ((k, v) in with) form.add("req0_$k", v)
            post(BIND.toHttpUrl().newBuilder().addQueryParameter("SID", sid).addQueryParameter("gsessionid", group)
                .addQueryParameter("RID", "${++request}").addQueryParameter("VER", "8").addQueryParameter("CVER", "1").build(), form.build(), token)
        }

        companion object {
            fun join(screen: String): Lounge {
                val answer = post("https://www.youtube.com/api/lounge/pairing/get_lounge_token_batch".toHttpUrl(), FormBody.Builder().add("screen_ids", screen).build(), null)
                val token = tokenOf(answer) ?: throw IOException("YouTube did not know the device")
                val form = FormBody.Builder().add("device", "REMOTE_CONTROL").add("id", java.util.UUID.randomUUID().toString()).add("name", "Phone")
                    .add("mdx-version", "3").add("pairing_type", "cast").add("app", "android-phone-13.14.55").build()
                val opened = post(BIND.toHttpUrl().newBuilder().addQueryParameter("RID", "1").addQueryParameter("VER", "8").addQueryParameter("CVER", "1").build(), form, token)
                val (sid, group) = sessionOf(opened) ?: throw IOException("YouTube did not open a session")
                return Lounge(token, sid, group)
            }

            internal fun tokenOf(answer: String): String? =
                runCatching { JSONObject(answer).getJSONArray("screens").getJSONObject(0).getString("loungeToken") }.getOrNull()?.takeIf { it.isNotEmpty() }

            internal fun sessionOf(answer: String): Pair<String, String>? {
                val sid = Regex("\"c\"\\s*,\\s*\"(.*?)\"").find(answer)?.groupValues?.get(1) ?: return null
                val group = Regex("\"S\"\\s*,\\s*\"(.*?)\"").find(answer)?.groupValues?.get(1) ?: return null
                return sid to group
            }

            private fun post(url: okhttp3.HttpUrl, form: FormBody, token: String?): String {
                val request = Request.Builder().url(url).post(form).header("Origin", "https://www.youtube.com")
                if (token != null) request.header("X-YouTube-LoungeId-Token", token)
                Http.client.newCall(request.build()).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("YouTube answered ${r.code}")
                    return r.body.string()
                }
            }
        }
    }
}
