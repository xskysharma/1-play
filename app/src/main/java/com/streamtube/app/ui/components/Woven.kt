package com.streamtube.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.streamtube.app.ui.icons.AppIcons
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import com.streamtube.app.R

/** The icon of each settings page. The names are keys; [WovenIcon] draws them flat. */
object Woven {
    @DrawableRes
    fun settings(key: String): Int = when (key) {
        "tv" -> R.drawable.woven_window
        "general" -> R.drawable.woven_general
        "content" -> R.drawable.woven_content
        "player" -> R.drawable.woven_player
        "window" -> R.drawable.woven_window
        "gestures" -> R.drawable.woven_gestures
        "captions" -> R.drawable.woven_captions
        "shorts" -> R.drawable.woven_shorts
        "sponsorblock" -> R.drawable.woven_sponsorblock
        "ryd" -> R.drawable.woven_ryd
        "dearrow" -> R.drawable.woven_dearrow
        "downloads" -> R.drawable.woven_downloads
        "engine" -> R.drawable.woven_engine
        "bells" -> R.drawable.woven_bells
        "privacy" -> R.drawable.woven_privacy
        "backup" -> R.drawable.woven_backup
        "network" -> R.drawable.woven_network
        else -> R.drawable.woven_about
    }
}

/** The app's own badge, read once and kept. */
internal object WovenPictures {
    private val kept = java.util.concurrent.ConcurrentHashMap<Int, ImageBitmap>()

    fun get(resources: android.content.res.Resources, id: Int): ImageBitmap = kept[id] ?: ImageBitmap.imageResource(resources, id).also { kept[id] = it }

}

@Composable
internal fun wovenPicture(@DrawableRes icon: Int): ImageBitmap {
    val resources = LocalResources.current
    return remember(icon) { WovenPictures.get(resources, icon) }
}

/** What a flat tile shows: one colour and one white mark. */
private class Mark(val tile: Long, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private fun markOf(@DrawableRes id: Int): Mark? = when (id) {
    R.drawable.woven_home -> Mark(0xFFE5304B, Icons.Rounded.Home)
    R.drawable.woven_search -> Mark(0xFF5B6475, AppIcons.SearchBold)
    R.drawable.woven_shorts -> Mark(0xFFE0394F, Icons.Rounded.Bolt)
    R.drawable.woven_subscriptions -> Mark(0xFFD63A5E, Icons.Rounded.Subscriptions)
    R.drawable.woven_library -> Mark(0xFF6A5BD8, Icons.Rounded.VideoLibrary)
    R.drawable.woven_history -> Mark(0xFF3B77D8, Icons.Rounded.History)
    R.drawable.woven_downloads -> Mark(0xFF1F8A5B, AppIcons.Download)
    R.drawable.woven_offline -> Mark(0xFF5B6475, Icons.Rounded.CloudOff)
    R.drawable.woven_settings -> Mark(0xFF5B6475, Icons.Rounded.Settings)
    R.drawable.woven_about -> Mark(0xFF3B77D8, Icons.Rounded.Info)
    R.drawable.woven_account -> Mark(0xFF3B77D8, Icons.Rounded.Person)
    R.drawable.woven_backup -> Mark(0xFF16808C, Icons.Rounded.SwapHoriz)
    R.drawable.woven_bells -> Mark(0xFFC2571A, Icons.Rounded.Notifications)
    R.drawable.woven_captions -> Mark(0xFF5B6475, Icons.Rounded.ClosedCaption)
    R.drawable.woven_content -> Mark(0xFF6A5BD8, Icons.Rounded.Tune)
    R.drawable.woven_dearrow -> Mark(0xFF3B77D8, Icons.Rounded.Title)
    R.drawable.woven_engine -> Mark(0xFF5B6475, Icons.Rounded.Memory)
    R.drawable.woven_fashion -> Mark(0xFFB6409A, Icons.Rounded.Checkroom)
    R.drawable.woven_favorites -> Mark(0xFFC2571A, Icons.Rounded.Star)
    R.drawable.woven_gaming -> Mark(0xFF6A5BD8, Icons.Rounded.SportsEsports)
    R.drawable.woven_general -> Mark(0xFF5B6475, Icons.Rounded.Palette)
    R.drawable.woven_gestures -> Mark(0xFF16808C, Icons.Rounded.TouchApp)
    R.drawable.woven_later -> Mark(0xFF16808C, Icons.Rounded.WatchLater)
    R.drawable.woven_learning -> Mark(0xFF1F8A5B, Icons.Rounded.School)
    R.drawable.woven_liked -> Mark(0xFFD63A5E, Icons.Rounded.Favorite)
    R.drawable.woven_listen -> Mark(0xFFB6409A, Icons.Rounded.Headphones)
    R.drawable.woven_live -> Mark(0xFFE5304B, Icons.Rounded.Sensors)
    R.drawable.woven_movies -> Mark(0xFF3B77D8, Icons.Rounded.Movie)
    R.drawable.woven_music -> Mark(0xFFB6409A, Icons.Rounded.MusicNote)
    R.drawable.woven_network -> Mark(0xFF3B77D8, Icons.Rounded.Wifi)
    R.drawable.woven_news -> Mark(0xFF5B6475, Icons.Rounded.Newspaper)
    R.drawable.woven_player -> Mark(0xFFE5304B, Icons.Rounded.PlayArrow)
    R.drawable.woven_playlists -> Mark(0xFF6A5BD8, Icons.Rounded.QueueMusic)
    R.drawable.woven_podcasts -> Mark(0xFF8A4FD0, Icons.Rounded.Podcasts)
    R.drawable.woven_privacy -> Mark(0xFF4A5164, Icons.Rounded.VisibilityOff)
    R.drawable.woven_ryd -> Mark(0xFF16808C, Icons.Rounded.ThumbDown)
    R.drawable.woven_sponsorblock -> Mark(0xFF1F8A5B, Icons.Rounded.FastForward)
    R.drawable.woven_sports -> Mark(0xFFC2571A, Icons.Rounded.SportsSoccer)
    R.drawable.woven_trending -> Mark(0xFFC2571A, Icons.Rounded.Explore)
    R.drawable.woven_voice -> Mark(0xFF5B6475, Icons.Rounded.Mic)
    R.drawable.woven_window -> Mark(0xFF3B77D8, Icons.Rounded.Tv)
    else -> null
}

/** One flat icon: a plain coloured tile with a white mark, the same on every theme. The app's own badge keeps its picture. */
@Composable
fun WovenIcon(@DrawableRes icon: Int, size: Dp, modifier: Modifier = Modifier, desc: String? = null) {
    val mark = remember(icon) { markOf(icon) }
    if (mark == null) { Image(wovenPicture(icon), desc, modifier.size(size), filterQuality = FilterQuality.High); return }
    Box(modifier.size(size).clip(RoundedCornerShape(28)).background(Color(mark.tile)), contentAlignment = Alignment.Center) {
        Icon(mark.icon, desc, Modifier.size(size * 0.56f), tint = Color.White)
    }
}