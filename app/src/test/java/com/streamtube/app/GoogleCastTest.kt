package com.streamtube.app

import com.streamtube.app.data.transfer.GoogleCast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GoogleCastTest {
    @Test fun aFrameIsReadBackAsItWasWritten() {
        val long = """{"type":"X","name":"${"é".repeat(400)}"}"""
        val m = GoogleCast.read(DataInputStream(ByteArrayInputStream(GoogleCast.frame("a", "b", "c", long))))
        assertEquals("a", m.source); assertEquals("c", m.about); assertEquals(long, m.payload)
    }

    /** The bytes a Cast device expects, worked out by hand from the protocol's message. */
    @Test fun aFrameHasTheProtocolsBytes() {
        val expected = byteArrayOf(0, 0, 0, 16, 0x08, 0, 0x12, 1, 's'.code.toByte(), 0x1A, 1, 'd'.code.toByte(), 0x22, 1, 'n'.code.toByte(), 0x28, 0, 0x32, 1, 'p'.code.toByte())
        assertArrayEquals(expected.also { it[3] = (it.size - 4).toByte() }, GoogleCast.frame("s", "d", "n", "p"))
    }

    /** A whole talk: launch, a heartbeat in between, another app's status first, then the screen's name. */
    @Test fun theScreenIsAskedForAndFound() {
        val answers = ByteArrayOutputStream()
        fun say(from: String, json: String) = answers.write(GoogleCast.frame(from, "sender-0", "ns", json))
        say("receiver-0", """{"type":"PING"}""")
        say("receiver-0", """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"E8C28D3C","transportId":"idle"}]}}""")
        say("receiver-0", """{"type":"RECEIVER_STATUS","status":{"applications":[{"appId":"233637DE","transportId":"web-7"}]}}""")
        say("web-7", """{"type":"mdxSessionStatus","data":{"screenId":"screen42"}}""")
        val sent = ByteArrayOutputStream()
        assertEquals("screen42", GoogleCast.screenOf(DataInputStream(ByteArrayInputStream(answers.toByteArray())), sent))
        val said = String(sent.toByteArray(), Charsets.ISO_8859_1)
        for (word in listOf("LAUNCH", "PONG", "web-7", "getMdxSessionStatus")) assertTrue(word, word in said)
        assertFalse("idle" in said)
    }

    @Test fun brokenOrHugeMessagesEndTheTalk() {
        for (bytes in listOf(byteArrayOf(0x7F, 0, 0, 0), byteArrayOf(0, 0, 0, 3, 0x12, 0x7F, 1)))
            assertThrows(IOException::class.java) { GoogleCast.read(DataInputStream(ByteArrayInputStream(bytes))) }
    }

    @Test fun onlyDevicesAtHomeAreTalkedTo() {
        for (a in listOf("192.168.1.9", "10.0.0.4", "172.16.3.3")) assertTrue(a, GoogleCast.atHome(InetAddress.getByName(a)))
        for (a in listOf("8.8.8.8", "142.250.1.1", "127.0.0.1")) assertFalse(a, GoogleCast.atHome(InetAddress.getByName(a)))
    }

    @Test fun youTubesAnswersAreRead() {
        assertEquals("T0", GoogleCast.Lounge.tokenOf("""{"screens":[{"screenId":"s","loungeToken":"T0"}]}"""))
        assertNull(GoogleCast.Lounge.tokenOf("""{"screens":[]}"""))
        assertEquals("SID1" to "G1", GoogleCast.Lounge.sessionOf("""300
[[0,["c","SID1","",8]],[1,["S","G1"]],[2,["loungeStatus",{}]]]"""))
        assertNull(GoogleCast.Lounge.sessionOf("[]"))
    }
}
