package com.streamtube.app.data.innertube

import com.streamtube.app.data.innertube.J.get
import com.streamtube.app.data.model.ChannelItem
import com.streamtube.app.data.model.ContentItem
import com.streamtube.app.data.model.PlaylistItem
import com.streamtube.app.data.model.VideoItem
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Items found in a response, and the token for the next page. */
class ItemPage(val items: List<ContentItem>, val continuation: String?)

/** A titled row of a channel's Home tab. */
class Shelf(val title: String, val items: List<ContentItem>, val shorts: Boolean)

/** Walks any Innertube response and collects recognizable items (port of the desktop's collect_items). */
internal object Items {
    private fun durationSeconds(item: JsonElement): Long? =
        J.long(item["lengthSeconds"])?.takeIf { it > 0 }
            ?: J.long(item["durationSeconds"])?.takeIf { it > 0 }
            ?: J.long(item["durationMs"])?.takeIf { it >= 1000 }?.div(1000)
            ?: J.parseDuration(J.optText(item["lengthText"]) ?: J.s(item, "/lengthText/content"))?.takeIf { it > 0 }

    // Read only this item's thumbnail metadata. A shelf may contain other videos.
    private fun thumbnailSeconds(image: JsonElement?): Long? {
        if (image == null) return null
        for (key in listOf("thumbnailBadgeViewModel", "thumbnailOverlayTimeStatusRenderer", "badgeViewModel")) {
            for (entry in J.findAll(image, key)) {
                for (value in listOf(J.optText(entry["text"]), J.str(entry["badgeText"]), J.s(entry, "/badgeText/content"), J.optText(entry["badgeText"]), J.s(entry, "/text/content"))) {
                    if (value != null && ':' in value) J.parseDuration(value)?.takeIf { it > 0 }?.let { return it }
                }
            }
        }
        return null
    }

    fun channelUrl(id: String) = "https://www.youtube.com/channel/$id"

    private val LIVE_MARKS = setOf(
        "LIVE", "LIVE_NOW", "BADGE_STYLE_TYPE_LIVE_NOW", "BADGE_STYLE_TYPE_LIVE_NOW_ALTERNATE",
        "THUMBNAIL_OVERLAY_BADGE_STYLE_LIVE", "THUMBNAIL_BADGE_STYLE_LIVE",
    )

    /**
     * Whether [parts] (an item's badges and thumbnail overlays) carry YouTube's own live mark. The mark is the same
     * in every language, the word on the badge is not. Never pass a channel's picture: its live ring says that
     * the channel is on air, which its older videos are not.
     */
    internal fun marksLive(vararg parts: JsonElement?): Boolean = parts.any { p ->
        p != null && (listOf("style", "badgeStyle", "iconType", "imageName").any { key ->
            J.findAll(p, key).any { J.str(it)?.uppercase() in LIVE_MARKS }
        })
    }

    /** "1,234 watching": only a stream that is on air counts who is there now. */
    internal fun watching(text: String?): Boolean = text != null && text.lowercase().let { "watching" in it && "waiting" !in it }

    fun collect(v: JsonElement?): ItemPage {
        val out = ArrayList<ContentItem>()
        var cont: String? = null
        fun walk(e: JsonElement?) {
            when (e) {
                is JsonObject -> for ((k, c) in e) {
                    if (k in J.AD_RENDERERS) continue
                    when (k) {
                        "videoRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer",
                        "playlistPanelVideoRenderer", "videoWithContextRenderer" -> videoRenderer(c)?.let(out::add)
                        "reelItemRenderer" -> reelItem(c)?.let(out::add)
                        "shortsLockupViewModel" -> shortsLockup(c)?.let(out::add)
                        "tileRenderer" -> tile(c)?.let(out::add)
                        "lockupViewModel" -> lockup(c)?.let(out::add)
                        "channelRenderer", "gridChannelRenderer" -> channelRenderer(c)?.let(out::add)
                        "playlistRenderer", "gridPlaylistRenderer", "radioRenderer", "compactPlaylistRenderer", "gridShowRenderer" ->
                            playlistRenderer(c)?.let(out::add)
                        "nextContinuationData" -> J.str(c["continuation"])?.let { cont = it }
                        "continuationItemRenderer" -> continuationToken(c)?.let { cont = it }
                        "continuationItemViewModel" -> J.findAll(c["continuationCommand"], "token").firstNotNullOfOrNull { J.str(it) }?.let { cont = it }
                        "frameworkUpdates", "topbar", "header", "engagementPanels", "playerOverlays", "menu", "endScreen", "onResponseReceivedCommands" -> Unit
                        else -> walk(c)
                    }
                }
                is JsonArray -> e.forEach(::walk)
                else -> Unit
            }
        }
        walk(v)
        val seen = HashSet<String>()
        return ItemPage(out.filter { seen.add(it.key) }, cont)
    }

    fun continuationToken(c: JsonElement?): String? =
        J.s(c, "/continuationEndpoint/continuationCommand/token")
            ?: J.s(c, "/button/buttonRenderer/command/continuationCommand/token")
            ?: J.str(J.find(c, "continuationCommand")["token"])

    private fun oneLine(s: String) = s.split('\n', '\r', ' ', ' ').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    fun videoRenderer(r: JsonElement): VideoItem? {
        if (J.isAd(r)) return null
        val id = J.str(r["videoId"]) ?: return null
        val title = J.optText(r["title"]) ?: J.optText(r["headline"]) ?: ""
        val owner = r["ownerText"] ?: r["longBylineText"] ?: r["shortBylineText"]
        val thumbLink = J.at(r, "/channelThumbnailSupportedRenderers/channelThumbnailWithLinkRenderer")
        val channelEndpoint = J.at(owner, "/runs/0/navigationEndpoint")
            ?: J.at(thumbLink, "/navigationEndpoint")
            ?: J.find(owner, "navigationEndpoint").takeIf { it !is kotlinx.serialization.json.JsonNull }
        val channelId = J.s(channelEndpoint, "/browseEndpoint/browseId")
            ?: J.str(J.find(r, "browseEndpoint")["browseId"])?.takeIf { it.startsWith("UC") }
        val canonicalChannel = J.s(channelEndpoint, "/browseEndpoint/canonicalBaseUrl")
            ?.takeIf { it.startsWith("/") }?.let { "https://www.youtube.com$it" }
        val overlays = J.findAll(r, "thumbnailOverlayTimeStatusRenderer")
        val duration = J.optText(r["lengthText"])
        val badges = r["badges"]?.toString().orEmpty()
        val upcoming = r["upcomingEventData"] != null || overlays.any { J.str(it["style"]) == "UPCOMING" }
        // A stream counts its viewers in parts ("1,234" + " watching") in every language, and has no length.
        val counting = r["lengthText"] == null && J.arr(r["viewCountText"]["runs"]).size > 1 && J.optText(r["publishedTimeText"]) == null
        val live = !upcoming && (marksLive(r["badges"], r["thumbnailOverlays"]) || duration.equals("live", true)
            || overlays.any { J.optText(it["text"]).equals("live", true) }
            || watching(J.optText(r["viewCountText"])) || watching(J.optText(r["shortViewCountText"])) || counting)
        val seconds = if (live) 0L else J.parseDuration(duration)?.takeIf { it > 0 }
            ?: durationSeconds(r)
            ?: overlays.firstNotNullOfOrNull { J.parseDuration(J.optText(it["text"]))?.takeIf { n -> n > 0 } }
            ?: thumbnailSeconds(r["thumbnailOverlays"])
            ?: thumbnailSeconds(r["thumbnail"])
            ?: 0L
        QualityBadges.note(id, J.findAll(r["badges"], "label").map(J::str))
        val published = J.optText(r["publishedTimeText"])
        val views = J.optText(r["shortViewCountText"]) ?: J.optText(r["viewCountText"])
        val avatar = J.at(r, "/channelThumbnailSupportedRenderers/channelThumbnailWithLinkRenderer/thumbnail") ?: r["channelThumbnail"]
        return VideoItem(
            id = id, title = oneLine(title), channelName = oneLine(J.text(owner)),
            channelUrl = channelId?.let(::channelUrl) ?: canonicalChannel.orEmpty(), channelAvatar = J.smallThumb(avatar),
            thumbnail = J.bestThumb(r["thumbnail"]) ?: VideoItem.thumbnailFor(id),
            durationSec = seconds, viewCount = J.parseCount(views),
            uploadedText = published, uploadedAt = J.parseRelativeTime(published),
            isLive = live, isUpcoming = upcoming,
            isShort = J.at(r, "/navigationEndpoint/reelWatchEndpoint") != null,
            verified = badges.contains("VERIFIED"),
        )
    }

    private fun reelItem(r: JsonElement): VideoItem? {
        val id = J.str(r["videoId"]) ?: return null
        return VideoItem(
            id = id, durationSec = durationSeconds(r) ?: thumbnailSeconds(r) ?: 0L, title = J.text(r["headline"]), thumbnail = "https://i.ytimg.com/vi/$id/oar2.jpg",
            viewCount = J.parseCount(J.optText(r["viewCountText"])), isShort = true,
        )
    }

    fun shortsLockup(r: JsonElement): VideoItem? {
        val id = J.s(r, "/onTap/innertubeCommand/reelWatchEndpoint/videoId")?.takeIf { it.isNotBlank() }
            ?: J.s(r, "/onTap/innertubeCommand/watchEndpoint/videoId")
            ?: J.s(r, "/navigationEndpoint/reelWatchEndpoint/videoId")
            ?: J.str(r["videoId"])
            ?: J.str(r["entityId"])?.removePrefix("shorts-shelf-item-") ?: return null
        return VideoItem(
            id = id, durationSec = durationSeconds(r) ?: thumbnailSeconds(r) ?: 0L, title = J.s(r, "/overlayMetadata/primaryText/content").orEmpty(),
            thumbnail = J.bestThumb(r["thumbnail"]) ?: "https://i.ytimg.com/vi/$id/oar2.jpg",
            viewCount = J.parseCount(J.s(r, "/overlayMetadata/secondaryText/content")), isShort = true,
        )
    }

    /** TV client tiles (feeds of the TV sign-in). */
    fun tile(t: JsonElement): VideoItem? {
        if (J.isAd(t)) return null
        val type = J.str(t["contentType"]).orEmpty()
        if (type.isNotEmpty() && type != "TILE_CONTENT_TYPE_VIDEO") return null
        val id = J.str(t["contentId"]) ?: J.s(t, "/onSelectCommand/watchEndpoint/videoId") ?: return null
        val meta = J.at(t, "/metadata/tileMetadataRenderer") ?: return null
        val images = J.at(t, "/header/tileHeaderRenderer/thumbnail")
        val overlays = J.findAll(t, "thumbnailOverlayTimeStatusRenderer")
        val badge = overlays.firstNotNullOfOrNull { J.parseDuration(J.text(it["text"]))?.takeIf { n -> n > 0 } }
        val upcoming = overlays.any { J.str(it["style"]) == "UPCOMING" }
        val live = !upcoming && (overlays.any { marksLive(it) } || marksLive(J.at(t, "/header/tileHeaderRenderer/thumbnailOverlays")) ||
            J.findAll(meta, "lineItemRenderer").any { marksLive(it["badge"]) || watching(J.optText(it["text"])) })
        QualityBadges.note(id, J.findAll(meta, "metadataBadgeRenderer").map { J.str(it["label"]) })
        val parts = ArrayList<String>()
        var channelId: String? = null
        for (line in J.arr(meta["lines"])) for (item in J.arr(J.at(line, "/lineRenderer/items"))) {
            val r = item["lineItemRenderer"] ?: item
            if (channelId == null) channelId = J.str(J.find(r, "browseEndpoint")["browseId"])?.takeIf { it.startsWith("UC") }
            val tx = J.text(r["text"]).trim().trim('•').trim()
            if (tx.isNotEmpty()) parts += tx
        }
        if (channelId == null) channelId = J.findAll(t, "browseEndpoint").mapNotNull { J.str(it["browseId"]) }.firstOrNull { it.startsWith("UC") }
        val published = parts.firstOrNull { it.lowercase().let { l -> "ago" in l || "streamed" in l } }
        val views = parts.firstOrNull { it.lowercase().let { l -> "view" in l || "watching" in l } }
            ?: parts.drop(1).firstOrNull { it != published && it.firstOrNull()?.isDigit() == true }
        val channel = parts.firstOrNull { it != views && it != published }.orEmpty()
        val dur = if (live) null else badge ?: durationSeconds(t) ?: durationSeconds(meta) ?: thumbnailSeconds(images)
        return VideoItem(
            id = id, title = oneLine(J.text(meta["title"])), channelName = channel,
            channelUrl = channelId?.let(::channelUrl).orEmpty(),
            thumbnail = J.bestThumb(images) ?: VideoItem.thumbnailFor(id), durationSec = dur ?: 0,
            viewCount = J.parseCount(views), uploadedText = published, uploadedAt = J.parseRelativeTime(published), isLive = live, isUpcoming = upcoming,
        )
    }

    fun lockup(l: JsonElement): ContentItem? {
        if (J.isAd(l)) return null
        val id = J.str(l["contentId"]) ?: return null
        val type = J.str(l["contentType"]).orEmpty()
        val meta = J.at(l, "/metadata/lockupMetadataViewModel") ?: return null
        val title = J.s(meta, "/title/content").orEmpty()
        val thumbVm = J.at(l, "/contentImage/thumbnailViewModel")
            ?: J.at(l, "/contentImage/collectionThumbnailViewModel/primaryThumbnail/thumbnailViewModel")
        val thumbnail = J.bestThumb(thumbVm["image"])
        val badges = J.findAll(thumbVm, "thumbnailBadgeViewModel").mapNotNull { J.optText(it["text"]) }
        QualityBadges.note(id, badges + J.findAll(meta, "badgeViewModel").map { J.str(it["badgeText"]) })
        var channelName: String? = null
        var channelId: String? = null
        var views: String? = null
        var published: String? = null
        val others = ArrayList<String>()
        for (row in J.arr(J.at(meta, "/metadata/contentMetadataViewModel/metadataRows"))) for (part in J.arr(row["metadataParts"])) {
            val tx = J.s(part, "/text/content")?.trim().orEmpty()
            if (tx.isEmpty()) continue
            val browse = J.str(J.find(part, "browseEndpoint")["browseId"])
            val low = tx.lowercase()
            when {
                browse != null && browse.startsWith("UC") -> { channelName = tx; channelId = browse }
                "view" in low || "watching" in low || "waiting" in low -> views = tx
                "ago" in low || "streamed" in low || "premiere" in low || "scheduled" in low -> published = tx
                else -> others += tx
            }
        }
        if (channelId == null) channelId = J.s(meta, "/image/decoratedAvatarViewModel/rendererContext/commandContext/onTap/innertubeCommand/browseEndpoint/browseId")
        if (channelId == null) channelId = J.findAll(l, "browseEndpoint").mapNotNull { J.str(it["browseId"]) }.firstOrNull { it.startsWith("UC") }
        if (channelName == null) channelName = others.firstOrNull()
        // Collaborations show a stack of avatars instead of one: take the first.
        val avatar = J.smallThumb(J.at(meta, "/image/decoratedAvatarViewModel/avatar/avatarViewModel/image"))
            ?: J.findAll(meta["image"], "avatarViewModel").firstNotNullOfOrNull { J.smallThumb(it["image"]) }
        return when (type) {
            "LOCKUP_CONTENT_TYPE_VIDEO", "LOCKUP_CONTENT_TYPE_MUSIC", "LOCKUP_CONTENT_TYPE_SHORT" -> {
                val waiting = views?.contains("waiting", true) == true
                val upcoming = waiting || badges.any { it.equals("upcoming", true) } ||
                    published?.lowercase()?.let { "scheduled" in it || it.startsWith("premieres") } == true
                // The overlays and badges only: a ring on the channel's picture says nothing of this video.
                val live = !upcoming && (badges.any { it.equals("live", true) } || marksLive(thumbVm["overlays"], thumbVm["badges"]) ||
                    J.findAll(meta["metadata"], "badgeViewModel").any { marksLive(it) } || watching(views))
                val duration = badges.firstOrNull { (J.parseDuration(it) ?: 0) > 0 }
                val pub = published ?: others.firstOrNull { J.parseRelativeTime(it) != null }
                val v = views ?: others.firstOrNull { it != pub && it != channelName && it.firstOrNull()?.isDigit() == true }
                VideoItem(
                    id = id, title = oneLine(title), channelName = oneLine(channelName.orEmpty()),
                    channelUrl = channelId?.let(::channelUrl).orEmpty(), channelAvatar = avatar,
                    thumbnail = thumbnail ?: VideoItem.thumbnailFor(id), durationSec = if (live) 0L else J.parseDuration(duration)?.takeIf { it > 0 }
                        ?: durationSeconds(l) ?: thumbnailSeconds(thumbVm) ?: 0L,
                    viewCount = J.parseCount(v), uploadedText = pub, uploadedAt = J.parseRelativeTime(pub),
                    isLive = live, isUpcoming = upcoming,
                    isShort = type == "LOCKUP_CONTENT_TYPE_SHORT",
                )
            }
            "LOCKUP_CONTENT_TYPE_PLAYLIST", "LOCKUP_CONTENT_TYPE_PODCAST", "LOCKUP_CONTENT_TYPE_ALBUM",
            "LOCKUP_CONTENT_TYPE_COURSE", "LOCKUP_CONTENT_TYPE_SHOW" -> PlaylistItem(
                url = "https://www.youtube.com/playlist?list=$id", id = id, name = oneLine(title), thumbnail = thumbnail,
                uploader = channelName.orEmpty(), count = J.parseCount(badges.firstOrNull()), isMix = id.startsWith("RD"),
            )
            "LOCKUP_CONTENT_TYPE_CHANNEL" -> ChannelItem(channelUrl(id), id, oneLine(title), thumbnail)
            else -> null
        }
    }

    fun channelRenderer(r: JsonElement): ChannelItem? {
        val id = J.str(r["channelId"]) ?: return null
        val a = J.optText(r["subscriberCountText"])
        val b = J.optText(r["videoCountText"])
        val handleFirst = a?.startsWith("@") == true
        return ChannelItem(
            url = channelUrl(id), id = id, name = oneLine(J.text(r["title"])), avatar = J.bestThumb(r["thumbnail"]),
            subscribers = J.parseCount(if (handleFirst) b else a),
            videoCount = if (handleFirst) -1 else J.parseCount(b),
            description = J.optText(r["descriptionSnippet"]), handle = if (handleFirst) a else null,
            verified = r["ownerBadges"]?.toString()?.contains("VERIFIED") == true,
        )
    }

    fun playlistRenderer(r: JsonElement): PlaylistItem? {
        val id = J.str(r["playlistId"]) ?: J.s(r, "/navigationEndpoint/browseEndpoint/browseId")?.removePrefix("VL")?.takeIf { it.isNotEmpty() } ?: return null
        val thumb = J.bestThumb(J.at(r, "/thumbnails/0")) ?: J.bestThumb(r["thumbnail"])
            ?: J.bestThumb(J.at(r, "/thumbnailRenderer/playlistVideoThumbnailRenderer/thumbnail"))
        val owner = r["longBylineText"] ?: r["shortBylineText"]
        val count = J.optText(r["videoCountText"]) ?: J.optText(r["videoCountShortText"]) ?: J.str(r["videoCount"])
        return PlaylistItem(
            url = "https://www.youtube.com/playlist?list=$id", id = id, name = oneLine(J.text(r["title"])), thumbnail = thumb,
            uploader = J.text(owner), count = J.parseCount(count), isMix = id.startsWith("RD"),
        )
    }

    /** A channel's Home tab: its featured video and titled shelves, in page order. */
    fun shelves(content: JsonElement?): Pair<VideoItem?, List<Shelf>> {
        var featured: VideoItem? = null
        val out = ArrayList<Shelf>()
        for (section in J.findAll(content, "itemSectionRenderer")) for (c in J.arr(section["contents"])) {
            c["channelVideoPlayerRenderer"]?.let { p ->
                val id = J.str(p["videoId"]) ?: return@let
                featured = VideoItem(
                    id = id, title = J.text(p["title"]), thumbnail = VideoItem.maxThumbnailFor(id),
                    viewCount = J.parseCount(J.optText(p["viewCountText"])), uploadedText = J.optText(p["publishedTimeText"]),
                    isLive = marksLive(p["badges"]) || watching(J.optText(p["viewCountText"])),
                )
            }
            c["shelfRenderer"]?.let { s ->
                val items = collect(s["content"]).items
                if (items.isNotEmpty()) out += Shelf(J.text(s["title"]), items, items.all { it is VideoItem && it.isShort })
            }
            c["reelShelfRenderer"]?.let { s ->
                val items = collect(s["items"]).items.map { if (it is VideoItem) it.copy(isShort = true) else it }
                if (items.isNotEmpty()) out += Shelf(J.text(s["title"]).ifEmpty { "Shorts" }, items, true)
            }
        }
        return featured to out
    }
}
