//! Languages and regions offered in Settings (codes YouTube accepts as hl / gl).

/// Special `captions_lang` value meaning "follow the video's original language".
pub const ORIGINAL_CAPTION_LANG: &str = "original";

/// Options for *Settings -> Player -> Caption language* (`Original language` first).
pub const CAPTION_LANGUAGES: &[(&str, &str)] = &[
    (ORIGINAL_CAPTION_LANG, "Original language"),
    ("af", "Afrikaans"),
    ("am", "Amharic"),
    ("ar", "Arabic"),
    ("as", "Assamese"),
    ("az", "Azerbaijani"),
    ("be", "Belarusian"),
    ("bg", "Bulgarian"),
    ("bn", "Bengali"),
    ("bs", "Bosnian"),
    ("ca", "Catalan"),
    ("cs", "Czech"),
    ("da", "Danish"),
    ("de", "German"),
    ("el", "Greek"),
    ("en", "English (US)"),
    ("en-GB", "English (UK)"),
    ("en-IN", "English (India)"),
    ("es", "Spanish (Spain)"),
    ("es-419", "Spanish (Latin America)"),
    ("et", "Estonian"),
    ("eu", "Basque"),
    ("fa", "Persian"),
    ("fi", "Finnish"),
    ("fil", "Filipino"),
    ("fr", "French"),
    ("fr-CA", "French (Canada)"),
    ("gl", "Galician"),
    ("gu", "Gujarati"),
    ("hi", "Hindi"),
    ("hr", "Croatian"),
    ("hu", "Hungarian"),
    ("hy", "Armenian"),
    ("id", "Indonesian"),
    ("is", "Icelandic"),
    ("it", "Italian"),
    ("iw", "Hebrew"),
    ("ja", "Japanese"),
    ("ka", "Georgian"),
    ("kk", "Kazakh"),
    ("km", "Khmer"),
    ("kn", "Kannada"),
    ("ko", "Korean"),
    ("ky", "Kyrgyz"),
    ("lo", "Lao"),
    ("lt", "Lithuanian"),
    ("lv", "Latvian"),
    ("mk", "Macedonian"),
    ("ml", "Malayalam"),
    ("mn", "Mongolian"),
    ("mr", "Marathi"),
    ("ms", "Malay"),
    ("my", "Burmese"),
    ("ne", "Nepali"),
    ("nl", "Dutch"),
    ("no", "Norwegian"),
    ("or", "Odia"),
    ("pa", "Punjabi"),
    ("pl", "Polish"),
    ("pt", "Portuguese (Brazil)"),
    ("pt-PT", "Portuguese (Portugal)"),
    ("ro", "Romanian"),
    ("ru", "Russian"),
    ("si", "Sinhala"),
    ("sk", "Slovak"),
    ("sl", "Slovenian"),
    ("sq", "Albanian"),
    ("sr", "Serbian"),
    ("sv", "Swedish"),
    ("sw", "Swahili"),
    ("ta", "Tamil"),
    ("te", "Telugu"),
    ("th", "Thai"),
    ("tr", "Turkish"),
    ("uk", "Ukrainian"),
    ("ur", "Urdu"),
    ("uz", "Uzbek"),
    ("vi", "Vietnamese"),
    ("zh-CN", "Chinese (Simplified)"),
    ("zh-TW", "Chinese (Traditional)"),
    ("zh-HK", "Chinese (Hong Kong)"),
    ("zu", "Zulu"),
];

pub const LANGUAGES: &[(&str, &str)] = &[
    ("en", "English (US)"),
    ("hi", "Hindi"),
    ("es", "Spanish (Spain)"),
    ("zh-CN", "Chinese (Simplified)"),
    ("ar", "Arabic"),
    ("bn", "Bengali"),
    ("pt", "Portuguese (Brazil)"),
    ("ru", "Russian"),
    ("ur", "Urdu"),
    ("id", "Indonesian"),
    ("fr", "French"),
    ("de", "German"),
    ("ja", "Japanese"),
    ("ko", "Korean"),
    ("pa", "Punjabi"),
    ("ta", "Tamil"),
    ("te", "Telugu"),
    ("tr", "Turkish"),
    ("vi", "Vietnamese"),
    ("it", "Italian"),
    ("af", "Afrikaans"),
    ("am", "Amharic"),
    ("as", "Assamese"),
    ("az", "Azerbaijani"),
    ("be", "Belarusian"),
    ("bg", "Bulgarian"),
    ("bs", "Bosnian"),
    ("ca", "Catalan"),
    ("cs", "Czech"),
    ("da", "Danish"),
    ("el", "Greek"),
    ("en-GB", "English (UK)"),
    ("en-IN", "English (India)"),
    ("es-419", "Spanish (Latin America)"),
    ("et", "Estonian"),
    ("eu", "Basque"),
    ("fa", "Persian"),
    ("fi", "Finnish"),
    ("fil", "Filipino"),
    ("fr-CA", "French (Canada)"),
    ("gl", "Galician"),
    ("gu", "Gujarati"),
    ("hr", "Croatian"),
    ("hu", "Hungarian"),
    ("hy", "Armenian"),
    ("is", "Icelandic"),
    ("iw", "Hebrew"),
    ("ka", "Georgian"),
    ("kk", "Kazakh"),
    ("km", "Khmer"),
    ("kn", "Kannada"),
    ("ky", "Kyrgyz"),
    ("lo", "Lao"),
    ("lt", "Lithuanian"),
    ("lv", "Latvian"),
    ("mk", "Macedonian"),
    ("ml", "Malayalam"),
    ("mn", "Mongolian"),
    ("mr", "Marathi"),
    ("ms", "Malay"),
    ("my", "Burmese"),
    ("ne", "Nepali"),
    ("nl", "Dutch"),
    ("no", "Norwegian"),
    ("or", "Odia"),
    ("pl", "Polish"),
    ("pt-PT", "Portuguese (Portugal)"),
    ("ro", "Romanian"),
    ("si", "Sinhala"),
    ("sk", "Slovak"),
    ("sl", "Slovenian"),
    ("sq", "Albanian"),
    ("sr", "Serbian"),
    ("sv", "Swedish"),
    ("sw", "Swahili"),
    ("th", "Thai"),
    ("uk", "Ukrainian"),
    ("uz", "Uzbek"),
    ("zh-TW", "Chinese (Traditional)"),
    ("zh-HK", "Chinese (Hong Kong)"),
    ("zu", "Zulu"),
];

pub const REGIONS: &[(&str, &str)] = &[
    ("AE", "United Arab Emirates"),
    ("AR", "Argentina"),
    ("AT", "Austria"),
    ("AU", "Australia"),
    ("BD", "Bangladesh"),
    ("BE", "Belgium"),
    ("BR", "Brazil"),
    ("CA", "Canada"),
    ("CH", "Switzerland"),
    ("CL", "Chile"),
    ("CN", "China"),
    ("CO", "Colombia"),
    ("CZ", "Czechia"),
    ("DE", "Germany"),
    ("DK", "Denmark"),
    ("EG", "Egypt"),
    ("ES", "Spain"),
    ("FI", "Finland"),
    ("FR", "France"),
    ("GB", "United Kingdom"),
    ("GR", "Greece"),
    ("HK", "Hong Kong"),
    ("HU", "Hungary"),
    ("ID", "Indonesia"),
    ("IE", "Ireland"),
    ("IL", "Israel"),
    ("IN", "India"),
    ("IT", "Italy"),
    ("JP", "Japan"),
    ("KE", "Kenya"),
    ("KR", "South Korea"),
    ("LK", "Sri Lanka"),
    ("MX", "Mexico"),
    ("MY", "Malaysia"),
    ("NG", "Nigeria"),
    ("NL", "Netherlands"),
    ("NO", "Norway"),
    ("NP", "Nepal"),
    ("NZ", "New Zealand"),
    ("PE", "Peru"),
    ("PH", "Philippines"),
    ("PK", "Pakistan"),
    ("PL", "Poland"),
    ("PT", "Portugal"),
    ("RO", "Romania"),
    ("RU", "Russia"),
    ("SA", "Saudi Arabia"),
    ("SE", "Sweden"),
    ("SG", "Singapore"),
    ("TH", "Thailand"),
    ("TR", "Türkiye"),
    ("TW", "Taiwan"),
    ("UA", "Ukraine"),
    ("US", "United States"),
    ("VN", "Vietnam"),
    ("ZA", "South Africa"),
];

/// Display name for a code from `list`, or the code itself.
pub fn name<'a>(list: &[(&str, &'a str)], code: &'a str) -> &'a str {
    list.iter().find(|(c, _)| c.eq_ignore_ascii_case(code)).map(|(_, n)| *n).unwrap_or(code)
}

/// Effective regional settings. They are never written back into the user's saved preferences.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SystemLocale {
    pub language: String,
    pub region: String,
    pub interface_language: crate::i18n::AppLanguage,
}

fn locale_parts(tag: &str) -> (String, Option<String>, bool) {
    let normalized = tag.split(['.', '@', ':']).next().unwrap_or("").replace('_', "-");
    let mut parts = normalized.split('-');
    let language = parts.next().unwrap_or("").to_ascii_lowercase();
    let mut traditional = false;
    let mut region = None;
    for part in parts {
        if part.eq_ignore_ascii_case("Hant") { traditional = true; }
        if part.len() == 2 && part.bytes().all(|b| b.is_ascii_alphabetic()) {
            let code = part.to_ascii_uppercase();
            if REGIONS.iter().any(|(c, _)| *c == code) { region = Some(code); }
        }
    }
    (language, region, traditional)
}

fn resolve_system_locale(language_tag: &str, region_tag: &str) -> SystemLocale {
    let (base, language_region, traditional) = locale_parts(language_tag);
    let (_, region, _) = locale_parts(region_tag);
    let region = region.or_else(|| language_region.clone()).unwrap_or_else(|| "US".to_string());
    let lang = match base.as_str() {
        "zh" if traditional || matches!(language_region.as_deref(), Some("TW" | "HK" | "MO")) => "zh-TW".to_string(),
        "zh" => "zh-CN".to_string(),
        "he" => "iw".to_string(),
        "in" => "id".to_string(),
        "nb" | "nn" => "no".to_string(),
        "en" | "fr" | "pt" => {
            let candidate = format!("{base}-{}", language_region.as_deref().unwrap_or(""));
            if LANGUAGES.iter().any(|(code, _)| *code == candidate) { candidate } else { base.clone() }
        }
        _ if LANGUAGES.iter().any(|(code, _)| *code == base) => base.clone(),
        _ => "en".to_string(),
    };
    let ui = match base.as_str() {
        "es" => crate::i18n::AppLanguage::SpanishLatinAmerica,
        "zh" if lang == "zh-TW" => crate::i18n::AppLanguage::ChineseTraditional,
        _ => crate::i18n::AppLanguage::OPTIONS.iter()
            .find(|(l, _)| l.code() == lang || l.code() == base)
            .map(|(l, _)| *l).unwrap_or_default(),
    };
    SystemLocale { language: lang, region, interface_language: ui }
}

#[cfg(target_os = "windows")]
fn system_tags() -> (String, String) {
    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn GetUserDefaultLocaleName(name: *mut u16, size: i32) -> i32;
        fn GetUserPreferredUILanguages(flags: u32, count: *mut u32, buffer: *mut u16, size: *mut u32) -> i32;
    }
    let mut format = [0u16; 85];
    let n = unsafe { GetUserDefaultLocaleName(format.as_mut_ptr(), format.len() as i32) };
    let regional = if n > 1 { String::from_utf16_lossy(&format[..n as usize - 1]) } else { String::new() };
    let mut languages = [0u16; 512];
    let mut count = 0u32;
    let mut size = languages.len() as u32;
    let ok = unsafe { GetUserPreferredUILanguages(8, &mut count, languages.as_mut_ptr(), &mut size) };
    let language = if ok != 0 && count != 0 {
        String::from_utf16_lossy(&languages[..languages.iter().position(|&x| x == 0).unwrap_or(languages.len())])
    } else { regional.clone() };
    (language, regional)
}

#[cfg(not(target_os = "windows"))]
fn system_tags() -> (String, String) {
    fn first(keys: &[&str]) -> String {
        keys.iter().find_map(|k| std::env::var(k).ok().filter(|v| !v.trim().is_empty())).unwrap_or_default()
    }
    // Locale environment belongs to this process. A new desktop session may need an
    // app restart before its changed environment is visible.
    (first(&["LC_ALL", "LC_MESSAGES", "LANGUAGE", "LANG"]), first(&["LC_ALL", "LC_ADDRESS", "LANG"]))
}

/// Rate-limit platform calls: rendering and network requests share the same effective locale.
pub fn system_locale() -> SystemLocale {
    use std::sync::OnceLock;
    use std::time::{Duration, Instant};
    static CACHE: OnceLock<parking_lot::Mutex<(Instant, SystemLocale)>> = OnceLock::new();
    let mut cached = CACHE.get_or_init(|| {
        let (language, region) = system_tags();
        parking_lot::Mutex::new((Instant::now(), resolve_system_locale(&language, &region)))
    }).lock();
    if cached.0.elapsed() >= Duration::from_secs(5) {
        let (language, region) = system_tags();
        *cached = (Instant::now(), resolve_system_locale(&language, &region));
    }
    cached.1.clone()
}

#[cfg(test)]
mod auto_locale_tests {
    use super::*;
    #[test]
    fn region_and_language_are_independent() {
        let s = resolve_system_locale("fr_CA.UTF-8", "en_IN");
        assert_eq!((s.language.as_str(), s.region.as_str()), ("fr-CA", "IN"));
        assert_eq!(s.interface_language, crate::i18n::AppLanguage::French);
    }
    #[test]
    fn chinese_script_and_invalid_fallback() {
        assert_eq!(resolve_system_locale("zh-Hant-TW", "zh_TW").language, "zh-TW");
        let s = resolve_system_locale("C", "invalid");
        assert_eq!((s.language.as_str(), s.region.as_str()), ("en", "US"));
    }
}
