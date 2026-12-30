package com.streamtube.app.data.innertube

import com.streamtube.app.data.innertube.J.get
import kotlinx.serialization.json.JsonElement

data class ChannelSort(val title: String, val token: String?, val selected: Boolean)
data class ChannelVideoPage(val page: ItemPage, val sorts: List<ChannelSort>)

/** Keep the channel's own order labels and operations, including localized labels.
 * Never manufacture a sort from a partial video list. */
internal fun parseChannelVideos(r: JsonElement): ChannelVideoPage? {
    val tabs = J.arr(J.at(r, "/contents/twoColumnBrowseResultsRenderer/tabs"))
    val selected = tabs.mapNotNull { it["tabRenderer"] }
        .firstOrNull { J.bool(it["selected"]) == true } ?: return null
    val url = J.s(selected, "/endpoint/commandMetadata/webCommandMetadata/url")
    val params = J.s(selected, "/endpoint/browseEndpoint/params")
    if (url?.substringBefore('?')?.trimEnd('/')?.endsWith("/videos") != true
        && params != "EgZ2aWRlb3PyBgQKAjoA") return null
    val content = selected["content"] ?: return null
    fun sort(title: String?, token: String?, active: Boolean): ChannelSort? =
        title?.takeIf { it.isNotBlank() && (active || !token.isNullOrBlank()) }
            ?.let { ChannelSort(it, if (active) null else token, active) }
    val modern = J.findAll(content, "chipViewModel").mapNotNull { chip ->
        val token = J.findAll(chip["tapCommand"], "continuationCommand")
            .firstNotNullOfOrNull { J.str(it["token"]) }
        sort(J.optText(chip["text"]), token, J.bool(chip["selected"]) == true)
    }
    val legacy = J.findAll(content, "chipCloudChipRenderer").mapNotNull { chip ->
        sort(J.optText(chip["text"]), J.s(chip, "/navigationEndpoint/continuationCommand/token"), J.bool(chip["isSelected"]) == true)
    }
    val options = modern.ifEmpty { legacy }.distinctBy { it.title }
    // A reset operation must always be available when switching between sorts.
    return ChannelVideoPage(Items.collect(content), options.takeIf { it.any { c -> c.selected } }.orEmpty())
}
