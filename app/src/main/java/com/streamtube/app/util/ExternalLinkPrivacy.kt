package com.streamtube.app.util

/** A local-only privacy boundary for user-initiated browser handoffs.
 *
 * Never call this from a network request, player, OAuth client, WebView or updater.
 * It does not read credentials, filter playback, change TLS/DNS or contact a third party.
 * Keep in step with desktop/src/privacy.rs; uncertain links deliberately pass through.
 */
object ExternalLinkPrivacy {
    private val trackers = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "gclid", "dclid", "gbraid", "wbraid", "fbclid", "msclkid", "ttclid",
        "igshid", "mc_cid", "mc_eid",
    )
    private val navigation = setOf(
        "v", "list", "index", "t", "start", "time_continue", "feature", "app",
    )
    private val sensitive = listOf(
        "account", "auth", "oauth", "login", "signin", "sign-in", "sign_in", "sso", "saml",
        "openid", "token", "session", "callback", "redirect", "consent", "password", "reset",
        "recover", "verify", "verification", "activate", "device", "challenge", "checkout",
        "payment", "signed", "signature", "api", "cdn", "download", "upload", "file", "asset",
        "stream", "media", "video", "audio", "image", "manifest", "license", "storage", "blob",
        "credential", "private", "secure", "secret", "invite", "magic", "mfa", "otp",
    )
    private val localSuffixes = setOf("local", "localhost", "lan", "internal", "home", "test", "invalid", "onion")
    private val googleLabels = listOf("google", "youtube", "ytimg", "gstatic")
    private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")

    /**
     * Remove narrowly defined tracking query parameters only from unambiguous
     * HTTPS public page links. Leave unknown fields, account/redirect routes,
     * recognisable direct media/signed URLs, local addresses and custom schemes alone.
     *
     * Work from raw characters, not a serialiser that might rewrite surviving
     * query values, path or fragment. No external dependencies or state.
     */
    fun clean(link: String): String {
        if (link.length > 8192 || !link.startsWith("https://") ||
            !link.all { it in '!'..'~' && it !in "\\\"<>`" } || !validPercentEncoding(link)
        ) return link

        val hash = link.indexOf('#')
        val withoutHash = if (hash == -1) link else link.substring(0, hash)
        val fragment = if (hash == -1) null else link.substring(hash + 1)
        val question = withoutHash.indexOf('?')
        if (question == -1) return link
        val base = withoutHash.substring(0, question)
        val query = withoutHash.substring(question + 1)
        if (query.isEmpty() || '?' in query || ';' in query) return link

        val rest = base.removePrefix("https://")
        val slash = rest.indexOf('/')
        val authority = if (slash == -1) rest else rest.substring(0, slash)
        val path = if (slash == -1) "" else rest.substring(slash)
        if (!publicHostname(authority)) return link

        val host = authority.lowercase()
        val youtubeHost = host in youtubeHosts
        val watch = youtubeHost && host != "youtu.be" && path == "/watch"
        val youtubePage = watch ||
            (host == "youtu.be" && path.startsWith('/') && videoId(path.substring(1))) ||
            (youtubeHost && host != "youtu.be" && listOf("/shorts/", "/live/").any {
                path.startsWith(it) && videoId(path.substring(it.length))
            })
        if (!youtubePage && (!genericPublicHost(host) || !genericPublicPath(path))) return link

        if (fragment != null) {
            val simple = fragment.all(::simpleSegmentChar)
            val youtubeTime = youtubePage && listOf("t=", "start=", "time_continue=").any { prefix ->
                if (!fragment.startsWith(prefix)) false else fragment.substring(prefix.length).let { value ->
                    value.isNotEmpty() && value.all { it in '0'..'9' || it in "hms" }
                }
            }
            if (!simple && !youtubeTime) return link
        }

        val kept = ArrayList<String>()
        var removed = false
        var watchId = false
        for (part in query.split('&')) {
            val equals = part.indexOf('=')
            if (equals == -1) return link
            val key = part.substring(0, equals)
            val value = part.substring(equals + 1)
            if (key in trackers || youtubePage && key == "si") removed = true
            else if (youtubePage && key in navigation) {
                if (key == "v") {
                    if (watchId || !videoId(value)) return link
                    watchId = true
                }
                kept.add(part)
            } else {
                // Unknown parameters can be a signature, private state or a
                // functional requirement. Do not try to infer their meaning.
                return link
            }
        }
        if (!removed || watch && !watchId) return link

        return buildString(link.length) {
            append(base)
            if (kept.isNotEmpty()) {
                append('?')
                append(kept.joinToString("&"))
            }
            if (fragment != null) {
                append('#')
                append(fragment)
            }
        }
    }

    private fun validPercentEncoding(text: String): Boolean {
        fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
        var i = 0
        while (i < text.length) {
            if (text[i] == '%') {
                if (i + 2 >= text.length || !isHex(text[i + 1]) || !isHex(text[i + 2])) return false
                i += 3
            } else i++
        }
        return true
    }

    private fun publicHostname(host: String): Boolean {
        // Only ordinary DNS-style public-looking names, without a lookup.
        // No userinfo, IP literals, ports or alternate authority encodings.
        if (host.length > 253 || '.' !in host) return false
        val suffix = host.substringAfterLast('.')
        if (suffix.length < 2 || !suffix.all(::asciiLetter) || suffix.lowercase() in localSuffixes) return false
        return host.split('.').all { label ->
            label.isNotEmpty() && label.length <= 63 &&
                !label.lowercase().startsWith("xn--") && asciiAlnum(label.first()) && asciiAlnum(label.last()) &&
                label.all { asciiAlnum(it) || it == '-' }
        }
    }

    private fun genericPublicHost(host: String): Boolean = host.split('.').none { label ->
        sensitive.any { label.contains(it) } || googleLabels.any { label.contains(it) }
    }

    private fun genericPublicPath(path: String): Boolean = path.split('/').all { segment ->
        segment.length <= 80 && segment.all(::simpleSegmentChar) &&
            segment.lowercase().let { lower -> sensitive.none { lower.contains(it) } }
    }

    private fun asciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
    private fun asciiAlnum(c: Char) = asciiLetter(c) || c in '0'..'9'
    private fun simpleSegmentChar(c: Char) = asciiAlnum(c) || c == '-' || c == '_' || c == '~'
    private fun videoId(id: String) = id.length == 11 && id.all { asciiAlnum(it) || it == '-' || it == '_' }
}
