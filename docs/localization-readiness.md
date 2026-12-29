# Interface localization readiness

## Current interface support

- **Windows/Linux:** 16 selectable interface variants (English plus 15 translated catalogs). All 15 catalogs currently share 1,137 keys; strings outside those catalogs can still fall back to English. The interface selector refreshes the running UI immediately and persists the selection. Restart is optional and stops playback.
- **Android/Android TV:** English and Russian resource sets. From Android 13 the in-app selector uses Android's persisted per-app locale setting and the system applies the language to the UI. On older Android versions the app follows the device language. The optional **Reload interface** action recreates the activity; it doesn't force a process restart. There are still hard-coded UI labels requiring extraction and translation.
- **Not the same thing:** YouTube language/region changes requested content, titles and other service-provided text; it does not translate the app interface. The desktop selector retains its existing behavior of allowing content and caption languages to follow the interface if they have not been set independently.

An audit found only **58 of 157** translatable Android string resources match desktop source text exactly. This is insufficient to register the desktop languages for Android without extensive resource extraction and translation; placeholder, plural, accessibility, and context review are also required. Do not register an untranslated locale merely to increase the number in the picker.

## Prioritized target: 25 interface variants

| Status | Language tags |
|---|---|
| Already available in desktop UI | en, az, de, es-419, fr, tr, vi, ru, uk, kk, ar, pl, ja, zh-CN, zh-TW, pt (Brazilian Portuguese catalog) |
| Additional prioritized translations | hi, bn, ur, id, ko, it, ta, te, th |

For Android, first complete extraction of user-facing strings and plurals across phone and TV; then translate and register the 23 remaining target variants, including the desktop catalogs only where source meaning and placeholders match. For desktop, extend the source catalog and translated catalogs together. Before exposing a new locale, verify resource-key parity, format/plural meaning, locale persistence, layout and bidirectional text (especially Arabic and Urdu), navigation and TV focus, and a real-device language-change smoke test.
