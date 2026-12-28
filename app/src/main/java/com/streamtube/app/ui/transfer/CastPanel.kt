package com.streamtube.app.ui.transfer

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.data.transfer.CastLink
import com.streamtube.app.data.transfer.HomeNetwork
import com.streamtube.app.player.PlayerManager
import com.streamtube.app.ui.LocalActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CastPanel(manager: PlayerManager, id: String, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var target by remember(id) { mutableStateOf<CastLink?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Connect both devices to the same trusted Wi-Fi. On 1-play for TV, open Settings → TV screen → Receive a video. On desktop, open General → Cast over LAN → Start.")
        val to = target
        if (to == null) {
            Looking(scans = true, casting = true) { text ->
                val parsed = CastLink.parse(text)
                if (parsed != null) target = parsed
                parsed != null
            }
        } else {
            Text("Send the video link and playback position to ${to.address.hostAddress}?", Modifier.padding(vertical = 12.dp))
            if (error) Text("Couldn’t reach the receiver. Check Wi-Fi and scan its current code.")
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val p = manager.progress.value
                    try {
                        to.send(id, if (p.live) 0 else p.positionMs.coerceAtLeast(0) / 1000)
                        if (manager.state.value.current?.id == id) manager.player.pause()
                        actions.toast("Video sent")
                        onDismiss()
                    } catch (_: java.io.IOException) {
                        error = true
                    } finally { busy = false }
                }
            }) { Text(if (busy) "Sending…" else "Send video") }
            TextButton(enabled = !busy, onClick = { target = null; error = false }) { Text("Scan again") }
        }
    }
}

@Composable
internal fun ReceiveVideo() {
    var open by remember { mutableStateOf(false) }
    val actions = LocalActions.current
    val context = LocalContext.current
    com.streamtube.app.ui.screens.settings.BaseRow("Receive a video", "Scan a one-time QR code from the 1-play Android player", onClick = { open = true })
    if (!open) return
    var code by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("Connecting…") }
    LaunchedEffect(Unit) {
        try {
            val address = withContext(Dispatchers.IO) { HomeNetwork.address(context) }
            if (address == null) { message = "Connect to a private Wi-Fi or Ethernet network."; return@LaunchedEffect }
            val video = CastLink.receive(address) { code = it }
            open = false
            actions.playVideo(VideoItem(video.id, ""), startMs = video.seconds * 1000)
        } catch (_: java.io.IOException) {
            code = null
            message = "Session closed. Open Receive a video again for a new code."
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Receive a video") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val link = code
                if (link == null) Text(message) else {
                    QrCode(link, Modifier.size(200.dp), label = "Cast pairing code")
                    Text("On trusted Wi-Fi, open Cast in the phone player and scan within two minutes. Keep this code private.")
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}
