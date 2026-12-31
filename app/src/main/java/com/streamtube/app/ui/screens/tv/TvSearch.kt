package com.streamtube.app.ui.screens.tv

import com.streamtube.app.ui.components.relief
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.streamtube.app.R
import com.streamtube.app.data.SearchFilter
import com.streamtube.app.data.model.ChannelItem
import com.streamtube.app.data.model.PlaylistItem
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.ErrorState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import com.streamtube.app.ui.components.OnNearEnd
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.screens.search.SearchViewModel
import kotlinx.coroutines.delay

/** The TV's Search: a keyboard under the remote with suggestions beside it, then the results across the whole page. */
@Composable
fun TvSearchScreen(vm: SearchViewModel, initial: String?) {
    val actions = LocalActions.current
    val s = LocalSettings.current
    var line by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.listSaver<Typing, Any>({ listOf(it.text, it.at) }, { Typing(it[0] as String, it[1] as Int) })) { mutableStateOf(Typing(initial.orEmpty())) }
    val text = line.text
    val submitted by vm.submitted.collectAsState()
    var typing by rememberSaveable { mutableStateOf(initial.isNullOrBlank()) }
    var system by remember { mutableStateOf(false) }
    var edits by remember { mutableStateOf(0) }
    val keys = remember { FocusRequester() }
    val results = remember { FocusRequester() }
    /** The whole keyboard, which gives the remote back to the key it was on, and the list beside it. */
    val board = remember { FocusRequester() }
    val beside = remember { FocusRequester() }
    // New results take the remote; without this it would stay on the letters.
    // Once for each search: more results, or a filter that lets some go, leave the remote where it is.
    var landed by remember { mutableStateOf<Any?>(null) }
    /** The result the remote was on last: back from a channel, it is there again. */
    var last by rememberSaveable { mutableStateOf(0) }
    val editButton = remember { FocusRequester() }
    var onPage by remember { mutableStateOf(false) }
    // Each press works on what the last one left, however quickly they come.
    fun edit(change: (Typing) -> Typing) { val next = change(line); if (next.text != line.text) vm.input.value = next.text; line = next; typing = true }
    fun go(q: String) {
        if (q.isBlank() || actions.handleLink(q.trim())) return
        line = Typing(q); vm.input.value = q; typing = false; landed = null; last = 0; vm.submit(q)
    }
    LaunchedEffect(Unit) { if (!initial.isNullOrBlank() && submitted == null) { vm.input.value = initial; vm.submit(initial) }; delay(80); runCatching { keys.requestFocus() } }

    LaunchedEffect(edits) { if (edits > 0) { delay(60); runCatching { keys.requestFocus() } } }
    val state by vm.results.collectAsState()
    val filter by vm.filter.collectAsState()
    val rules by vm.contentFilter.collectAsState()
    val progress by vm.progress.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    val history by vm.history.collectAsState()
    val found = remember(state.items, rules) { rules?.apply(state.items, allowShorts = true) ?: state.items }
    // While it looks, and where it finds nothing, the remote waits on "Edit" instead of wherever it falls.
    LaunchedEffect(typing, submitted, found.isEmpty()) { if (!typing && submitted != null && found.isEmpty()) { delay(120); if (!onPage) runCatching { editButton.requestFocus() } } }
    LaunchedEffect(typing, found.isNotEmpty(), submitted, filter) {
        val now = submitted to filter
        if (typing) landed = null
        else if (found.isNotEmpty() && landed != now) { landed = now; delay(80); runCatching { results.requestFocus() } }
    }

    // Enter searches right after a letter was typed. Once the remote has moved, it is OK for what the remote is on.
    var typed by remember { mutableStateOf(false) }
    val grid = androidx.compose.runtime.key(submitted, filter) { rememberLazyGridState() }
    androidx.activity.compose.BackHandler(enabled = typing && !system && submitted != null) {
        val saved = submitted.orEmpty()
        line = Typing(saved)
        vm.input.value = saved
        typed = false
        typing = false
        landed = null
    }
    Row(
        // A keyboard, or a phone used as the remote, can simply type.
        Modifier.fillMaxSize().onFocusChanged { onPage = it.hasFocus }.onPreviewKeyEvent { e ->
            val k = e.nativeKeyEvent
            if (k.action != KeyEvent.ACTION_DOWN || system) return@onPreviewKeyEvent false
            when {
                k.keyCode == KeyEvent.KEYCODE_DEL -> { if (!typing) edits++; edit(Typing::erase); true }
                k.keyCode == KeyEvent.KEYCODE_SEARCH || (typing && typed && (k.keyCode == KeyEvent.KEYCODE_ENTER || k.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) -> { typed = false; go(line.text); true }
                k.unicodeChar in 32..Character.MAX_CODE_POINT && k.keyCode != KeyEvent.KEYCODE_ENTER && k.keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    // From the results it goes back to the keyboard, which then has the remote.
                    if (!typing) edits++
                    typed = true
                    edit { it.put(String(Character.toChars(k.unicodeChar))) }; true
                }
                KeyEvent.isModifierKey(k.keyCode) -> false
                else -> { typed = false; false }
            }
        },
    ) {
        val writing = typing || submitted == null
        val old = remember(history, text) { history.map { it.query }.filter { text.isBlank() || it.contains(text.trim(), true) }.take(if (text.isBlank()) 14 else 4) }
        val fresh = remember(suggestions, old, text) { if (text.isBlank()) emptyList() else suggestions.filter { q -> old.none { it.equals(q, true) } } }
        val lines = old.size + fresh.size
        if (writing) Column(Modifier.width(minOf(520.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * 0.58f).dp)).fillMaxHeight().padding(start = 12.dp, top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TvTypingLine(line) { system = true }
            TvKeyboard(keys, board, beside.takeIf { lines > 0 }, Modifier.weight(1f, fill = false), type = { t -> edit { it.put(t) } }, delete = { edit(Typing::erase) }, clear = { edit { Typing() } }, step = { by -> edit { it.step(by) } },
                speak = { actions.listen { go(it) } }, system = { system = true }, search = { go(line.text) })
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 14.dp)) {
            if (writing) {
                Text(if (text.isBlank()) "Recent searches" else "Suggestions", Modifier.padding(start = 12.dp, top = 16.dp, bottom = 8.dp).height(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
                if (lines == 0) Text("Type with the remote, or press the microphone.", Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 20.sp)
                else LazyColumn(Modifier.focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Left) runCatching { board.requestFocus() } } }.focusRequester(beside).focusRestorer().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(lines, key = { if (it < old.size) "old ${old[it]}" else "new ${fresh[it - old.size]}" }) { i ->
                        val q = if (i < old.size) old[i] else fresh[i - old.size]
                        TvLine(if (i < old.size) Icons.Outlined.History else com.streamtube.app.ui.icons.AppIcons.SearchBold, q) { go(q) }
                    }
                }
            } else {
                TvHeader("Results for $submitted", "Hold OK on a video for more") {
                    TvPill("Edit", Modifier.focusRequester(editButton), icon = Icons.Outlined.Keyboard) { typing = true; edits++ }
                    TvPill("Speak", icon = com.streamtube.app.ui.icons.AppIcons.Voice) { actions.listen { go(it) } }
                }
                TvPills(SearchFilter.entries.map { it.label }, filter.ordinal) { last = 0; vm.setFilter(SearchFilter.entries[it]) }
                val error = state.error
                when {
                    state.loading && found.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    error != null && found.isEmpty() -> ErrorState(error, onRetry = { vm.retry() })
                    state.loaded && found.isEmpty() -> TvEmpty(R.drawable.woven_search, "No results", "Try other words, or another filter above.")
                    else -> {
                        grid.OnNearEnd { vm.loadMore() }
                        val more = rememberTvMore(submitted to filter, found.size, state.loadingMore, state.moreError, state.endReached, { vm.loadMore() }, { vm.retryMore() })
                        TvMoreBox(more, Modifier.fillMaxSize()) { LazyVerticalGrid(videoColumns(s), Modifier.fillMaxSize().focusRestorer(results).focusGroup(), grid, contentPadding = PaddingValues(bottom = 48.dp)) {
                            items(found.size, key = { found[it].key }) { i ->
                                val m = more.cell(i).onFocusChanged { if (it.hasFocus) last = i }.then(if (i == last.coerceAtMost(found.lastIndex)) Modifier.focusRequester(results) else Modifier)
                                when (val item = found[i]) {
                                    is VideoItem -> TvCell(item, progress[item.id] ?: 0f, modifier = m)
                                    is ChannelItem -> Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) { TvChannel(item.name, item.avatar, m) { actions.openChannel(item.url, item.name) } }
                                    is PlaylistItem -> Box(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) { TvPlaylistCard(item.name, item.thumbnail, item.count, item.uploader, m) { actions.openPlaylist(item.url) } }
                                }
                            }
                            tvMoreRow(more, state.loadingMore)
                        } }
                    }
                }
            }
        }
    }
    if (system) TvSystemSearch(text) { result ->
        system = false
        if (result != null) go(result)
    }
}

/** Real editable field for TV input methods, including remote keyboard dictation. */
@Composable
internal fun TvSystemSearch(text: String, title: String = "Hi, I'm Sky", onDone: (String?) -> Unit) {
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun close() { keyboard?.hide(); onDone(null) }
    fun search() {
        val q = query.text.trim()
        if (q.isNotEmpty()) { keyboard?.hide(); onDone(q) }
    }
    AlertDialog(
        onDismissRequest = { close() },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                singleLine = true, placeholder = { Text("Videos, channels or links") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            LaunchedEffect(Unit) {
                runCatching { field.requestFocus() }
                androidx.compose.runtime.withFrameNanos { }
                keyboard?.show()
            }
        },
        confirmButton = { TvPill("Search", icon = com.streamtube.app.ui.icons.AppIcons.SearchBold) { search() } },
        dismissButton = { TvPill("Cancel") { close() } },
    )
}

@Composable
private fun TvLine(icon: ImageVector, text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val lit = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 2.dp).fillMaxWidth().onFocusChanged { focused = it.isFocused }.height(44.dp).relief(15.dp)
            .drawBehind { if (focused) drawRect(lit) }.pressable(onClick = onClick, corner = 15.dp, highlight = false, ring = false).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (focused) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface
        Icon(icon, null, Modifier.size(20.dp), tint = c.copy(alpha = 0.8f))
        Text(text, color = c, fontSize = 15.5.sp, fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
    }
}
