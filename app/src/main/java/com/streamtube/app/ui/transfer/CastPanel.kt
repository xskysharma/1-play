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
import com.streamtube.app.data.transfer.GoogleCast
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
        GoogleCastDevices(manager, id)
        HorizontalDivider(Modifier.padding(vertical = 14.dp))
        Text("1-play on another device", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
        Text("Connect both devices to the same trusted Wi-Fi. On 1-play for TV, open Settings → TV screen → Receive a video. On desktop, open General → Cast over LAN → Start.",
            Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** Chromecasts and TVs with Google Cast on this Wi-Fi, and a small remote control for the one in use. */
@Composable
private fun GoogleCastDevices(manager: PlayerManager, id: String) {
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by GoogleCast.session.collectAsState()
    val devices by remember(context) { GoogleCast.devices(context) }.collectAsState(emptyList())
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun ask(name: String, what: suspend () -> Unit) {
        if (busy != null) return
        busy = name; error = null
        scope.launch {
            try { what() } catch (e: java.io.IOException) { error = "That didn’t work: ${e.message ?: "no answer from the device"}. Check that both are on the same Wi-Fi." } finally { busy = null }
        }
    }
    Text("Chromecast and Google TV", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleSmall)
    session?.let { on ->
        Text("Playing on ${on.device}", Modifier.fillMaxWidth().padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = busy == null, onClick = { ask("play") { GoogleCast.resume(!on.playing) } }) { Text(if (on.playing) "Pause" else "Play") }
            OutlinedButton(enabled = busy == null, onClick = { ask("stop") { GoogleCast.stop() } }) { Text("Stop") }
        }
    }
    if (devices.isEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text("Looking for devices on this Wi-Fi…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    for (device in devices) TextButton(
        enabled = busy == null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        onClick = {
            ask(device.id) {
                val p = manager.progress.value
                GoogleCast.play(context.applicationContext, device, id, if (p.live) 0 else p.positionMs.coerceAtLeast(0) / 1000)
                if (manager.state.value.current?.id == id) manager.player.pause()
                actions.toast("Playing on ${device.name}")
            }
        },
    ) { Text(if (busy == device.id) "Connecting to ${device.name}…" else device.name, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge) }
    error?.let { Text(it, Modifier.fillMaxWidth().padding(vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    Text("The TV plays the video in its own YouTube app, so its adverts and account settings apply there.", Modifier.fillMaxWidth().padding(top = 4.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
