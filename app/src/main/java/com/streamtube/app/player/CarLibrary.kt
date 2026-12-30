package com.streamtube.app.player

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.streamtube.app.AppContainer
import com.streamtube.app.data.db.AppDatabase
import com.streamtube.app.data.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future

internal class CarQueue(val videos: List<VideoItem>, val selected: VideoItem, val title: String)

internal fun <T> carPage(items: List<T>, page: Int, size: Int): List<T> {
    if (page < 0 || size <= 0) return emptyList()
    val first = page.toLong() * size
    if (first >= items.size) return emptyList()
    return items.subList(first.toInt(), minOf(first + size, items.size.toLong()).toInt())
}

/** Car hosts browse local metadata. URLs and playback permissions are resolved
 * only by PlayerManager, just like starting the same item on the phone. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class CarLibrary(
    private val app: AppContainer, private val serviceScope: CoroutineScope, private val phone: Boolean,
) : MediaLibrarySession.Callback {
    private val folders = linkedMapOf("continue" to "Continue listening", "saved" to "Watch later")
    private fun car(session: MediaSession, who: MediaSession.ControllerInfo): Boolean {
        if (!phone) return false
        if (!session.isAutoCompanionController(who)) return who.isTrusted && session.isAutomotiveController(who)
        // Media3 identifies the phone projection host by its package name.
        // Require platform trust or a matching Google Play services signer as well.
        if (who.isTrusted) return true
        val pm = app.context.packageManager
        return pm.getPackagesForUid(who.uid)?.contains(who.packageName) == true &&
            pm.checkSignatures(who.packageName, "com.google.android.gms") == android.content.pm.PackageManager.SIGNATURE_MATCH
    }

    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
        if (controller.isTrusted || controller.uid == android.os.Process.myUid() || car(session, controller) ||
            (android.os.Build.VERSION.SDK_INT < 28 && controller.packageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME)
        ) super.onConnect(session, controller) else MediaSession.ConnectionResult.reject()

    private fun folder(id: String, title: String) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()
    ).build()

    private fun track(parent: String, video: VideoItem) = MediaItem.Builder().setMediaId("$parent:${video.id}")
        .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).setArtist(video.channelName)
            .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()).build()

    private suspend fun videos(parent: String): List<VideoItem> {
        if (app.settings.current.incognito) return emptyList()
        return when (parent) {
            "continue" -> app.library.unfinished.first()
            "saved" -> app.library.playlistVideos(AppDatabase.WATCH_LATER).first().map { it.toVideo() }
            else -> emptyList()
        }.filterNot { it.isShort }.take(80)
    }

    override fun onGetLibraryRoot(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?) =
        Futures.immediateFuture(if (car(session, browser)) LibraryResult.ofItem(folder("root", "1-play"), params)
            else LibraryResult.ofError<MediaItem>(SessionError.ERROR_PERMISSION_DENIED))

    override fun onGetChildren(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
        page: Int, pageSize: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
        serviceScope.future {
            if (!car(session, browser)) return@future LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            val items = when (parentId) {
                "root" -> folders.map { folder(it.key, it.value) }
                in folders -> videos(parentId).map { track(parentId, it) }
                else -> return@future LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            }
            LibraryResult.ofItemList(carPage(items, page, pageSize), params)
        }

    override fun onGetItem(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String):
        ListenableFuture<LibraryResult<MediaItem>> = serviceScope.future {
        if (!car(session, browser)) return@future LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
        val parent = mediaId.substringBefore(':')
        val item = when (mediaId) {
            "root" -> folder("root", "1-play")
            in folders -> folder(mediaId, folders.getValue(mediaId))
            else -> videos(parent).firstOrNull { "$parent:${it.id}" == mediaId }?.let { track(parent, it) }
        }
        if (item == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(item, null)
    }

    override fun onSetMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>,
        startIndex: Int, startPositionMs: Long): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
        serviceScope.future {
            require(car(session, controller))
            val id = mediaItems.single().mediaId
            val parent = id.substringBefore(':')
            val queue = videos(parent)
            val selected = queue.first { "$parent:${it.id}" == id }
            // Only this service can build the local tag. Never pass a remote URI to ExoPlayer.
            val item = track(parent, selected).buildUpon().setUri("oneplay-car://selected")
                .setTag(CarQueue(queue, selected, folders.getValue(parent))).build()
            MediaSession.MediaItemsWithStartPosition(listOf(item), 0, C.TIME_UNSET)
        }
}
