package com.streamtube.app

import com.streamtube.app.data.transfer.CastLink
import org.junit.Assert.*
import org.junit.Test

class CastLinkTest {
    @Test fun onlyPrivateNumericTargetsWithSessionToken() {
        val key = "af".repeat(24)
        val ok = "http://192.168.0.12:54321/$key"
        assertEquals(ok, CastLink.parse(ok)?.link)
        for (bad in listOf("127.0.0.1", "169.254.169.254", "8.8.8.8", "example.org", "10.1.2.333", "10.0.0.1@10.0.0.2"))
            assertNull(CastLink.parse(ok.replace("192.168.0.12", bad)))
        assertNull(CastLink.parse(ok.dropLast(1)))
        assertNull(CastLink.parse(ok.replace("54321", "443")))
    }

    @Test fun handoffAcceptsOnlyAVideoIdAndTime() {
        val body = "url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Dabcdefghijk%26t%3D25"
        assertEquals(CastLink.Video("abcdefghijk", 25), CastLink.decode(body))
        assertNull(CastLink.decode(body.replace(".com", ".com.example.org")))
        assertNull(CastLink.decode(body + "&extra=1"))
        assertNull(CastLink.decode("url=%"))
    }
}
