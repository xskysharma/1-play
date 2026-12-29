package com.streamtube.app.ui.screens.watch

import com.streamtube.app.data.prefs.AppSettings
import com.streamtube.app.data.prefs.PlayerToolbarOrder

/** Hidden shortcuts and the order within the optional top toolbar are stored. Play, Settings and exiting full screen are always available. */
internal enum class PlayerShortcut(val key: String, val title: String) {
    Speed("speed", "Playback speed"),
    Quality("quality", "Playing resolution"),
    Pip("pip", "Picture-in-picture"),
    Moment("moment", "Copy link at current time"),
    Autoplay("autoplay", "Autoplay"),
    Captions("captions", "Captions"),
    Headphones("headphones", "Background listening"),
    Skip("skip", "Previous and next video"),
    Seek("seek", "Jump back and forward"),
    Stretch("stretch", "Stretch or fit"),
    Frames("frames", "Step through frames"),
    Lock("lock", "Lock the screen"),
    Screenshot("screenshot", "Screenshot"),
    Likes("likes", "Like and dislike"),
    Comments("comments", "Comments and live chat"),
    Save("save", "Save to playlist"),
    Share("share", "Share"),
    More("more", "More videos"),
}

internal fun AppSettings.shows(control: PlayerShortcut) = control.key !in hiddenPlayerControls

internal fun AppSettings.orderedTopShortcuts(): List<PlayerShortcut> =
    PlayerToolbarOrder.read(playerToolbarOrder).mapNotNull { id -> PlayerShortcut.entries.firstOrNull { it.key == id } }
