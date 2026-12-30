package com.streamtube.app

import com.streamtube.app.data.innertube.AutomaticContentLocale
import com.streamtube.app.data.innertube.parseChannelVideos
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AutomaticChannelLocaleTest {
    @Test fun regionFollowsNetworkCountryWithDeviceFallback() {
        assertEquals("fr" to "IN", AutomaticContentLocale.resolve(Locale.CANADA_FRENCH, "in"))
        assertEquals("fr" to "CA", AutomaticContentLocale.resolve(Locale.CANADA_FRENCH, "invalid"))
        assertEquals("en" to "US", AutomaticContentLocale.resolve(Locale.ROOT, null))
        assertEquals("zh-TW" to "TW", AutomaticContentLocale.resolve(Locale.TAIWAN, null))
    }

    @Test fun channelSortsUseServerOperationsNotInventedSorts() {
        val json = Json.parseToJsonElement("""{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[
           {"tabRenderer":{"selected":true,"endpoint":{"browseEndpoint":{"params":"EgZ2aWRlb3PyBgQKAjoA"}},"content":{"chips":[
             {"chipViewModel":{"text":"Latest","selected":true}},
             {"chipViewModel":{"text":"Popular","tapCommand":{"innertubeCommand":{"continuationCommand":{"token":"server-popular"}}}}},
             {"chipViewModel":{"text":"Oldest","tapCommand":{"notContinuation":{"token":"not-an-operation"}}}}
           ]}}}
        ]}}}""")
        val sorts = requireNotNull(parseChannelVideos(json)).sorts
        assertEquals(listOf("Latest", "Popular"), sorts.map { it.title })
        assertNull(sorts[0].token)
        assertEquals("server-popular", sorts[1].token)
        assertTrue(sorts[0].selected)
    }

    @Test fun unknownTabDoesNotPretendToBeVideos() {
        val json = Json.parseToJsonElement("""{"contents":{"twoColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"selected":true,"content":{}}}]}}}""")
        assertNull(parseChannelVideos(json))
    }
}
