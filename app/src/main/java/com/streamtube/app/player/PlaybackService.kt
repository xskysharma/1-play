package com.streamtube.app.player

import android.app.PendingIntent
import android.content.Intent
import com.streamtube.app.ui.isTelevision
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.common.MediaItem
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import com.streamtube.app.MainActivity
import com.streamtube.app.StreamTubeApp

/**
 * Publishes the shared player as a media session: notification controls, lock screen,
 * Bluetooth buttons and Android Auto browsing, and background playback.
 */
class PlaybackService : MediaLibraryService() {
    private val serviceScope = MainScope()
    private var session: MediaLibrarySession? = null

    // PiP can outlive the activity. TV standby belongs to the playback session.
    private var standby: android.content.BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        val manager = (application as StreamTubeApp).container.player
        val forwarding = QueuePlayer(manager.player, manager)
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val library = CarLibrary((application as StreamTubeApp).container, serviceScope, !isTelevision())
        session = MediaLibrarySession.Builder(this, forwarding, library).setSessionActivity(open).build()
        if (isTelevision()) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: android.content.Context, intent: Intent) {
                    if (intent.action != Intent.ACTION_SCREEN_OFF) return
                    manager.keepInBackground = false
                    manager.leave()
                    (application as StreamTubeApp).container.floating.hide()
                }
            }
            androidx.core.content.ContextCompat.registerReceiver(
                this, receiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
            )
            standby = receiver
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the task away is an explicit close, even during buffering or autoplay.
        (application as StreamTubeApp).container.closePlayback()
        stopSelf()
    }

    override fun onDestroy() {
        standby?.let { unregisterReceiver(it) }
        standby = null
        serviceScope.cancel()
        session?.run { release() }
        session = null
        super.onDestroy()
    }
}

/** Routes next / previous from the notification to the app's own queue. */
private class QueuePlayer(player: Player, private val manager: PlayerManager) : ForwardingPlayer(player) {
    private fun carItem(items: List<MediaItem>): Boolean {
        val queue = items.singleOrNull()?.localConfiguration?.tag as? CarQueue ?: return false
        manager.playFromCar(queue)
        return true
    }

    override fun setMediaItems(mediaItems: List<MediaItem>) {
        if (!carItem(mediaItems)) super.setMediaItems(mediaItems)
    }

    override fun setMediaItem(mediaItem: MediaItem) {
        if (!carItem(listOf(mediaItem))) super.setMediaItem(mediaItem)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
        if (!carItem(mediaItems)) super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
        if (!carItem(mediaItems)) super.setMediaItems(mediaItems, resetPosition)
    }

    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
        .add(Player.COMMAND_SEEK_TO_NEXT).add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        .add(Player.COMMAND_SEEK_TO_PREVIOUS).add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        .build()

    override fun isCommandAvailable(command: Int): Boolean = when (command) {
        Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
        else -> super.isCommandAvailable(command)
    }

    override fun hasNextMediaItem() = manager.state.value.hasNext
    override fun hasPreviousMediaItem() = manager.state.value.hasPrevious
    override fun seekToNext() = manager.next()
    override fun seekToNextMediaItem() = manager.next()
    override fun seekToPrevious() = manager.previous()
    override fun seekToPreviousMediaItem() = manager.previous()
}
