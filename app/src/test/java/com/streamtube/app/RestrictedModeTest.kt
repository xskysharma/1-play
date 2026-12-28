package com.streamtube.app

import com.streamtube.app.data.innertube.RestrictedMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestrictedModeTest {
    @Test fun requirePositiveSafetyAndCorrectVideo() {
        fun allows(flag: String, status: String = "OK", id: String = "a") = RestrictedMode.allowed(
            Json.parseToJsonElement("""{"playabilityStatus":{"status":"$status"},"videoDetails":{"videoId":"$id"},"microformat":{"playerMicroformatRenderer":{"isFamilySafe":$flag}}}""").jsonObject, "a")
        assertTrue(allows("true"))
        assertFalse(allows("false"))
        assertFalse(allows("null"))
        assertFalse(allows("true", "LOGIN_REQUIRED"))
        assertFalse(allows("true", id = "b"))
    }
}
