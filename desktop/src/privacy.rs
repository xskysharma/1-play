//! A conservative, local-only cleaner for user-initiated browser links.
//!
//! This is deliberately NOT an HTTP interceptor. Do not call it from a media
//! request, authentication flow, API client, updater or redirect handler. It
//! does not examine cookies, hide consent screens, change DNS/TLS, or contact
//! any filtering service.

use std::borrow::Cow;

const TRACKERS: &[&str] = &[
    "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
    "gclid", "dclid", "gbraid", "wbraid", "fbclid", "msclkid", "ttclid",
    "igshid", "mc_cid", "mc_eid",
];
const NAVIGATION: &[&str] = &["v", "list", "index", "t", "start", "time_continue", "feature", "app"];
const SENSITIVE: &[&str] = &[
    "account", "auth", "oauth", "login", "signin", "sign-in", "sign_in", "sso", "saml",
    "openid", "token", "session", "callback", "redirect", "consent", "password", "reset",
    "recover", "verify", "verification", "activate", "device", "challenge", "checkout",
    "payment", "signed", "signature", "api", "cdn", "download", "upload", "file", "asset",
    "stream", "media", "video", "audio", "image", "manifest", "license", "storage", "blob",
    "credential", "private", "secure", "secret", "invite", "magic", "mfa", "otp",
];

/// Remove a small set of known campaign parameters before opening an external
/// link, but only when the URL has an unambiguous public-page shape.
///
/// Most arbitrary URLs are deliberately left alone: unknown query fields,
/// signed links, account/consent routes, direct media URLs, custom schemes and
/// local addresses may have semantics we cannot safely infer. Do not rewrite
/// or re-encode the path, surviving parameters or fragment; preserve their
/// original bytes and order. No networking, shared state, or disk I/O.
pub fn clean_external_link(link: &str) -> Cow<'_, str> {
    let unchanged = || Cow::Borrowed(link);
    if link.len() > 8192
        || !link.starts_with("https://")
        || !link.bytes().all(|b| b.is_ascii_graphic() && !matches!(b, b'\\' | b'"' | b'<' | b'>' | b'`'))
        || !valid_percent_encoding(link)
    {
        return unchanged();
    }

    let (without_hash, fragment) = match link.split_once('#') {
        Some((before, after)) => (before, Some(after)),
        None => (link, None),
    };
    let Some((base, query)) = without_hash.split_once('?') else { return unchanged() };
    if query.is_empty() || query.contains(['?', ';']) {
        return unchanged();
    }

    let rest = &base["https://".len()..];
    let (authority, path) = match rest.find('/') {
        Some(pos) => (&rest[..pos], &rest[pos..]),
        None => (rest, ""),
    };
    if !public_hostname(authority) {
        return unchanged();
    }

    let host = authority.to_ascii_lowercase();
    let youtube_host = matches!(host.as_str(), "youtube.com" | "www.youtube.com" | "m.youtube.com" | "music.youtube.com" | "youtu.be");
    let watch = youtube_host && host != "youtu.be" && path == "/watch";
    let youtube_page = watch
        || (host == "youtu.be" && path.strip_prefix('/').is_some_and(video_id))
        || (youtube_host && host != "youtu.be" && ["/shorts/", "/live/"].iter().any(|prefix| path.strip_prefix(prefix).is_some_and(video_id)));

    // Keep all Google sign-in/consent/API domains and non-public YouTube paths
    // untouched, even if they happen to contain a recognised marketing key.
    if !youtube_page && (!generic_public_host(&host) || !generic_public_path(path)) {
        return unchanged();
    }
    if let Some(f) = fragment {
        // A conventional page anchor is harmless; OAuth responses and SPA
        // fragments can carry state, so pass those through unchanged.
        let simple = f.bytes().all(simple_segment_char);
        let youtube_time = youtube_page && ["t=", "start=", "time_continue="].iter().any(|prefix|
            f.strip_prefix(prefix).is_some_and(|value| !value.is_empty() && value.bytes().all(|b| b.is_ascii_digit() || matches!(b, b'h' | b'm' | b's')))
        );
        if !simple && !youtube_time {
            return unchanged();
        }
    }

    let mut kept = Vec::new();
    let mut removed = false;
    let mut watch_id = false;
    for part in query.split('&') {
        let Some((key, value)) = part.split_once('=') else { return unchanged() };
        if TRACKERS.contains(&key) || (youtube_page && key == "si") {
            removed = true;
        } else if youtube_page && NAVIGATION.contains(&key) {
            if key == "v" {
                if watch_id || !video_id(value) {
                    return unchanged();
                }
                watch_id = true;
            }
            kept.push(part);
        } else {
            // Do not guess what an unknown parameter does. This includes all
            // signature, redirect, token, cookie and unrecognised query fields.
            return unchanged();
        }
    }
    if !removed || (watch && !watch_id) {
        return unchanged();
    }

    let mut clean = String::with_capacity(link.len());
    clean.push_str(base);
    if !kept.is_empty() {
        clean.push('?');
        clean.push_str(&kept.join("&"));
    }
    if let Some(f) = fragment {
        clean.push('#');
        clean.push_str(f);
    }
    Cow::Owned(clean)
}

fn valid_percent_encoding(text: &str) -> bool {
    let bytes = text.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' {
            if i + 2 >= bytes.len() || !bytes[i + 1].is_ascii_hexdigit() || !bytes[i + 2].is_ascii_hexdigit() {
                return false;
            }
            i += 3;
        } else {
            i += 1;
        }
    }
    true
}

fn public_hostname(host: &str) -> bool {
    // Reject userinfo, IP literals, explicit ports, Unicode or percent-encoded
    // authority spellings, empty labels and internal-looking names. No lookup.
    if host.len() > 253 {
        return false;
    }
    let Some((_, suffix)) = host.rsplit_once('.') else { return false };
    if suffix.len() < 2 || !suffix.bytes().all(|b| b.is_ascii_alphabetic())
        || matches!(suffix.to_ascii_lowercase().as_str(), "local" | "localhost" | "lan" | "internal" | "home" | "test" | "invalid" | "onion")
    {
        return false;
    }
    host.split('.').all(|label| {
        !label.is_empty() && label.len() <= 63
            && !label.to_ascii_lowercase().starts_with("xn--")
            && label.as_bytes()[0].is_ascii_alphanumeric()
            && label.as_bytes()[label.len() - 1].is_ascii_alphanumeric()
            && label.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-')
    })
}

fn generic_public_host(host: &str) -> bool {
    // A positive public-page shape, not a blanket tracker DNS blacklist.
    !host.split('.').any(|label| {
        SENSITIVE.iter().any(|word| label.contains(word))
            || ["google", "youtube", "ytimg", "gstatic"].iter().any(|word| label.contains(word))
    })
}

fn simple_segment_char(b: u8) -> bool {
    b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'~')
}

fn generic_public_path(path: &str) -> bool {
    path.split('/').all(|segment| {
        if segment.len() > 80 || !segment.bytes().all(simple_segment_char) {
            return false;
        }
        let lower = segment.to_ascii_lowercase();
        !SENSITIVE.iter().any(|word| lower.contains(word))
    })
}

fn video_id(id: &str) -> bool {
    id.len() == 11 && id.bytes().all(|b| b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_'))
}

#[cfg(test)]
mod tests {
    use super::clean_external_link;
    use std::borrow::Cow;

    #[test]
    fn removes_only_known_trackers_and_preserves_raw_navigation() {
        let cases = [
            ("https://example.com/post/a?utm_source=site&utm_medium=email&fbclid=abc#notes", "https://example.com/post/a#notes"),
            ("https://example.com?gclid=x&gclid=y", "https://example.com"),
            ("https://youtu.be/AbCdEf123_-?si=abc&t=74&list=PL%2Babc#comments", "https://youtu.be/AbCdEf123_-?t=74&list=PL%2Babc#comments"),
            ("https://www.youtube.com/watch?si=abc&v=AbCdEf123_-&t=12&feature=share&gclid=x#t=12s", "https://www.youtube.com/watch?v=AbCdEf123_-&t=12&feature=share#t=12s"),
            ("https://m.youtube.com/shorts/AbCdEf123_-?utm_campaign=one%20two&si=x", "https://m.youtube.com/shorts/AbCdEf123_-"),
            ("https://YOUTU.BE/AbCdEf123_-?si=x&t=2#t=1h2m3s", "https://YOUTU.BE/AbCdEf123_-?t=2#t=1h2m3s"),
            ("https://example.com/post?utm_source=&utm_id=#", "https://example.com/post#"),
        ];
        for (input, expected) in cases {
            assert_eq!(clean_external_link(input), expected, "{input}");
            assert_eq!(clean_external_link(expected), expected, "idempotence: {expected}");
        }
    }

    #[test]
    fn ambiguous_or_sensitive_links_pass_through_exactly() {
        for s in [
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
        ] {
            assert!(matches!(clean_external_link(s), Cow::Borrowed(v) if v == s), "{s}");
        }
    }

    #[test]
    fn work_is_bounded_for_oversized_urls() {
        let s = format!("https://example.com/post?utm_source={}", "x".repeat(9000));
        assert!(matches!(clean_external_link(&s), Cow::Borrowed(v) if v == s));
    }
}
