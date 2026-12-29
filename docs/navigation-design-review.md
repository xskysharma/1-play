# Cross-device navigation, feed and settings refresh

## Current implementation

The floating dock follows a neutral dark graphite material in light, dark and
system appearances, with a wide sliding translucent selected-tab lens. Page
glass is independent. **Navigation glass** defaults on and can be toggled from
General without removing the dock, changing its geometry, or hiding its actions.
Off uses an opaque graphite pill; the navigation-only backdrop capture stops.

Phone/tablet docks use the existing bounded Haze backdrop and supported shader,
with a darker veil while labels are present. Top-right controls, back controls
and the separate squircle search/voice controls use the same graphite material without
an extra screen-capture layer. Desktop and the TV top bar use the same neutral
palette and gradients without claiming a native iOS material or a live desktop
blur. TV's remote focus, sidebar and large-screen layout remain intact.

Keep 1-play's Home, Shorts, Subscriptions and You destinations, the profile
avatar, long-press menus, accessibility descriptions, swipe selection, mini
player clearance, notifications and independently accessible search/microphone squircle buttons; no circular backplates or connected strip.
Never substitute a different app's plus action for Subscriptions.

## Design audit and implementation scope

Based on the published Android home, settings and download screenshots and the
current navigation source:

1. **Video cards (implemented):** unify the thumbnail and metadata as one card, with a restrained
   rim, consistent 16–20 dp corner family, 8–12 dp separation between items and
   slightly quieter secondary metadata. Avoid a second thick outer outline.
2. **Mini player:** converge toward one rounded, floating graphite capsule with
   thumbnail, title, actual playback progress and large play/close targets.
   Preserve its current docking, resizing, queue and accessibility behaviors;
   verify against small screens and foldables before changing placement.
3. **Feed filtering:** make category controls visually lighter than the content
   and the dock; a calm active lens and horizontal overflow are preferable to
   several competing heavy outlined surfaces.
4. **Downloads:** keep one strong accent primary button; simplify the quality
   rows to grouped selections with subtle separators, one selected indicator,
   file size/format where available, and clear progress or error states.
5. **Settings (implemented):** retain searchable groups and monochrome icons, but reduce
   repeated decorative bevels; harmonize spacing, disclosure arrows, headings,
   sliders, and switch labels. Keep distinct choices for page theme, page glass,
   navigation glass, text size and label visibility.
6. **Accessibility and motion (implemented in affected controls):** at least 48 dp touch targets where layout
   permits, strong contrast over bright thumbnails, RTL and large-text support,
   avoid extra full-screen blur captures or per-frame shader creation, and
   retain semantic labels when icons are displayed without text.

## Verification

Android tab and toolbar scrubbing use a continuous pointer-position lens with
a single release commit. Desktop measured-control scrubbing keeps ordinary
clicks and waits for a deliberate mouse drag or phased horizontal trackpad
movement; GUI event dispatch requires real Windows/Linux validation.

The feed style and refresh-motion math have independent JVM tests, and native
desktop layout helpers have focused unit tests. The refresh indicator is a visual
spring only: it does not postpone the underlying refresh request.

The navigation style's deterministic contrast and backdrop decisions are tested
independently, including light/bright content and solid mode. Existing screen
tests now exercise page glass off with navigation glass on and the inverse in
light mode. Real-device and desktop UI checks remain necessary before shipping:
bright/dark thumbnail backgrounds, scrolling down/up, rapid tab switching and
reselection, RTL, narrow phone, landscape, foldables/tablet, keyboard/mouse,
TV remote, and a mini player present. The Android effect approximates the
reference; rendering is not guaranteed pixel-identical across operating systems.


## Region, refresh and reliability

The region and YouTube language are content preferences, not an IP-location
override or a guarantee of exact personalized recommendations. The independent Android NewPipe/cache epoch and desktop cache revision reject stale completions and clear
old pagination when the selected content preferences change. The existing legacy authenticated InnerTube request implementation is unchanged; a fully atomic direct-request context must wait for a separately reviewed official account integration. App-interface
localization is a separate control; see [localization readiness](localization-readiness.md).
An optional restart remains available; normal preference refresh does not force
a restart.

Compact desktop machines use fewer parallel background feed/recommendation
workers instead of decoding and parsing all responses at once. The complete
request set and ordering remain intact. The updater-only reliability changes
are reused from the tested draft to bound retries, retain partial and previously
verified downloads, validate release metadata, and preserve explicit installation
confirmation. The Windows notification-feed database lock is released before
the callback writes to the feed. These changes require full platform CI and
on-device performance measurements before a production release; no zero-crash
or pixel-identical rendering claim is made.
