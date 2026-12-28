package com.streamtube.app.data.transfer

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** A short-lived handoff on trusted Wi-Fi. The receiver resolves its own streams.
 * Never forward cookies, account details, local paths or signed media URLs. */
internal class CastLink private constructor(val address: InetAddress, private val port: Int, private val token: String) {
    data class Video(val id: String, val seconds: Long)
    val link get() = "http://${address.hostAddress}:$port/$token"

    companion object {
        private val receiver = Regex("""http://([0-9]{1,3}(?:\.[0-9]{1,3}){3}):([0-9]{4,5})/([a-f0-9]{48})""")
        private val video = Regex("""https://www\.youtube\.com/watch\?v=([A-Za-z0-9_-]{11})&t=([0-9]{1,9})""")
        fun parse(input: String): CastLink? {
            val (ip, port, key) = receiver.matchEntire(input.trim())?.destructured ?: return null
            val octets = ip.split('.').map { part ->
                val n = part.toInt()
                if (n !in 0..255 || n.toString() != part) return null
                n.toByte()
            }
            val address = InetAddress.getByAddress(octets.toByteArray())
            if (!address.isSiteLocalAddress || port.toInt() !in 1024..65535) return null
            return CastLink(address, port.toInt(), key)
        }

        fun decode(body: String): Video? {
            if (!body.startsWith("url=")) return null
            val link = try { URLDecoder.decode(body.drop(4), "UTF-8") } catch (_: IllegalArgumentException) { return null }
            val (id, seconds) = video.matchEntire(link)?.destructured ?: return null
            return Video(id, seconds.toLong())
        }

        suspend fun receive(address: InetAddress, ready: (String) -> Unit): Video = withContext(Dispatchers.IO) {
            require(address.isSiteLocalAddress)
            ServerSocket(0, 1, address).use { server ->
                val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
                val target = CastLink(address, server.localPort, key)
                withContext(Dispatchers.Main) { ready(target.link) }
                server.soTimeout = 350
                val start = System.nanoTime()
                while (System.nanoTime() - start < 120_000_000_000L) {
                    currentCoroutineContext().ensureActive()
                    val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                    val sent = try { socket.use { target.read(it) } } catch (_: IOException) { null }
                    if (sent != null) return@withContext sent
                }
                throw SocketTimeoutException()
            }
        }
    }

    private fun read(socket: Socket): Video? {
        if (!socket.inetAddress.isSiteLocalAddress) return null
        socket.soTimeout = 1500
        val stream = socket.getInputStream().buffered()
        val header = StringBuilder()
        val start = System.nanoTime()
        while (!header.endsWith("\r\n\r\n")) {
            if (header.length >= 2048 || System.nanoTime() - start > 2_000_000_000L) return null
            val c = stream.read()
            if (c < 0) return null
            header.append(c.toChar())
        }
        val lines = header.lines()
        if (lines.first() != "POST /$token HTTP/1.1" || lines.any { it.startsWith("Transfer-Encoding:", true) }) return null
        val size = lines.singleOrNull { it.startsWith("Content-Length:", true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull()?.takeIf { it in 1..256 } ?: return null
        val data = ByteArray(size)
        for (i in data.indices) {
            if (System.nanoTime() - start > 2_000_000_000L) return null
            val c = stream.read()
            if (c < 0) return null
            data[i] = c.toByte()
        }
        val clip = decode(data.decodeToString()) ?: return null
        socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        return clip
    }

    suspend fun send(id: String, seconds: Long) = withContext(Dispatchers.IO) {
        val body = "url=" + URLEncoder.encode("https://www.youtube.com/watch?v=$id&t=$seconds", "UTF-8")
        require(decode(body) != null)
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address, port), 3500)
            socket.soTimeout = 3500
            val request = "POST /$token HTTP/1.1\r\nHost: ${address.hostAddress}:$port\r\n" +
                "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
            socket.getOutputStream().write(request.toByteArray())
            val status = ByteArray(13)
            java.io.DataInputStream(socket.getInputStream()).readFully(status)
            if (status.decodeToString() != "HTTP/1.1 200 ") throw IOException("Cast was not accepted")
        }
    }
}
