package com.streamtube.app

import android.content.Context
import com.streamtube.app.data.FeedRepository
import com.streamtube.app.data.LibraryRepository
import com.streamtube.app.data.YouTubeRepository
import com.streamtube.app.data.db.AppDatabase
import com.streamtube.app.data.net.NetworkOptions
import com.streamtube.app.data.prefs.K
import com.streamtube.app.data.prefs.SettingsRepository
import com.streamtube.app.data.services.DeArrow
import com.streamtube.app.data.services.ReturnYouTubeDislike
import com.streamtube.app.data.services.SponsorBlock
import com.streamtube.app.download.DownloadRepository
import com.streamtube.app.player.PlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Hand-wired dependencies shared by the whole app. */
class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appliedLocale = kotlinx.coroutines.flow.MutableStateFlow<Triple<String, String, Boolean>?>(null)
    val contentLocale: kotlinx.coroutines.flow.StateFlow<Triple<String, String, Boolean>?> = appliedLocale
    val settings = SettingsRepository(context, scope)
    val db = AppDatabase.build(context)
    val youtube = YouTubeRepository()
    val account = com.streamtube.app.data.account.AccountRepository(secureStore(context))
    val library = LibraryRepository(db, settings)
    val feed = FeedRepository(db, youtube, scope)
    val sponsorBlock = SponsorBlock()
    val dislikes = ReturnYouTubeDislike()
    val deArrow = DeArrow()
    val watchReporter = com.streamtube.app.data.account.WatchReporter(account, settings, scope)
    val player by lazy { PlayerManager(context, scope, youtube, library, settings, sponsorBlock, watchReporter, ytdlp).also { NowPlayingWidget.follow(context, scope, it.state) } }
    val floating by lazy { com.streamtube.app.player.FloatingWindow(this) }
    /** Explicit exit only. Home, screen lock and rotation retain the chosen playback policy. */
    fun closePlayback() {
        player.keepInBackground = false
        player.inPictureInPicture = false
        player.stop()
        floating.hide()
    }

    val downloads = DownloadRepository(context, db, settings)
    val engagement = com.streamtube.app.data.Engagement(this)
    val accountSync = com.streamtube.app.data.account.AccountSync(account, library)
    val ytdlp = com.streamtube.app.data.ytdlp.YtDlp(context, settings, account)
    val translator = com.streamtube.app.data.captions.CaptionTranslator(scope)
    val notices = com.streamtube.app.data.notices.Notices(context, db, settings)
    val updater = com.streamtube.app.data.update.AppUpdater(context, scope, settings, notices)
    val proxyLogin = com.streamtube.app.data.net.ProxyLogin(secureStore(context, "proxy"))
    val bells = com.streamtube.app.data.bells.Bells(context, db, youtube, settings, notices)

    init {
        // Before anything is requested, so that nothing goes around a proxy at start.
        NetworkOptions.use(settings.current)
        applyAutomaticLocale()
        proxyLogin
        com.streamtube.app.player.MediaCache.init(context, settings.current.mediaCacheMb)
        // The other pages' icons are read once the first page is up and still.
        scope.launch(Dispatchers.Default) { settled(); com.streamtube.app.ui.components.WovenPictures.warm(context.resources) }
        scope.launch {
            settings.settings.map { it.appVolume }.distinctUntilChanged().collect {
                player.player.volume = it / 100f
            }
        }
        scope.launch { settings.settings.map { Triple(it.skipSilence, it.volumeBoost, it.equaliser) }.distinctUntilChanged().collect { player.applySound() } }
        scope.launch { settled(); settings.settings.map { listOf(it.noticeEvery, it.checkUpdates, it.noticeUpdates, it.updateFetch) }.distinctUntilChanged().collect { runCatching { bells.schedule() } } }
        scope.launch { settled(); settings.settings.map { it.autoBackupDays }.distinctUntilChanged().collect { com.streamtube.app.data.backup.AutoBackup.schedule(context, it) } }
        com.streamtube.app.player.TvWatchNext.follow(this)
        scope.launch { settled(); downloads.pump() }
        bells.found = { fresh -> settings.current.let { s -> if (s.dlNewUploads) downloads.enqueueAll(fresh.filter { !it.isLive }, com.streamtube.app.data.ytdlp.DownloadPlan.usual(s)) } }
        scope.launch {
            settled()
            kotlinx.coroutines.flow.combine(db.subscriptions().all().map { l -> l.mapTo(HashSet()) { it.channelUrl } }, settings.settings.map { it.noticeAll }) { subs, all -> subs to all }
                .distinctUntilChanged().collect { runCatching { bells.adopt() } }
        }
        // A new version is offered each time the app is opened, once its first screen is up.
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStart(owner: androidx.lifecycle.LifecycleOwner) { applyAutomaticLocale(); scope.launch { kotlinx.coroutines.delay(1_200); updater.opened() }; looking?.cancel(); looking = scope.launch { kotlinx.coroutines.delay(1_500); bells.watch() } }
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { looking?.cancel(); looking = null }
            private var looking: kotlinx.coroutines.Job? = null
        })
        // Keeps yt-dlp current, well after start-up so it never slows the first screen.
        scope.launch { kotlinx.coroutines.delay(20_000); if (settings.current.ytdlpFallback) runCatching { ytdlp.updateIfStale() } }
        scope.launch { settings.settings.collect(NetworkOptions::use) }
        // What a network does to names holds for that network only.
        runCatching {
            context.getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                private var online: android.net.Network? = null

                override fun onAvailable(network: android.net.Network) = com.streamtube.app.data.net.Http.dns.reset()

                override fun onLost(network: android.net.Network) {
                    if (online == network) online = null
                }

                override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                    if (!caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        if (online == network) online = null
                        return
                    }
                    if (online == network) return
                    online = network
                    scope.launch {
                        kotlinx.coroutines.delay(1500)
                        applyAutomaticLocale()
                        if (androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                            updater.reconnected()
                        }
                    }
                }
            })
        }
        scope.launch {
            settings.settings.map { it.restrictedMode }.distinctUntilChanged().collect { applyAutomaticLocale() }
        }
        // Android notifies us about system locale changes; existing saved preferences
        // remain intact, but no longer override the automatically chosen content locale.
        context.registerComponentCallbacks(object : android.content.ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
                scope.launch { applyAutomaticLocale() }
            }
            override fun onLowMemory() {}
        })
        // Mobile-network country can change without a connectivity callback.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(30_000)
                if (androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
                        .isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) applyAutomaticLocale()
            }
        }
        scope.launch {
            settings.settings.map { listOf(it.preferredCodec, it.forceOriginalAudio, it.captionsByDefault, it.captionLanguage) }
                .distinctUntilChanged().collect { player.applyTrackPreferences() }
        }
        // Signing in (either way) brings the account's subscriptions and history in; so does each start.
        scope.launch {
            var wasSignedIn: Boolean? = null
            account.account.map { it != null }.distinctUntilChanged().collect { signedIn ->
                if (signedIn && wasSignedIn != null && wasSignedIn == false) accountSync.sync()
                else if (signedIn && wasSignedIn == null) accountSync.syncIfStale()
                wasSignedIn = signedIn
            }
        }
        scope.launch {
            if (settings.current.sbUserId.isBlank()) settings.set(K.sbUserId, SponsorBlock.newUserId())
        }
    }

    private fun applyAutomaticLocale() {
        val (language, region) = com.streamtube.app.data.innertube.AutomaticContentLocale.from(context)
        val restricted = settings.current.restrictedMode
        val effective = Triple(language, region, restricted)
        if (appliedLocale.value == effective) return
        val wasRestricted = com.streamtube.app.data.innertube.InnerTube.restricted
        youtube.setLocale(language, region, restricted)
        if (appliedLocale.value != null && !wasRestricted && restricted && player.state.value.current != null) player.stop()
        appliedLocale.value = effective
    }

}

/** Work that can wait gives the first screen the processor to itself. */
private suspend fun settled() = kotlinx.coroutines.delay(2_500)

/** The Keystore-backed store, or memory where there is no Keystore (unit tests). */
private fun secureStore(context: Context, name: String = "account"): com.streamtube.app.data.account.SecureStore =
    runCatching { java.security.KeyStore.getInstance("AndroidKeyStore"); com.streamtube.app.data.account.KeystoreSecureStore(context, name) }
        .getOrElse { com.streamtube.app.data.account.MemorySecureStore() }
