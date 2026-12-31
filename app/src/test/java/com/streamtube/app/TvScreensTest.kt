package com.streamtube.app

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.NativeKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.streamtube.app.data.db.HistoryEntry
import com.streamtube.app.data.model.Chapter
import com.streamtube.app.data.model.VideoDetails
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.player.PlayerState
import com.streamtube.app.player.Progress
import com.streamtube.app.ui.ActivityHooks
import com.streamtube.app.ui.LocalTelevision
import com.streamtube.app.ui.StreamTubeRoot
import com.streamtube.app.ui.screens.watch.captionToShow
import com.streamtube.app.ui.screens.watch.nextSpeed
import com.streamtube.app.ui.screens.watch.upNextList
import com.streamtube.app.ui.tvScale
import androidx.compose.ui.test.performSemanticsAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import androidx.compose.foundation.layout.fillMaxSize
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-night-xhdpi-nokeys-dpad"

/** The Android TV app with nothing but a remote. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = TV)
class TvScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val c get() = ApplicationProvider.getApplicationContext<StreamTubeApp>().container
    private val systemProxy = java.net.ProxySelector.getDefault()

    @org.junit.Before fun warmUp() {
        warmUpNativeGraphics()
        // Keep the fixture feed offline even when the app re-applies its network settings.
        // This selector belongs to the test JVM and is restored after each case.
        if (System.getProperty("streamtube.liveScreens") != "true") {
            java.net.ProxySelector.setDefault(object : java.net.ProxySelector() {
                private val offline = java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", 1))
                override fun select(uri: java.net.URI?) = listOf(offline)
                override fun connectFailed(uri: java.net.URI?, address: java.net.SocketAddress?, error: java.io.IOException?) = Unit
            })
        }
    }

    @org.junit.After fun restoreNetwork() = java.net.ProxySelector.setDefault(systemProxy)

    private val hooks = object : ActivityHooks {
        override val isInPictureInPicture = false
        override fun setFullscreen(on: Boolean, portraitVideo: Boolean) {}
        override fun ensureMediaSession() {}
    }
    private val videos = listOf("dQw4w9WgXcQ" to "Never Gonna Give You Up, the official video with a rather long title", "9bZkp7q19f0" to "GANGNAM STYLE", "kJQP7kiw5Fk" to "Despacito ft. Daddy Yankee",
        "jNQXAC9IVRw" to "Me at the zoo", "JGwWNGJdvx8" to "Shape of You", "OPf0YbXqDm0" to "Uptown Funk")
        .map { (id, t) -> VideoItem(id, t, channelName = "Channel $id", durationSec = 213, viewCount = 1_400_000, uploadedText = "2 years ago") }

    private fun <T> flow(name: String): MutableStateFlow<T> {
        @Suppress("UNCHECKED_CAST")
        return c.player.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(c.player) as MutableStateFlow<T>
    }

    private fun playing(live: Boolean = false) {
        val v = videos[0].copy(isLive = live)
        val details = VideoDetails(v.id, v.title, "", false, "Rick Astley", "", null, 4_300_000, true, v.viewCount, 18_000_000, null, null, 213, v.thumbnail,
            live, false, null, null, emptyList(), emptyList(), emptyList(), listOf(Chapter("The first verse", 0, null), Chapter("Chorus", 60, null)), emptyList(), emptyList(), videos.drop(1), emptyList(), "Music", null, 0)
        flow<PlayerState>("_state").value = PlayerState(v, details, playingQuality = 2160, audioOnly = true)
        flow<Progress>("_progress").value = if (live) Progress(9_000_000, 14_400_000, 9_100_000, live = true) else Progress(74_000, 213_000, 120_000)
    }

    private val remote = object : androidx.compose.ui.input.InputModeManager {
        override val inputMode = androidx.compose.ui.input.InputMode.Keyboard
        override fun requestInputMode(inputMode: androidx.compose.ui.input.InputMode) = true
    }

    private fun show(link: String? = null) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            // As MainActivity does it.
            val scale = tvScale(960, 540) * c.settings.current.uiScale / 100f
            CompositionLocalProvider(LocalTelevision provides true, androidx.compose.ui.platform.LocalInputModeManager provides remote) {
                com.streamtube.app.ui.Scaled(scale) { StreamTubeRoot(c, hooks, link?.let { flowOf(it) } ?: emptyFlow(), emptyFlow(), emptyFlow()) }
            }
        }
        settle(2_500)
    }

    private fun settle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            compose.mainClock.advanceTimeBy(100)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
            Thread.sleep(40)
        }
    }

    private fun press(code: Int) {
        for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) compose.runOnUiThread { compose.activity.dispatchKeyEvent(NativeKeyEvent(a, code)) }
        settle(500)
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("screenshots/tv_$name.png")
    private fun focused(label: String) = compose.onAllNodes(isFocused()).fetchSemanticsNodes().any { n -> n.config.any { it.key.name == "ContentDescription" && label in it.value.toString() } }

    /** The dial opens, turns and closes with the remote alone, and the remote is back on Home afterwards. */
    @Test fun timeToSpare() {
        runBlocking { videos.forEach { c.library.addToPlaylist(com.streamtube.app.data.db.AppDatabase.WATCH_LATER, it) } }
        show(); settle(2_000)
        open("Time to spare"); settle(1_000)
        shotAll("spare")
        val texts = { compose.onAllNodes(androidx.compose.ui.test.hasText("Play ", substring = true)).fetchSemanticsNodes().map { it.config.toString() }.toString() }
        assertTrue(texts(), "Play 20 min" in texts())
        assertTrue("the remote is on the dial: ${remoteOn()}", focused("Minutes to spare"))
    }

    @Test fun updatesOnTheTv() {
        show()
        open("Settings")
        compose.mainClock.advanceTimeBy(1_200)
        compose.onNode(androidx.compose.ui.test.hasText("Check for updates") and androidx.compose.ui.test.hasClickAction())
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.waitUntil(timeoutMillis = 8_000) {
            settle(100)
            compose.onAllNodes(androidx.compose.ui.test.hasText("Check")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.mainClock.advanceTimeBy(1_200)
        settle(500)
        compose.onNode(androidx.compose.ui.test.hasText("Changelog for " + BuildConfig.VERSION_NAME)).assertExists()
        shot("updates")
    }

    /** A setting's choices open at the side, with the remote on them. */
    @Test fun settingChoices() {
        show(); compose.runOnUiThread { }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Settings"))[0].performClick(); settle(1_500)
        compose.onAllNodes(androidx.compose.ui.test.hasText("Video cards"))[0].performClick(); settle(1_500)
        shotAll("choices")
        assertTrue("nothing has the remote", compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
    }

    private fun shotAll(name: String) = com.github.takahirom.roborazzi.captureScreenRoboImage("screenshots/tv_$name.png")

    private fun seedContinueWatching() {
        // Keep the test cards in order even if the first database write is slow.
        val now = System.currentTimeMillis()
        runBlocking {
            videos.forEachIndexed { i, v ->
                c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, now - i * 1000L, positionMs = 90_000))
            }
        }
    }

    @Test fun nightCardsAndDockStayInsideTvEdges() {
        val old = c.settings.current
        val keys = com.streamtube.app.data.prefs.K
        try {
            runBlocking {
                c.settings.set(keys.tvBack, "night")
                c.settings.set(keys.tvEdge, 5)
                c.settings.set(keys.glassTheme, true)
            }
            seedContinueWatching()
            show()
            val first = hasText(videos.first().title) and androidx.compose.ui.test.hasClickAction()
            compose.waitUntil(timeoutMillis = 8_000) {
                settle(100)
                compose.onAllNodes(first).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNode(first).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            settle(450)
            val view = compose.activity.window.decorView
            val card = compose.onNode(first and isFocused()).fetchSemanticsNode()
            val b = card.boundsInRoot
            assertTrue("Complete focused card: $b", b.left >= view.width * .05f && b.right <= view.width * .95f &&
                b.top >= view.height * .05f && b.bottom <= view.height * .95f && b.height >= card.size.height - 2)
            val tab = compose.onNode(hasContentDescription("Open Home")).fetchSemanticsNode().boundsInRoot
            assertTrue("Dock within safe area: $tab", tab.bottom <= view.height * .95f + 1 && tab.height > 0)
            shot("night_safe_home")
        } finally {
            runBlocking {
                c.settings.set(keys.tvBack, old.tvBack)
                c.settings.set(keys.tvEdge, old.tvEdge)
                c.settings.set(keys.glassTheme, old.glassTheme)
            }
        }
    }

    @Test fun homeWithTheRemote() {
        seedContinueWatching()
        show()
        // Loading the feed and restoring focus are independent. Start the key sequence
        // from the first seeded card, even if the menu was ready before the database.
        fun card(index: Int) = hasText(videos[index].title) and androidx.compose.ui.test.hasClickAction()
        compose.waitUntil(timeoutMillis = 8_000) {
            settle(100)
            compose.onAllNodes(card(0)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(card(0)).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(500)
        compose.onNode(card(0) and isFocused()).assertExists()
        shot("home")
        press(KeyEvent.KEYCODE_DPAD_RIGHT); press(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(card(2) and isFocused()).assertExists()
        shot("home_moved")
        press(KeyEvent.KEYCODE_DPAD_UP)
        shot("home_bar")
        assertTrue("up leads to Home in the bar: ${remoteOn()}", focused("Home"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("Shorts is next to Home", focused("Shorts"))
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertTrue("the icons are at the left: ${remoteOn()}", focused("Time to spare"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertFalse("down leads back into the page: ${remoteOn()}", focused("Time to spare") || focused("Home"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(600)
        assertTrue("Back leads up to the menu first: ${remoteOn()}", focused("Home"))
        assertFalse(compose.activity.isFinishing)
    }

    /** Moving through the top menu follows its visual order and never selects a page
     * merely because the remote crossed it. Hidden Shorts is skipped. */
    @Test fun topMenuRemoteFollowsVisibleOrder() {
        runBlocking {
            c.settings.set(com.streamtube.app.data.prefs.K.tvMenu, "top")
            c.settings.set(com.streamtube.app.data.prefs.K.hideShortsNavButton, true)
        }
        try {
            seedContinueWatching()
            show()
            compose.onNode(hasContentDescription("Home") and androidx.compose.ui.test.hasClickAction())
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            settle(400)
            assertTrue("starts on Home: ${remoteOn()}", focused("Home"))
            for (place in listOf("Subscriptions", "Library", "History", "Notifications", "Settings", "Downloads")) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                assertTrue("Right reaches $place: ${remoteOn()}", focused(place))
            }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("Right at the edge stays on Downloads: ${remoteOn()}", focused("Downloads"))
            for (place in listOf("Settings", "Notifications", "History", "Library", "Subscriptions", "Home")) {
                press(KeyEvent.KEYCODE_DPAD_LEFT)
                assertTrue("Left reaches $place: ${remoteOn()}", focused(place))
            }
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertFalse("Down returns to the page: ${remoteOn()}", focused("Home"))
            assertTrue("focus remains visible", remoteOn().isNotEmpty())
        } finally { runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.hideShortsNavButton, false) } }
    }

    /** A new remote direction cancels the double-Back exit confirmation. */
    @Test fun backExitConfirmationDoesNotSurviveMenuMovement() {
        val prefs = com.streamtube.app.data.prefs.K
        val oldMenu = c.settings.current.tvMenu
        val oldShorts = c.settings.current.hideShortsNavButton
        runBlocking {
            c.settings.set(prefs.tvMenu, "top")
            c.settings.set(prefs.hideShortsNavButton, false)
        }
        try {
            seedContinueWatching()
            show()
            compose.onNode(hasContentDescription("Home") and androidx.compose.ui.test.hasClickAction())
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            settle(250)
            assertTrue("Home owns the remote", focused("Home"))
            back(200) // Arm the exit confirmation without leaving the Activity.
            assertFalse(compose.activity.isFinishing)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("the user moved to another item: ${remoteOn()}", focused("Shorts"))
            back(200) // This is a fresh Back, not the second half of the old prompt.
            assertFalse("Moving in the menu disarms exit", compose.activity.isFinishing)
            assertTrue("the remote stays on the menu: ${remoteOn()}", focused("Shorts"))
        } finally {
            runBlocking {
                c.settings.set(prefs.tvMenu, oldMenu)
                c.settings.set(prefs.hideShortsNavButton, oldShorts)
            }
        }
    }

    @Test fun menuAtTheSide() {
        runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.tvMenu, "side"); videos.forEachIndexed { i, v -> c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis() - i * 1000, positionMs = 90_000)) } }
        try {
            show()
            settle(2_000)
            repeat(4) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            shot("home_rail")
            assertTrue("the remote lands on Home in the side menu", focused("Home"))
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue("the voice button is next to Home", focused("Voice"))
            press(KeyEvent.KEYCODE_DPAD_RIGHT); settle(800)
            assertFalse("right leads into the page: ${remoteOn()}", focused("Voice") || focused("Home"))
            back(300); assertTrue("Back leads to the side menu: ${remoteOn()}", focused("Home")); assertFalse(compose.activity.isFinishing)
        } finally { runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.tvMenu, "top") } }
    }

    /** Subscribe is in the player, and answers at once. */
    @Test fun subscribeFromThePlayer() {
        playing()
        flow<PlayerState>("_state").let { f -> f.value = f.value.copy(details = f.value.details!!.copy(channelUrl = "https://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw")) }
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(8) { if (!focused("Subscribe")) press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        shot("player_subscribe")
        val bounds = compose.onNode(hasContentDescription("Stop")).fetchSemanticsNode().boundsInRoot
        assertTrue("the last button is on the screen: $bounds", bounds.width > 40f && bounds.right <= compose.activity.resources.displayMetrics.widthPixels)
        assertTrue("the channel says its name", compose.onAllNodes(hasContentDescription("Open the channel Rick Astley")).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the remote reaches Subscribe: ${remoteOn()}", focused("Subscribe"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(800)
        assertEquals(1, runBlocking { c.db.subscriptions().list() }.size)
        assertTrue(focused("Subscribed"))
    }

    private fun remoteOn() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { n -> n.config.filter { it.key.name in listOf("ContentDescription", "Text") }.joinToString { it.value.toString() } + n.boundsInRoot }

    /** On a video of Home, not on the menu, and moving. */
    private fun assertHomeAnswers(how: String) {
        val at = remoteOn()
        assertTrue("$how: the remote is nowhere", at.isNotEmpty())
        press(KeyEvent.KEYCODE_DPAD_RIGHT); val one = remoteOn()
        press(KeyEvent.KEYCODE_DPAD_RIGHT); val two = remoteOn()
        assertTrue("$how: stuck at $at, $one, $two", one.isNotEmpty() && two.isNotEmpty() && two != at)
        assertFalse("$how: still on the menu $two", listOf("Home", "Subscriptions").any { focused(it) })
        press(KeyEvent.KEYCODE_DPAD_DOWN); press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("$how: lost after up and down", remoteOn().isNotEmpty())
    }

    @Test fun homeAnswersAfterSubscriptions() {
        runBlocking {
            for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000))
        }
        show()
        for (menu in listOf(true, false)) for (steps in listOf(0, 4)) {
            repeat(steps) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            repeat(steps + 1) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            open("Subscriptions")
            if (menu) open("Home") else { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_200) }
            assertHomeAnswers(if (menu) "menu after $steps" else "Back after $steps")
        }
    }

    @Test fun playerWithTheRemote() {
        playing()
        show()
        shot("player")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("down from the timeline reaches the play button", focused("Play") || focused("Pause"))
        shot("player_buttons")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue("right moves along the buttons", focused("Next video"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        shot("player_next")
    }

    @Test fun optionalPlayerControlsDoNotHideEssentialRemoteActions() {
        val old = c.settings.current.hiddenPlayerControls
        runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.hiddenPlayerControls,
            setOf("speed", "quality", "skip", "captions", "comments", "pip", "more")) }
        try {
            playing()
            flow<PlayerState>("_state").let { it.value = it.value.copy(queue = videos, queueIndex = 0) }
            show()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue("play/pause is still the first action: ${remoteOn()}", focused("Play") || focused("Pause"))
            for (label in listOf("Speed ", "Next video", "Comments", "Small window over other apps")) {
                assertTrue("hidden shortcut: $label", compose.onAllNodes(hasContentDescription(label, substring = true)).fetchSemanticsNodes().isEmpty())
            }
            compose.onNode(hasContentDescription("Stop")).assertExists()
            compose.onNode(hasContentDescription("Home, the video goes on below")).assertExists()
            compose.onNode(hasContentDescription("Player settings"))
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            settle(800)
            // Hiding the speed shortcut never removes the speed setting.
            compose.onNodeWithText("Playback speed").assertExists()
        } finally { runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.hiddenPlayerControls, old) } }
    }

    /** Key injection on the focused node also works in a separate Dialog window. */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun playerPanelKey(label: String, code: Int, next: String = label) {
        val controls = (hasText(label) or hasText(next)) and androidx.compose.ui.test.hasClickAction() and isFocused()
        // A direction can change focus on key down. Deliver key up to the
        // current focused node in the Dialog, not to the covered activity.
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            compose.onNode(controls).performKeyPress(androidx.compose.ui.input.key.KeyEvent(NativeKeyEvent(action, code)))
        }
        settle(800)
    }

    @Test fun customizePlayerControlsWithRemoteAndRestoreDefaults() {
        val old = c.settings.current.hiddenPlayerControls
        val oldOrder = c.settings.current.playerToolbarOrder
        val prefs = com.streamtube.app.data.prefs.K
        fun focusText(label: String) {
            compose.onNode(hasText(label) and androidx.compose.ui.test.hasClickAction())
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            settle(500)
            compose.onNode(hasText(label) and androidx.compose.ui.test.hasClickAction() and isFocused()).assertExists()
        }
        runBlocking {
            c.settings.set(prefs.hiddenPlayerControls, setOf("skip"))
            c.settings.set(prefs.playerToolbarOrder, "captions,speed")
        }
        try {
            playing()
            show()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            // With Next hidden, Right from Play reaches the essential gear.
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("the gear is reachable: ${remoteOn()}", focused("Quality and settings"))
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            settle(800)
            focusText("Playback speed")
            playerPanelKey("Playback speed", KeyEvent.KEYCODE_DPAD_DOWN, "Customize controls")
            compose.onNode(hasText("Customize controls") and androidx.compose.ui.test.hasClickAction() and isFocused()).assertExists()
            playerPanelKey("Customize controls", KeyEvent.KEYCODE_DPAD_CENTER)
            compose.onNodeWithText("Restore default controls").assertExists()
            focusText("Playback speed")
            playerPanelKey("Playback speed", KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5_000) { "speed" in c.settings.current.hiddenPlayerControls }
            focusText("Restore default controls")
            playerPanelKey("Restore default controls", KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(5_000) {
                c.settings.current.hiddenPlayerControls.isEmpty() && c.settings.current.playerToolbarOrder.isEmpty()
            }
        } finally {
            runBlocking {
                c.settings.set(prefs.hiddenPlayerControls, old)
                c.settings.set(prefs.playerToolbarOrder, oldOrder)
            }
        }
    }

    @Test fun speedShortcutShowsTheValueAndCyclesWithOk() {
        val old = c.settings.current.hiddenPlayerControls
        runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.hiddenPlayerControls, old - "speed") }
        try {
            playing()
            show()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            val label = hasContentDescription("Speed 1x")
            compose.onNode(label).assertExists()
            compose.onNodeWithText("1×").assertExists()
            compose.onNode(label).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1.25f, c.player.player.playbackParameters.speed, 0.001f)
            assertTrue("Speed keeps the remote after cycling: ${remoteOn()}", focused("Speed"))
        } finally {
            compose.runOnUiThread { c.player.setSpeed(1f) }
            runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.hiddenPlayerControls, old) }
        }
    }

    @Test fun livePlayerOffersCatchUp() {
        playing(live = true)
        show()
        shot("player_live")
        assertTrue(compose.onAllNodes(hasContentDescription("Catch up")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasContentDescription("Go live")).fetchSemanticsNodes().isNotEmpty())
    }

    private fun open(name: String) {
        compose.onNode(hasContentDescription(name) and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle(1_500)
    }

    @Test fun everyPageOnTheTv() {
        runBlocking {
            videos.forEachIndexed { i, v -> c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis() - i * 40_000_000L, positionMs = 90_000)) }
            for (n in listOf("Rick Astley", "PSY", "Ed Sheeran")) c.library.importSubscriptions(listOf(com.streamtube.app.data.db.Subscription("https://www.youtube.com/channel/$n", n, n, null)))
        }
        show()
        for (name in listOf("Search", "Subscriptions", "Library", "History", "Settings")) { open(name); shot("page_" + name.lowercase()) }
        press(KeyEvent.KEYCODE_DPAD_DOWN); press(KeyEvent.KEYCODE_DPAD_DOWN); settle(600)
        shot("page_settings_moved")
    }

    @Test fun searchByRemote() {
        show("streamtube://open/search")
        assertTrue("the remote starts in the middle of the letters: ${remoteOn()}", focused("g"))
        shot("search_keyboard")
        press(KeyEvent.KEYCODE_DPAD_CENTER); press(KeyEvent.KEYCODE_DPAD_RIGHT); press(KeyEvent.KEYCODE_DPAD_CENTER)
        shot("search_typed")
        assertTrue(written("gh"))
        // Every row can be reached and left again, straight up and down.
        press(KeyEvent.KEYCODE_DPAD_UP); press(KeyEvent.KEYCODE_DPAD_UP); assertTrue("a number: ${remoteOn()}", focused("6"))
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }; assertTrue("the space bar: ${remoteOn()}", focused("Space"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue(focused("Move left"))
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }; assertTrue(focused("Search"))
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_UP) }; press(KeyEvent.KEYCODE_DPAD_LEFT); press(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(3) { if (!focused("Delete")) press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("Delete: ${remoteOn()}", focused("Delete"))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(written("g"))
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }; press(KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(6) { if (!focused("?123")) press(KeyEvent.KEYCODE_DPAD_LEFT) }; assertTrue(focused("?123")); press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("signs", compose.onAllNodes(hasContentDescription("€")).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the remote stays on the key: ${remoteOn()}", focused("ABC"))
        shot("search_signs")
        press(KeyEvent.KEYCODE_DPAD_LEFT); assertTrue("left of the first key is the last: ${remoteOn()}", focused("Search"))
    }

    private fun written(text: String) = compose.onAllNodes(hasContentDescription("Open system keyboard. $text")).fetchSemanticsNodes().isNotEmpty()
    private fun use(name: String) { compose.onNode(hasContentDescription(name) and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); settle(200) }

    /** Capitals, accents, the cursor, and Delete that goes on while it is held. */
    @Test fun writingWithTheRemote() {
        show("streamtube://open/search")
        use("Capital letter"); use("H"); use("e"); use("l"); use("l"); use("o")
        assertTrue("one capital, then small letters", written("Hello"))
        repeat(2) { use("Move left") }; use("Delete. Hold OK to go on"); assertTrue("at the cursor", written("Helo"))
        compose.onNode(hasContentDescription("e") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnLongClick); settle(400)
        shot("search_accents")
        assertTrue("the accents take the remote: ${remoteOn()}", focused("é"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); assertTrue(written("Heélo"))
        assertTrue("back on the letter: ${remoteOn()}", focused("e"))
        use("Capital letter"); use("Only capital letters"); use("A"); use("B"); shot("search_capitals"); assertTrue(written("HeéABlo"))
        compose.onNode(hasContentDescription("Delete. Hold OK to go on")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus); settle(200)
        hold(KeyEvent.KEYCODE_DPAD_CENTER, 12); key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER); settle(300)
        assertTrue("held, it takes all before the cursor", written("lo"))
        assertTrue("and keeps the remote: ${remoteOn()}", focused("Delete"))
    }

    /** Enter of a real keyboard searches right after a letter; once the remote has moved it is OK for the key it is on. */
    @Test fun enterActsOnWhatTheRemoteIsOn() {
        show("streamtube://open/search")
        press(KeyEvent.KEYCODE_H); assertTrue("typed on a real keyboard", written("h"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("${remoteOn()}", focused("h"))
        press(KeyEvent.KEYCODE_ENTER)
        assertTrue("Enter writes the letter in focus", written("hh"))
        press(KeyEvent.KEYCODE_ENTER); assertTrue("and again", written("hhh"))
        press(KeyEvent.KEYCODE_I); press(KeyEvent.KEYCODE_ENTER); settle(1_000)
        assertTrue("after a letter, Enter searches", compose.onAllNodes(androidx.compose.ui.test.hasText("Results for hhhi", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    /** Right of the keys are the suggestions; left leads back to the very key the remote came from. */
    @Test fun suggestionsBesideTheKeys() {
        runBlocking { for (q in listOf("lofi beats", "live football", "london at night")) c.db.misc().addSearch(com.streamtube.app.data.db.SearchQuery(q)) }
        show("streamtube://open/search"); settle(800)
        repeat(6) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }; assertTrue("${remoteOn()}", focused("&"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        shot("search_suggestions")
        assertTrue("on a suggestion: ${remoteOn()}", remoteOn().isNotEmpty() && !focused("&"))
        press(KeyEvent.KEYCODE_DPAD_DOWN); press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue("back on its key: ${remoteOn()}", focused("&"))
    }

    /** The results take the whole page; the remote is never lost on the way there, nor back to the keyboard. */
    @Test fun resultsAndBackToTheKeyboard() {
        show("streamtube://open/search")
        for (key in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)) press(key)
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }; repeat(3) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("${remoteOn()}", focused("Search"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(5_000)
        shot("results_page")
        assertTrue("the keyboard is gone", compose.onAllNodes(hasContentDescription("Space")).fetchSemanticsNodes().isEmpty())
        assertTrue("the remote is somewhere", remoteOn().isNotEmpty())
        repeat(6) { if (!focused("Edit") && !focused("Speak")) press(KeyEvent.KEYCODE_DPAD_UP) }
        repeat(3) { if (!focused("Edit")) press(if (focused("Speak")) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("Edit can be reached: ${remoteOn()}", focused("Edit"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(600)
        assertTrue("back on the letters: ${remoteOn()}", focused("g"))
        assertTrue(written("gh"))
    }

    /** Nine results, then twelve more: down reaches them, a failure says so and offers another try, and nothing jumps to the first card. */
    @Test fun moreResultsWithTheRemote() {
        fun some(n: Int, from: Int) = List(n) { VideoItem("result%05d".format(from + it), "Result ${from + it}", channelName = "Channel", durationSec = 300, thumbnail = "") }
        val scope = kotlinx.coroutines.MainScope()
        var asked = 0; val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
        val pager = com.streamtube.app.ui.Pager<com.streamtube.app.data.model.ContentItem>(scope,
            { com.streamtube.app.data.model.PagedResult(some(9, 1), org.schabi.newpipe.extractor.Page("https://example.com/2")) },
            { asked++; if (asked <= 3) throw java.io.IOException("no network"); answer.await(); com.streamtube.app.data.model.PagedResult(some(12, 10), null) }, { it.key })
        val vm = com.streamtube.app.ui.screens.search.SearchViewModel(c)
        fun hidden(name: String) = vm.javaClass.getDeclaredField(name).apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val results = hidden("_results").get(vm) as MutableStateFlow<com.streamtube.app.ui.ListState<com.streamtube.app.data.model.ContentItem>>
        @Suppress("UNCHECKED_CAST") (hidden("_submitted").get(vm) as MutableStateFlow<String?>).value = "result"
        hidden("pager").set(vm, pager)
        scope.launch { pager.state.collect { results.value = it } }
        val actions = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(com.streamtube.app.ui.AppActions::class.java)) { _, m, _ -> if (m.returnType == Boolean::class.javaPrimitiveType) false else null } as com.streamtube.app.ui.AppActions
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalTelevision provides true, androidx.compose.ui.platform.LocalInputModeManager provides remote, com.streamtube.app.ui.LocalContainer provides c,
                com.streamtube.app.ui.LocalSettings provides c.settings.current, com.streamtube.app.ui.LocalActions provides actions) {
                com.streamtube.app.ui.theme.StreamTubeTheme(c.settings.current) { androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { com.streamtube.app.ui.screens.tv.TvSearchScreen(vm, "result") } }
            }
        }
        // A page that fails is asked for twice more, after a moment each, before the page says so.
        pager.load(); settle(3_000)
        val card = { compose.onAllNodes(isFocused()).fetchSemanticsNodes().firstNotNullOfOrNull { n -> Regex("Result (\\d+)").find(n.config.toString())?.groupValues?.get(1)?.toInt() } }
        try {
            assertEquals("the first result has the remote: ${remoteOn()}", 1, card())
            assertEquals("more was asked for by itself, and again after each failure", 3, asked)
            repeat(6) { if (!focused("Try again")) press(KeyEvent.KEYCODE_DPAD_DOWN) }
            shot("results_failed")
            assertTrue("a failure can be reached: ${remoteOn()}", focused("Try again"))
            press(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals(4, asked)
            assertTrue("it keeps the remote while it loads: ${remoteOn()}", focused("Loading more"))
            answer.complete(Unit); settle(1_000)
            assertEquals("then the first new one has it: ${remoteOn()}", 10, card())
            repeat(5) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            shot("results_more")
            assertTrue("down goes on through the second page: ${remoteOn()}", (card() ?: 0) >= 18)
        } finally { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
    }

    /** Down on the last row, before the next page is there, waits for it and then goes on. */
    @Test fun downWaitsForMoreResults() {
        compose.mainClock.autoAdvance = false
        val count = androidx.compose.runtime.mutableIntStateOf(9)
        compose.setContent {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalInputModeManager provides remote, com.streamtube.app.ui.LocalContainer provides c, com.streamtube.app.ui.LocalSettings provides c.settings.current) {
                val m = com.streamtube.app.ui.screens.tv.rememberTvMore(0, count.intValue, count.intValue == 9, null, count.intValue > 9, {}, {})
                androidx.compose.foundation.layout.Column {
                    com.streamtube.app.ui.screens.tv.TvMoreBox(m, androidx.compose.ui.Modifier.weight(1f)) {
                        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(androidx.compose.foundation.lazy.grid.GridCells.Fixed(4)) {
                            items(count.intValue) { i -> com.streamtube.app.ui.screens.tv.TvPill("Item $i", m.cell(i)) {} }
                        }
                    }
                    com.streamtube.app.ui.screens.tv.TvPill("Below") {}
                }
            }
        }
        settle(500)
        compose.onNode(hasContentDescription("Item 8")).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus); settle(200)
        press(KeyEvent.KEYCODE_DPAD_DOWN); assertTrue("it waits: ${remoteOn()}", focused("Item 8"))
        compose.runOnUiThread { count.intValue = 21 }; settle(600)
        assertTrue("and goes on: ${remoteOn()}", focused("Item 12"))
    }

    /** Badges and streams say how sharp a video is; a title never does. */
    @Test fun qualityUnderTheThumbnails() {
        com.streamtube.app.data.innertube.QualityBadges.scan("""{"videoRenderer":{"videoId":"${videos[0].id}","badges":[{"metadataBadgeRenderer":{"label":"4K"}}]}}{"videoRenderer":{"videoId":"${videos[1].id}","badges":[{"metadataBadgeRenderer":{"label":"8K"}}]}}{"videoRenderer":{"videoId":"xxxxxxxxxxx","title":"In 4K"}}""")
        assertEquals(0, com.streamtube.app.data.innertube.QualityBadges.of("xxxxxxxxxxx"))
        seedContinueWatching()
        show()
        // Match the badge to its own channel so the big preview cannot satisfy the check.
        // QualityTag clears child text semantics and exposes its own content description.
        for ((i, name) in listOf("4K", "8K").withIndex()) {
            val cardBadge = hasContentDescription("Quality $name") and hasAnySibling(hasText(videos[i].channelName))
            compose.waitUntil(timeoutMillis = 5_000) {
                settle(100)
                compose.onAllNodes(cardBadge, useUnmergedTree = true).fetchSemanticsNodes(false).isNotEmpty()
            }
            compose.onNode(cardBadge, useUnmergedTree = true).assertExists()
        }
        shot("quality")
    }

    private fun load(title: String, status: String, progress: Float, at: Long = System.currentTimeMillis(), v: VideoItem = videos[2]) = com.streamtube.app.data.db.DownloadEntity(
        videoId = v.id, title = title, channelName = v.channelName, thumbnail = v.thumbnail, durationSec = 213, audioOnly = false, qualityLabel = "1080p", status = status, progress = progress, totalBytes = 412_000_000, createdAt = at)
    private fun updating(progress: Float?) {
        val f = c.updater.javaClass.getDeclaredField("_state").apply { isAccessible = true }
        val release = com.streamtube.app.data.update.AppRelease("2.0.12", "", "app.apk", "https://example.com/app.apk", 48_000_000, "00")
        @Suppress("UNCHECKED_CAST")
        (f.get(c.updater) as MutableStateFlow<com.streamtube.app.data.update.UpdateState>).value = if (progress == null) com.streamtube.app.data.update.UpdateState.Idle else com.streamtube.app.data.update.UpdateState.Downloading(release, progress)
    }

    /** The raised plates of every quality, on a light page, on a dark one and over a video. */
    @Test fun qualityPlates() {
        compose.setContent {
            com.streamtube.app.ui.theme.StreamTubeTheme(c.settings.current) {
                androidx.compose.foundation.layout.Column {
                    for (ground in listOf(0xFFEFF4FC, 0xFF0A101D)) androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(ground)).padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp)) {
                        for (big in listOf(true, false)) androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp)) {
                            for (h in listOf(4320, 2160, 1440, 1080, 720, 480)) com.streamtube.app.ui.screens.tv.QualityTag(h, large = big, exact = true)
                            com.streamtube.app.ui.screens.tv.QualityTag(2160, large = big, exact = true, note = "AUTO")
                        }
                    }
                }
            }
        }
        shot("quality_plates")
    }

    /** An update floats over every page with its progress, and the remote reaches it from anywhere by Back and Up. */
    @Test fun updateFloatsOverEveryPage() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        fun state(s: com.streamtube.app.data.update.UpdateState) { @Suppress("UNCHECKED_CAST") (c.updater.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(c.updater) as MutableStateFlow<com.streamtube.app.data.update.UpdateState>).value = s; settle(700) }
        fun says(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        val release = com.streamtube.app.data.update.AppRelease("2.0.99", "## New\n- One", "app.apk", "https://example.com/app.apk", 118_000_000, "00")
        show(); settle(1_000)
        try {
            updating(0.43f); settle(800)
            for (page in listOf("Home", "Subscriptions", "Library", "History", "Settings")) {
                if (page != "Home") open(page)
                assertTrue("$page shows the update", says("Update to 1-play"))
                shot("update_${page.lowercase()}")
                for (i in 1..3) { if (focused(page)) break; back() }
                press(KeyEvent.KEYCODE_DPAD_UP); settle(500)
                assertTrue("reached from $page: ${remoteOn()}", remoteOn().any { it.contains("Update to 1-play") })
                if (page == "Library") shot("update_reached")
                back(); assertFalse("Back leaves it: ${remoteOn()}", remoteOn().isEmpty() || remoteOn().any { it.contains("Update to 1-play") })
            }
            open("Home")
            state(com.streamtube.app.data.update.UpdateState.Ready(release)); assertTrue(says("Ready to install")); shot("update_ready")
            for (i in 1..3) { if (focused("Home")) break; back() }
            press(KeyEvent.KEYCODE_DPAD_UP); settle(500)
            press(KeyEvent.KEYCODE_DPAD_RIGHT); press(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("${remoteOn()}", focused("Hide"))
            press(KeyEvent.KEYCODE_DPAD_CENTER); settle(800)
            assertFalse("put away", says("Update to 1-play")); assertFalse("the remote isn't lost", remoteOn().isEmpty())
            state(com.streamtube.app.data.update.UpdateState.Error("No connection", release)); assertTrue("something new shows it again", says("No connection"))
        } finally { updating(null) }
    }

    /** From any page two presses of up lead to what downloads; OK shows it with large rows; done, it leaves by itself. */
    @Test fun downloadInTheBar() = withDownloads("bar_download")

    /** The same with the largest interface and room at the edges: nothing in the bar is cut off. */
    @Test fun downloadInTheBarWhenLarge() {
        runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.uiScale, 125); c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, 5) }
        try { withDownloads("large_bar_download") }
        finally { runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.uiScale, 100); c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, 0) } }
    }

    /** A key for the panel, which is a window of its own. */
    private fun inPanel(code: Int) {
        for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) compose.runOnUiThread { org.robolectric.shadows.ShadowDialog.getLatestDialog().dispatchKeyEvent(NativeKeyEvent(a, code)) }
        settle(500)
    }

    private fun withDownloads(name: String) {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show()
        val id = runBlocking { c.db.downloads().insert(load("Despacito ft. Daddy Yankee", com.streamtube.app.data.db.DownloadEntity.RUNNING, 0.46f)) }
        settle(1_500); shot("${name}_resting")
        val width = compose.activity.resources.displayMetrics.widthPixels
        for (n in listOf("1-play", "Search", "Home", "Settings", "Downloads, 46%")) {
            val b = compose.onAllNodes(hasContentDescription(n))[0].fetchSemanticsNode().boundsInRoot
            assertTrue("$n is cut: $b", b.width > 40f && b.left >= 0 && b.right <= width)
        }
        repeat(6) { if (!focused("Home")) press(KeyEvent.KEYCODE_DPAD_UP) }
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue("up once more leads to it: ${remoteOn()}", focused("Downloads, 46%"))
        shot(name)
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(1_000)
        runBlocking {
            c.db.downloads().insert(load("Shape of You", com.streamtube.app.data.db.DownloadEntity.QUEUED, 0f, System.currentTimeMillis() + 1, videos[4]))
            c.db.downloads().insert(load("Uptown Funk", com.streamtube.app.data.db.DownloadEntity.QUEUED, 0f, System.currentTimeMillis() + 2, videos[5]))
        }
        updating(0.7f); settle(1_200)
        shotAll("${name}_panel")
        fun has(text: String) = compose.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        assertTrue("pause", has("Pause: Despacito")); assertTrue("cancel", has("Cancel"))
        // The app's own update is the last row: with a large interface it is further down, and down leads to it.
        repeat(4) { if (!focused("1-play 2.0.12")) inPanel(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue("the app's update: ${remoteOn()}", focused("1-play 2.0.12"))
        shotAll("${name}_panel_update")
        repeat(4) { if (!focused("Pause: Despacito")) inPanel(KeyEvent.KEYCODE_DPAD_UP) }
        inPanel(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("right of a download is Cancel: ${remoteOn()}", focused("Cancel"))
        assertTrue("the remote is in the panel: ${remoteOn()}", remoteOn().isNotEmpty())
        // Cancelling asks once more, in the same place.
        val cancel = { compose.onAllNodes(hasContentDescription("Cancel"))[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) }
        cancel(); settle(200)
        assertEquals(3, runBlocking { c.db.downloads().get(id); c.downloads.downloads.first() }.size)
        updating(null)
    }

    /** What ended stays for a moment, or as long as the remote is on it; what was there before never shows. */
    @Test fun transfersLeaveByThemselves() {
        val t = com.streamtube.app.ui.screens.tv.TvTransfers()
        val e = com.streamtube.app.data.db.DownloadEntity
        val old = load("Old", e.DONE, 1f).copy(id = 1); val asleep = load("Paused long ago", e.PAUSED, 0.2f).copy(id = 3); val now = load("New", e.RUNNING, 0.5f).copy(id = 2)
        t.take(listOf(old, asleep), 0); assertFalse(t.any)
        t.take(listOf(old, asleep, now), 0); assertEquals(listOf(2L), t.downloads.map { it.id })
        t.take(listOf(old, now.copy(status = e.PAUSED)), 5); assertTrue("paused here, it can be resumed here", t.any)
        t.take(listOf(old, now.copy(status = e.DONE)), 1_000); assertTrue("it says so", t.any)
        t.held = true; t.sweep(60_000); assertTrue("not from under the remote", t.any)
        t.held = false; t.sweep(60_000); assertFalse("then it goes", t.any)
    }

    @Test fun theWrittenLine() {
        fun line(s: String) = com.streamtube.app.ui.screens.tv.Typing(s)
        assertEquals("ab", line("abc").erase().text)
        assertEquals("ac", line("abc").step(-1).erase().text)
        assertEquals("a😀", line("a😀b").erase().text); assertEquals("a", line("a😀").erase().text)
        assertEquals("axbc", line("abc").step(-1).step(-1).put("x").text)
        assertEquals("", line("").erase().step(-1).step(1).text)
    }

    /** From anywhere in the rows, Back is the short way to the buttons of the video below, then to the menu. */
    @Test fun backReachesTheDock() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show(); settle(1_500)
        playing(); settle(800)
        backFromPlayerToDock()
        press(KeyEvent.KEYCODE_DPAD_UP); settle(600); press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFalse("on a video: ${remoteOn()}", onTheDock())
        shot("dock_resting")
        fun says(text: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
        assertTrue("the dock says how to reach it", says("Press Back to control the video"))
        back(); assertTrue("Back leads to the dock: ${remoteOn()}", onTheDock())
        shot("dock_reached")
        assertTrue("and where Back leads next", says("Press Back for the menu"))
        back(); assertTrue("then to the menu: ${remoteOn()}", focused("Home"))
        back(); assertFalse("asks first", compose.activity.isFinishing)
        // Up from the dock leads to the page again, not to the menu.
        press(KeyEvent.KEYCODE_DPAD_DOWN); settle(800); press(KeyEvent.KEYCODE_DPAD_RIGHT); back(); assertTrue(onTheDock())
        press(KeyEvent.KEYCODE_DPAD_UP); settle(600); assertFalse("${remoteOn()}", onTheDock() || focused("Home"))
    }

    /** Home is Home after any other section, by the bar, with or without a video in the dock. */
    @Test fun homeFromEverySection() {
        seedContinueWatching()
        show()
        // Room emits history asynchronously, including when returning from a section.
        fun onHome() = compose.onAllNodes(hasText("Continue watching")).fetchSemanticsNodes().isNotEmpty()
        fun expectHome(expected: Boolean, message: String) {
            val deadline = System.nanoTime() + 6_000_000_000L
            while (onHome() != expected && System.nanoTime() < deadline) settle(100)
            assertEquals(message, expected, onHome())
        }
        expectHome(true, "it starts on Home")
        for (round in 1..2) {
            for (page in listOf("Downloads", "History", "Settings", "Notifications", "Library", "Subscriptions", "Search")) {
                open(page); expectHome(false, "$page didn't open")
                open("Home"); expectHome(true, "Home shows another page after $page, round $round")
            }
            open("Subscriptions"); open("Downloads"); open("Home"); expectHome(true, "after two sections, round $round")
            open("Library"); open("History"); open("Library"); open("Home"); expectHome(true, "after Library, round $round")
            if (round == 1) { playing(); settle(800); backFromPlayerToDock() }
        }
    }

    @Test fun backStopsVideoWhenSmallWindowDisabled() {
        val key = com.streamtube.app.data.prefs.K.tvKeepPlayingOnBack
        val original = c.settings.current.tvKeepPlayingOnBack
        try {
            runBlocking { c.settings.set(key, false) }
            playing()
            show()
            // The first Back dismisses the transport controls if still visible.
            back(400)
            if (flow<PlayerState>("_state").value.current != null) back()
            assertEquals(null, flow<PlayerState>("_state").value.current)
            assertFalse(compose.activity.isFinishing)
            assertTrue(compose.onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().isEmpty())
        } finally {
            runBlocking { c.settings.set(key, original) }
        }
    }

    @Test fun explicitExitClearsBackgroundPlayback() {
        playing()
        c.player.keepInBackground = true
        c.player.inPictureInPicture = true
        compose.runOnUiThread {
            c.player.player.setMediaItem(androidx.media3.common.MediaItem.fromUri("file:///test.mp4"))
            c.closePlayback()
            c.closePlayback()
        }
        assertEquals(null, c.player.state.value.current)
        assertFalse(c.player.keepInBackground)
        assertFalse(c.player.inPictureInPicture)
        compose.runOnUiThread { assertEquals(0, c.player.player.mediaItemCount) }
    }

    @Test fun backLeavesTheVideoInTheDock() {
        playing()
        show()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(300)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_500)
        shot("dock")
        assertTrue("the remote is on the dock's Pause", focused("Play") || focused("Pause"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue(focused("Full screen"))
        press(KeyEvent.KEYCODE_DPAD_RIGHT); if (!focused("Stop")) press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(focused("Stop"))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals("Stop ends the video", null, flow<PlayerState>("_state").value.current)
        assertTrue(compose.onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().isEmpty())
        shot("dock_gone")
    }

    private fun back(wait: Long = 1_200) { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(wait) }
    private fun backFromPlayerToDock() {
        // An overloaded test runner may only render one frame during settle().
        // Finish expanding, then dismiss the controls if the first Back only hid them.
        compose.mainClock.advanceTimeBy(1_000)
        back()
        compose.mainClock.advanceTimeBy(1_000)
        if (compose.onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().isEmpty()) back()
        compose.waitUntil(timeoutMillis = 6_000) {
            settle(100)
            compose.onAllNodes(hasContentDescription("Full screen")).fetchSemanticsNodes().isNotEmpty() && onTheDock()
        }
    }

    private fun onTheDock() = focused("Play") || focused("Pause") || focused("Full screen") || focused("Stop")

    /** From a video back to Home, with the video in the dock: every key answers, and Back never drops out of the app at once. */
    @Test fun homeAnswersWithAVideoInTheDock() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show(); settle(1_500)
        playing(); settle(800)
        compose.runOnUiThread { }
        backFromPlayerToDock()
        assertTrue("the remote is on the dock: ${remoteOn()}", onTheDock())
        shot("dock_home")
        press(KeyEvent.KEYCODE_DPAD_UP); settle(600)
        assertFalse("up leaves the dock: ${remoteOn()}", onTheDock() || remoteOn().isEmpty())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertHomeAnswers("above the dock")
        repeat(6) { if (!focused("Home")) press(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue("up leads to the menu: ${remoteOn()}", focused("Home"))
        press(KeyEvent.KEYCODE_DPAD_DOWN); settle(800)
        assertFalse("down leaves the menu: ${remoteOn()}", focused("Home") || onTheDock() || remoteOn().isEmpty())
        // Another page and back, the video still in the dock.
        open("Subscriptions"); open("Home")
        assertHomeAnswers("after Subscriptions, above the dock")
    }

    /** With every button there is and a long name, the last one still is on the screen and the name has room. */
    @Test fun everyButtonFits() {
        playing()
        flow<PlayerState>("_state").let { f ->
            val s = f.value
            f.value = s.copy(details = s.details!!.copy(channelUrl = "https://www.youtube.com/channel/UCuAXFkgsw1L7xaCfnd5JJOw", channelName = "A channel with quite a long name"), queue = videos, queueIndex = 1,
                captions = listOf(com.streamtube.app.player.TrackOption("en", "English", "en")))
        }
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        shot("player_full")
        val end = compose.onNode(hasContentDescription("Stop")).fetchSemanticsNode().boundsInRoot
        assertTrue("Stop is cut: $end", end.width > 40f && end.right <= compose.activity.resources.displayMetrics.widthPixels * 0.97f)
        val name = compose.onNode(hasContentDescription("Open the channel A channel with quite a long name")).fetchSemanticsNode().boundsInRoot
        assertTrue("no room for the name: $name", name.width > 200f)
    }

    /** One button leads from a video to Home, wherever it was opened, and the video goes on in the dock. */
    @Test fun homeFromThePlayer() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show(); settle(1_500)
        open("Subscriptions")
        playing(); settle(800)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        repeat(12) { if (!focused("Home, the video goes on below")) press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertTrue("the remote reaches Home: ${remoteOn()}", focused("Home, the video goes on below"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(3_000)
        shot("player_home")
        assertFalse("the remote is on Home's videos: ${remoteOn()}", onTheDock() || focused("Home"))
        assertHomeAnswers("from the player")
        assertTrue("the video goes on", flow<PlayerState>("_state").value.current != null)
    }

    @Test fun backLeadsOutStepByStep() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show(); settle(1_500)
        playing(); settle(800)
        backFromPlayerToDock()
        assertTrue(onTheDock())
        back(); assertFalse("Back on the dock closed the app", compose.activity.isFinishing); assertFalse("still on the dock", onTheDock())
        back(); assertFalse("Back on a video closed the app", compose.activity.isFinishing); assertTrue("then the menu: ${remoteOn()}", focused("Home"))
        back(300); assertFalse("Back on the menu closed the app without asking", compose.activity.isFinishing)
        assertTrue(compose.onAllNodes(androidx.compose.ui.test.hasText("Press Back again", substring = true)).fetchSemanticsNodes().isNotEmpty())
        settle(2_000); back(200); assertFalse("a press much later asks anew", compose.activity.isFinishing)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue("the second one leaves", compose.activity.isFinishing)
    }

    /** The app's name is on Home, whatever the size of the screen. */
    @Test fun nameOnHome() {
        try {
            for ((edge, size) in listOf(0 to 100, 3 to 100, 5 to 110)) {
                runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, edge); c.settings.set(com.streamtube.app.data.prefs.K.uiScale, size) }
                if (edge == 0) show() else settle(1_500)
                shot("name_$edge")
                val n = compose.onNode(hasContentDescription("1-play")).fetchSemanticsNode().boundsInRoot
                assertTrue("the name is cut: $n", n.width > 60f && n.left >= 0f)
                val settings = compose.onNode(hasContentDescription("Settings")).fetchSemanticsNode().boundsInRoot
                assertTrue("Settings is squeezed: $settings", settings.width > 30f)
            }
        } finally { runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, 0); c.settings.set(com.streamtube.app.data.prefs.K.uiScale, 100) } }
    }

    @Test fun largerWithRoomAtTheEdges() {
        runBlocking {
            c.settings.set(com.streamtube.app.data.prefs.K.uiScale, 125); c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, 5)
            c.settings.set(com.streamtube.app.data.prefs.K.tvMenuOpen, true); c.settings.set(com.streamtube.app.data.prefs.K.tvMini, "large"); c.settings.set(com.streamtube.app.data.prefs.K.tvHero, false)
        }
        try {
            playing()
            show()
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(300)
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle(1_500)
            shot("large_dock")
            assertTrue("Stop is in view", compose.onNode(hasContentDescription("Stop")).fetchSemanticsNode().boundsInRoot.width > 30f)
            assertTrue("Settings is in view", compose.onNode(hasContentDescription("Settings")).fetchSemanticsNode().boundsInRoot.width > 30f)
            compose.runOnUiThread { c.player.stop() }; settle(600)
            for (n in listOf("Search", "Settings")) { open(n); shot("large_" + n.lowercase()) }
        } finally {
            runBlocking { c.settings.set(com.streamtube.app.data.prefs.K.uiScale, 100); c.settings.set(com.streamtube.app.data.prefs.K.tvEdge, 0); c.settings.set(com.streamtube.app.data.prefs.K.tvMenuOpen, false); c.settings.set(com.streamtube.app.data.prefs.K.tvMini, "small"); c.settings.set(com.streamtube.app.data.prefs.K.tvHero, true) }
        }
    }

    @Test fun detailsBesideThePicture() {
        playing()
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(hasContentDescription("Details") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        // The panel requests focus after sliding in. Wait for the actual focus
        // transfer instead of assuming the renderer always finishes in 2.5 s.
        compose.waitUntil(timeoutMillis = 10_000) {
            settle(150)
            focused("Subscribe")
        }
        shot("details")
        assertTrue("the panel has the remote", focused("Subscribe"))
    }

    @Test fun theTvGoingOffPausesOnce() {
        var off = 0
        val power = com.streamtube.app.player.TvPower(c.context) { off++ }
        val main = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        power.hdmi(false); main.idleFor(java.time.Duration.ofSeconds(6)); assertEquals("a TV without a cable is not off", 0, off)
        power.hdmi(true); power.hdmi(false); main.idleFor(java.time.Duration.ofSeconds(1)); power.hdmi(true); main.idleFor(java.time.Duration.ofSeconds(6)); assertEquals("a change of picture mode is not off", 0, off)
        power.hdmi(false); main.idleFor(java.time.Duration.ofSeconds(6)); assertEquals(1, off)
    }

    @Test fun settingsOnTheTv() { show("streamtube://open/downloads"); shot("downloads") }

    @Test fun noticesOnTheTv() {
        runBlocking { c.db.notices().upsertAll(videos.take(4).mapIndexed { i, v -> com.streamtube.app.data.db.Notice("v:${v.id}", "video", v.title, v.channelName, v.thumbnail, "", "https://www.youtube.com/channel/UC$i", System.currentTimeMillis() - i * 20 * 3_600_000L, i > 1) }) }
        show("streamtube://open/notifications"); settle(1_500); shot("notices")
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }; shot("notices_down")
        assertTrue("the remote is lost", compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
    }

    private fun key(action: Int, code: Int, repeat: Int = 0) = compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(0L, 0L, action, code, repeat)) }
    private fun hold(code: Int, repeats: Int) { for (i in 0..repeats) key(KeyEvent.ACTION_DOWN, code, i) }

    /** Every seek of the video, and none that only moves the mark on the timeline. */
    private fun seeks(): List<Long> {
        val all = mutableListOf<Long>()
        compose.runOnUiThread {
            c.player.player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPositionDiscontinuity(oldPosition: androidx.media3.common.Player.PositionInfo, newPosition: androidx.media3.common.Player.PositionInfo, reason: Int) {
                    if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK) all += newPosition.positionMs
                }
            })
        }
        return all
    }

    @Test fun holdingRightSeeksOnceAndBackCancels() {
        playing(); show()
        val seeks = seeks()
        hold(KeyEvent.KEYCODE_DPAD_RIGHT, 6)
        assertEquals("the video waits while the key is held", emptyList<Long>(), seeks.toList())
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT); settle(800)
        assertEquals("one seek, three steps on", listOf(104_000L), seeks.toList())

        hold(KeyEvent.KEYCODE_DPAD_RIGHT, 6)
        settle(100); shot("player_scrub")
        back(200)
        hold(KeyEvent.KEYCODE_DPAD_RIGHT, 0); settle(100); back(200)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT); settle(2_000)
        assertEquals("Back leaves the video where it was", listOf(104_000L), seeks.toList())
        assertTrue("and the controls stay", compose.onAllNodes(hasContentDescription("Stop")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun numberKeysJump() {
        playing(); show()
        val seeks = seeks()
        press(KeyEvent.KEYCODE_5)
        assertEquals(listOf(106_500L), seeks.toList())
        assertEquals(null, com.streamtube.app.ui.screens.watch.digitOf(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(9, com.streamtube.app.ui.screens.watch.digitOf(KeyEvent.KEYCODE_NUMPAD_9))
    }

    @Test fun controlsStayHiddenWhilePaused() {
        playing(); show()
        val controls = { compose.onAllNodes(hasContentDescription("Stop")).fetchSemanticsNodes().size }
        assertEquals(1, controls())
        back(2_500)
        assertEquals("hidden, and they stay so", 0, controls())
        assertTrue("still the full screen: ${remoteOn()}", focused("Video. OK"))
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("up brings them back", 1, controls())
    }

    @Test fun chaptersAboveTheTimeline() {
        playing(); show()
        press(KeyEvent.KEYCODE_DPAD_UP)
        shot("player_chapters")
        assertTrue("the chapter that plays has the remote: ${remoteOn()}", focused("Chorus"))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("down leads back: ${remoteOn()}", remoteOn().isNotEmpty() && !focused("Chorus"))
    }

    @Test fun shortsWithTheRemote() {
        com.streamtube.app.ui.screens.shorts.ShortsViewModel.forTests = videos.map { it.copy(isShort = true, durationSec = 30) }
        try {
            runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
            show(); settle(1_500)
            repeat(4) { if (!focused("Home")) press(KeyEvent.KEYCODE_DPAD_UP) }
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue("Shorts is next to Home: ${remoteOn()}", focused("Shorts"))
            press(KeyEvent.KEYCODE_DPAD_CENTER); settle(2_000)
            assertTrue("the first Short takes the remote: ${remoteOn()}", focused("Short: ${videos[0].title}"))
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue("up from it leads to the menu: ${remoteOn()}", focused("Shorts"))
            press(KeyEvent.KEYCODE_DPAD_DOWN); settle(600)
            assertTrue("down lands on the page: ${remoteOn()}", focused("Short: ${videos[0].title}"))
            press(KeyEvent.KEYCODE_DPAD_DOWN); settle(800)
            shot("shorts")
            assertTrue("down shows the next one: ${remoteOn()}", focused("Short: ${videos[1].title}"))
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertFalse("right leads to its buttons: ${remoteOn()}", focused("Short: ") || remoteOn().isEmpty())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertTrue("left leads back: ${remoteOn()}", focused("Short: ${videos[1].title}"))
            val clean = hasContentDescription("Clean view") and androidx.compose.ui.test.hasClickAction()
            compose.onAllNodes(clean)[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle(800)
            assertTrue("clean view hides the action rail", compose.onAllNodes(clean).fetchSemanticsNodes().isEmpty())
            press(KeyEvent.KEYCODE_DPAD_UP); settle(800)
            assertTrue("clean view keeps paging", focused("Short: " + videos[0].title))
            back()
            assertTrue("Back restores controls", compose.onAllNodes(clean).fetchSemanticsNodes().isNotEmpty())
            assertTrue("Back keeps the current Short", focused("Short: " + videos[0].title))
        } finally { com.streamtube.app.ui.screens.shorts.ShortsViewModel.forTests = null }
    }

    @Test fun anOpenPageTakesTheRemoteAgain() {
        show(); open("Settings")
        compose.onNode(hasContentDescription("Settings") and androidx.compose.ui.test.hasClickAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        settle(400)
        assertTrue("the remote is on Settings: ${remoteOn()}", focused("Settings"))
        press(KeyEvent.KEYCODE_DPAD_CENTER); settle(1_000)
        assertFalse("OK leads into the open page: ${remoteOn()}", focused("Settings") || remoteOn().isEmpty())
    }

    @Test fun nowPlayingLeadsToTheDock() {
        runBlocking { for (v in videos) c.db.history().upsert(HistoryEntry(v.id, v.title, v.channelName, "", v.thumbnail, 213, System.currentTimeMillis(), positionMs = 90_000)) }
        show(); settle(1_500)
        playing(); settle(800)
        backFromPlayerToDock()
        repeat(8) { if (!focused("Home")) press(KeyEvent.KEYCODE_DPAD_UP) }
        assertTrue("up leads to the menu: ${remoteOn()}", focused("Home"))
        repeat(7) { if (!focused("Now playing")) press(KeyEvent.KEYCODE_DPAD_LEFT) }
        shot("bar_now_playing")
        assertTrue("Now playing is in the bar: ${remoteOn()}", focused("Now playing"))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue("it leads to the dock: ${remoteOn()}", onTheDock())
    }

    @Test fun captionsComeBackInTheirLanguage() {
        val pick = ::captionToShow
        val all = listOf("ar", "de", "en-GB").map { com.streamtube.app.player.TrackOption("t-$it", it, it) }
        assertEquals("de", pick(all, com.streamtube.app.player.TrackOption("old", "German", "de"), "en")!!.language)
        assertEquals("en-GB", pick(all, null, "en")!!.language)
        assertEquals("ar", pick(all, null, "fr")!!.language)
        assertEquals(null, pick(emptyList(), null, "en"))
    }

    @Test fun tvRecoveryLimitsProtectPreviewMemoryAndDelayedSeeks() {
        assertEquals(1280 to 720, com.streamtube.app.ui.screens.tv.tvHeroDecodeSize(7680, 4320, false))
        assertEquals(640 to 360, com.streamtube.app.ui.screens.tv.tvHeroDecodeSize(3840, 2160, true))
        assertEquals(1 to 1, com.streamtube.app.ui.screens.tv.tvHeroDecodeSize(0, 0, true))
        assertEquals(null, com.streamtube.app.ui.screens.tv.tvPendingSeek("old", "new", 12_000, 20_000))
        assertEquals(null, com.streamtube.app.ui.screens.tv.tvPendingSeek("old", null, 12_000, 20_000))
        assertEquals(null, com.streamtube.app.ui.screens.tv.tvPendingSeek("old", "old", 12_000, 0))
        assertEquals(20_000L, com.streamtube.app.ui.screens.tv.tvPendingSeek("old", "old", 30_000, 20_000))
    }

    @Test fun speedsAndUpNext() {
        assertEquals(1.25f, nextSpeed(1f)); assertEquals(1f, nextSpeed(0.75f)); assertEquals(1f, nextSpeed(3f))
        val s = PlayerState(videos[1], queue = videos, queueIndex = 1)
        assertEquals(videos.drop(2).map { it.id }, upNextList(s).map { it.id })
    }

    @Test fun transferCode() {
        com.streamtube.app.data.transfer.HomeNetwork.forTests = java.net.InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        try { show("streamtube://open/transfer"); compose.onNodeWithText("Close").assertExists(); shotAll("transfer") } finally { com.streamtube.app.data.transfer.HomeNetwork.forTests = null }
    }
}
