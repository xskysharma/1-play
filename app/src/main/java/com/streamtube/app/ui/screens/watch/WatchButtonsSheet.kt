package com.streamtube.app.ui.screens.watch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.streamtube.app.data.prefs.WatchButton
import com.streamtube.app.ui.LocalContainer
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.GlassSheet
import kotlinx.coroutines.launch

/** Shows, hides and reorders the buttons under a video. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchButtonsSheet(onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val settings = LocalSettings.current
    val order = WatchButton.order(settings.watchButtonOrder)
    GlassSheet(onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Edit buttons", Modifier.padding(horizontal = 22.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        Text(
            "Choose the buttons under a video and the order they come in. Some only appear when they apply, such as Lyrics on music.",
            Modifier.padding(horizontal = 22.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 10.dp)) {
            order.forEachIndexed { i, button ->
                val shown = button.key !in settings.hiddenWatchButtons
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).toggleable(shown, role = Role.Switch) { on -> container.scope.launch { container.settings.showWatchButton(button, on) } }
                            .heightIn(min = 54.dp).padding(start = 12.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(button.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(shown, onCheckedChange = null)
                    }
                    IconButton(onClick = { container.scope.launch { container.settings.moveWatchButton(button, -1) } }, enabled = i > 0) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Move ${button.title} earlier", Modifier.size(26.dp))
                    }
                    IconButton(onClick = { container.scope.launch { container.settings.moveWatchButton(button, 1) } }, enabled = i < order.lastIndex) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Move ${button.title} later", Modifier.size(26.dp))
                    }
                }
            }
            TextButton(onClick = { container.scope.launch { container.settings.resetWatchButtons() } }, Modifier.padding(vertical = 4.dp)) { Text("Restore the usual buttons") }
        }
    }
}
