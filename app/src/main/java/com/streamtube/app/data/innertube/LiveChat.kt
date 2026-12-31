package com.streamtube.app.data.innertube

import com.streamtube.app.data.innertube.J.get
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

enum class ChatRole { Viewer, Member, Moderator, Owner }

class ChatMessage(
    val id: String,
    val author: String,
    val authorPhoto: String?,
    val text: String,
    val role: ChatRole,
    val verified: Boolean,
    /** Super Chat amount ("₹100.00"). */
    val paid: String?,
    /** The channel's custom emoji in [text]: shortcut (":face-blue-smiling:") to its picture. */
    val emojis: Map<String, String> = emptyMap(),
    /** The channel that wrote it, so that a moderator's "hide this user" can take all of theirs away. */
    val authorId: String? = null,
)

class ChatBatch(
    val messages: List<ChatMessage>, val next: String?, val timeoutMs: Long, val sendParams: String? = null,
    /** Messages, and whole authors, that moderators took away meanwhile. */
    val removed: Set<String> = emptySet(), val removedAuthors: Set<String> = emptySet(),
)

/** YouTube answers without a chat: the stream is over, or the token is out of date. */
class ChatEnded : java.io.IOException("The chat has ended")

/**
 * The two views of a stream's chat: YouTube's "Top chat" and every message ("Live chat"),
 * the send params youtube.com got for the account, and the stream's channel ("UC…").
 */
class ChatTokens(val top: String, val all: String, val sendParams: String? = null, val channelId: String? = null)

/** A live stream's chat, as youtube.com reads it (port of the desktop app's live chat). */
object LiveChat {
    /** The chat of a live (not replayed) stream, or null when it has none. */
    suspend fun tokens(videoId: String, auth: InnerTubeAuth? = null, client: InnerTube.Client = InnerTube.Client.WEB): ChatTokens? {
        val r = InnerTube.call("next", client, auth) { put("videoId", videoId) }
        return tokensFrom(r)
    }

    internal fun tokensFrom(r: JsonElement): ChatTokens? {
        val lc = J.find(r, "liveChatRenderer") ?: return null
        if (J.bool(lc["isReplay"]) == true) return null
        // Only the main token works on its own; "Top chat" and "Live chat" differ by one flag inside it.
        val first = nextOf(lc)?.let { J.str(it["continuation"]) } ?: return null
        val send = J.find(lc, "sendLiveChatMessageEndpoint")?.let { J.str(it["params"]) }
        return ChatTokens(first, first.replaceFirst("ggEMCAQY", "ggEMCAEY"), send, channelIdFrom(r))
    }

    /** The watch page's channel: the owner row's browse id ("UC…"). */
    internal fun channelIdFrom(r: JsonElement): String? {
        val owner = J.find(r, "videoOwnerRenderer") ?: return null
        return J.s(owner, "/navigationEndpoint/browseEndpoint/browseId")?.takeIf { it.startsWith("UC") }
    }

    suspend fun poll(token: String, auth: InnerTubeAuth? = null, client: InnerTube.Client = InnerTube.Client.WEB): ChatBatch =
        parse(InnerTube.call("live_chat/get_live_chat", client, auth) { put("continuation", token) })

    internal fun parse(r: JsonElement): ChatBatch {
        val c = J.at(r, "/continuationContents/liveChatContinuation") ?: throw ChatEnded()
        val messages = ArrayList<ChatMessage>()
        val removed = HashSet<String>()
        val authors = HashSet<String>()
        for (a in J.arr(c["actions"])) {
            J.at(a, "/addChatItemAction/item")?.let(::message)?.let(messages::add)
            // A held message that was let through takes the place of an empty one.
            J.at(a, "/replaceChatItemAction/replacementItem")?.let(::message)?.let(messages::add)
            for (gone in listOf("markChatItemAsDeletedAction", "removeChatItemAction")) J.s(a, "/$gone/targetItemId")?.let(removed::add)
            for (gone in listOf("markChatItemsByAuthorAsDeletedAction", "removeChatItemByAuthorAction")) J.s(a, "/$gone/externalChannelId")?.let(authors::add)
        }
        messages.removeAll { it.id in removed || (it.authorId != null && it.authorId in authors) }
        val next = nextOf(c)
        val send = J.find(c, "sendLiveChatMessageEndpoint")?.let { J.str(it["params"]) }
        return ChatBatch(
            messages,
            next = J.str(next["continuation"]),
            // youtube.com is pushed new messages and asks for the rest only now and then. Asking is all there is here,
            // so the long waits meant for it would show every message up to a quarter of a minute late.
            timeoutMs = (J.long(next["timeoutMs"]) ?: 3000L).coerceIn(1000L, 4_000L),
            sendParams = send, removed = removed, removedAuthors = authors,
        )
    }

    /** Where the chat goes on. YouTube names it by how it wants to be asked, and may list more than one. */
    private fun nextOf(chat: JsonElement?): JsonElement? {
        val all = J.arr(chat["continuations"]).flatMap { c -> (c as? JsonObject)?.entries.orEmpty() }
        for (kind in listOf("invalidationContinuationData", "timedContinuationData", "reloadContinuationData"))
            all.firstOrNull { it.key == kind && J.str(it.value["continuation"]) != null }?.let { return it.value }
        return all.firstOrNull { "Replay" !in it.key && J.str(it.value["continuation"]) != null }?.value
    }

    private fun message(item: JsonElement): ChatMessage? {
        val text = item["liveChatTextMessageRenderer"]
        val paid = item["liveChatPaidMessageRenderer"]
        val member = item["liveChatMembershipItemRenderer"]
        val sticker = item["liveChatPaidStickerRenderer"]
        val r = text ?: paid ?: member ?: sticker ?: return null
        var role = ChatRole.Viewer
        var verified = false
        for (b in J.arr(r["authorBadges"])) {
            val badge = b["liveChatAuthorBadgeRenderer"] ?: b
            when (J.s(badge, "/icon/iconType")) {
                "OWNER" -> role = ChatRole.Owner
                "MODERATOR" -> if (role != ChatRole.Owner) role = ChatRole.Moderator
                "VERIFIED" -> verified = true
                null -> if (badge["customThumbnail"] != null && role == ChatRole.Viewer) role = ChatRole.Member
            }
        }
        val emojis = HashMap<String, String>()
        if (member != null && role == ChatRole.Viewer) role = ChatRole.Member
        val words = when {
            member != null -> listOf(text(member["headerPrimaryText"], emojis), text(member["headerSubtext"], emojis), text(member["message"], emojis))
                .filter { it.isNotBlank() }.joinToString(" · ")
            sticker != null -> J.s(sticker, "/sticker/accessibility/accessibilityData/label").orEmpty()
            else -> text(r["message"], emojis)
        }
        return ChatMessage(
            id = J.str(r["id"]).orEmpty(),
            author = J.optText(r["authorName"]).orEmpty(),
            authorPhoto = J.smallThumb(r["authorPhoto"]),
            text = words,
            role = role, verified = verified,
            paid = (paid ?: sticker)?.let { J.optText(it["purchaseAmountText"]) },
            emojis = emojis,
            authorId = J.str(r["authorExternalChannelId"]),
        )
    }

    private fun text(msg: JsonElement?, emojis: MutableMap<String, String>): String {
        val runs = J.arr(msg["runs"])
        if (runs.isEmpty()) return J.optText(msg).orEmpty()
        return buildString {
            for (run in runs) {
                val t = J.str(run["text"])
                if (t != null) { append(t); continue }
                val e = run["emoji"] ?: continue
                if (J.bool(e["isCustomEmoji"]) == true) {
                    val shortcut = J.s(e, "/shortcuts/0").orEmpty()
                    J.smallThumb(e["image"])?.let { if (shortcut.isNotEmpty()) emojis[shortcut] = it }
                    append(shortcut)
                } else append(J.str(e["emojiId"]).orEmpty())
            }
        }
    }

    /** The send_message params: protobuf { 1: { 5: { 1: channel, 2: video } }, 2: 1, 3: 4 }, base64 twice. */
    internal fun sendParams(channelId: String, videoId: String): String {
        fun field(out: java.io.ByteArrayOutputStream, tag: Int, bytes: ByteArray) {
            out.write(tag)
            var n = bytes.size
            while (n >= 0x80) { out.write((n and 0x7f) or 0x80); n = n ushr 7 }
            out.write(n)
            out.write(bytes)
        }
        val ids = java.io.ByteArrayOutputStream().also { field(it, 0x0a, channelId.toByteArray()); field(it, 0x12, videoId.toByteArray()) }
        val inner = java.io.ByteArrayOutputStream().also { field(it, 0x2a, ids.toByteArray()) }
        val buf = java.io.ByteArrayOutputStream().also { field(it, 0x0a, inner.toByteArray()); it.write(byteArrayOf(0x10, 0x01, 0x18, 0x04)) }
        val enc = java.util.Base64.getEncoder()
        val once = enc.encodeToString(buf.toByteArray())
        return enc.encodeToString(java.net.URLEncoder.encode(once, "UTF-8").toByteArray())
    }
}
