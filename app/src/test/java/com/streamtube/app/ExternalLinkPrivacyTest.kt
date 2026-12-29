package com.streamtube.app

import com.streamtube.app.util.ExternalLinkPrivacy.clean
import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs on the JVM in both flavours; no Android SDK APIs are used by the cleaner. */
class ExternalLinkPrivacyTest {
    @Test
    fun removesOnlyKnownTrackersAndPreservesRawNavigation() {
        val cases = listOf(
            "https://example.com/post/a?utm_source=site&utm_medium=email&fbclid=abc#notes" to "https://example.com/post/a#notes",
            "https://example.com?gclid=x&gclid=y" to "https://example.com",
            "https://youtu.be/AbCdEf123_-?si=abc&t=74&list=PL%2Babc#comments" to "https://youtu.be/AbCdEf123_-?t=74&list=PL%2Babc#comments",
            "https://www.youtube.com/watch?si=abc&v=AbCdEf123_-&t=12&feature=share&gclid=x#t=12s" to "https://www.youtube.com/watch?v=AbCdEf123_-&t=12&feature=share#t=12s",
            "https://m.youtube.com/shorts/AbCdEf123_-?utm_campaign=one%20two&si=x" to "https://m.youtube.com/shorts/AbCdEf123_-",
            "https://YOUTU.BE/AbCdEf123_-?si=x&t=2#t=1h2m3s" to "https://YOUTU.BE/AbCdEf123_-?t=2#t=1h2m3s",
            "https://example.com/post?utm_source=&utm_id=#" to "https://example.com/post#",
        )
        for ((input, expected) in cases) {
            assertEquals(input, expected, clean(input))
            assertEquals("idempotence: $expected", expected, clean(expected))
        }
    }

    @Test
    fun ambiguousOrSensitiveLinksPassThroughExactly() {
        val untouched = listOf(
            "https://example.com/post?id=42&utm_source=mail",
            "https://example.com/post?ref=alice&utm_source=mail",
            "https://example.com/post?UTM_SOURCE=mail",
            "https://example.com/file?utm_source=mail",
            "https://example.com/reset-password?utm_source=mail",
            "https://example.com/magic-link?utm_source=mail",
            "https://secure.example.com/start?utm_source=mail",
            "https://example.com/foo?X-Amz-Signature=abc&utm_source=mail",
            "https://example.com/foo?sig=abc&utm_source=mail",
            "https://cdn.example.com/foo?utm_source=mail",
            "https://example.com/foo.mp4?utm_source=mail",
            "https://example.com/foo%2Fbar?utm_source=mail",
            "https://example.com/foo?utm_source=bad%xx",
            "https://accounts.google.com/o/oauth2/v2/auth?utm_source=mail",
            "https://www.google.co.in/device?utm_source=mail",
            "https://youtu.be/AbCdEf123_-?si=x&token=secret",
            "https://www.youtube.com/watch?v=AbCdEf123_-&si=x&v=other",
            "https://www.youtube.com/watch?si=x",
            "https://www.youtube.com/redirect?si=x",
            "https://example.com/foo?utm_source=mail#access_token=abc",
            "https://example.com/foo?utm_source=mail&&gclid=x",
            "https://example.com/foo?utm_source=mail;sig=abc",
            "https://example.com/foo?utm_source=mail&",
            "https://example.com/foo?%75tm_source=mail",
            "https://example.com:443/foo?utm_source=mail",
            "https://user@example.com/foo?utm_source=mail",
            "https://127.0.0.1/foo?utm_source=mail",
            "https://host.local/foo?utm_source=mail",
            "https://example.com\\@other.com/foo?utm_source=mail",
            "http://example.com/foo?utm_source=mail",
            "file:///foo?utm_source=mail",
            "mailto:a@example.com?utm_source=mail",
            "/tmp/a?utm_source=mail",
            " https://example.com/foo?utm_source=mail",
        )
        untouched.forEach { assertEquals(it, it, clean(it)) }
    }

    @Test
    fun workIsBoundedForOversizedUrls() {
        val long = "https://example.com/post?utm_source=" + "x".repeat(9000)
        assertEquals(long, clean(long))
    }
}
