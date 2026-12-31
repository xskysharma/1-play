package com.streamtube.app.ui.screens.search

import com.streamtube.app.ui.components.relief
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.ui.text.style.TextOverflow
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.components.VideoThumbnail
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import com.streamtube.app.ui.components.GlassDialog
import com.streamtube.app.ui.components.PanelButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.streamtube.app.ui.components.clearEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.streamtube.app.data.innertube.SearchFilters
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.streamtube.app.AppContainer
import com.streamtube.app.data.ContentFilter
import com.streamtube.app.data.SearchFilter
import com.streamtube.app.data.model.ChannelItem
import com.streamtube.app.data.model.ContentItem
import com.streamtube.app.data.model.PlaylistItem
import com.streamtube.app.data.model.VideoItem
import com.streamtube.app.ui.ListState
import com.streamtube.app.ui.LocalActions
import com.streamtube.app.ui.LocalContainer
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.Pager
import com.streamtube.app.ui.focusClickable
import com.streamtube.app.ui.components.ChannelRow
import com.streamtube.app.ui.components.ChipRow
import com.streamtube.app.ui.components.ErrorState
import com.streamtube.app.ui.components.OnNearEnd
import com.streamtube.app.ui.components.PlaylistRow
import com.streamtube.app.ui.components.StateMessage
import com.streamtube.app.ui.components.VideoCard
import com.streamtube.app.ui.components.VideoCardSkeleton
import com.streamtube.app.ui.theme.StreamTubeTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(private val c: AppContainer) : ViewModel() {
    val input = MutableStateFlow("")
    val suggestions: StateFlow<List<String>> = input.transformLatest { q ->
        // Clear the old query immediately, even while the next request is debounced.
        emit(emptyList<String>())
        if (q.isBlank()) return@transformLatest
        kotlinx.coroutines.delay(150)
        emit(try {
            c.youtube.suggestions(q.trim()).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val history = c.library.searches.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _submitted = MutableStateFlow<String?>(null)
    val submitted: StateFlow<String?> = _submitted.asStateFlow()
    private val _filter = MutableStateFlow(SearchFilter.All)
    val filter: StateFlow<SearchFilter> = _filter.asStateFlow()
    private val _filters = MutableStateFlow(SearchFilters())
    /** The "Search filters" sheet: sort, upload date, type, duration and features. */
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()
    private var pager: Pager<ContentItem>? = null
    private val _results = MutableStateFlow(ListState<ContentItem>())
    val results: StateFlow<ListState<ContentItem>> = _results.asStateFlow()
    private var collectJob: kotlinx.coroutines.Job? = null

    val contentFilter = combine(c.settings.settings, c.library.blocked) { s, b -> ContentFilter(s, b.map { it.url }.toSet(), emptySet()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val progress = c.library.progress.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        viewModelScope.launch {
            var previous = c.contentLocale.value
            c.contentLocale.collect { locale ->
                if (locale != null && locale != previous) _submitted.value?.let { submit(it, record = false) }
                previous = locale
            }
        }
    }

    fun submit(query: String, filter: SearchFilter = _filter.value, record: Boolean = true) {
        val q = query.trim()
        if (q.isEmpty()) return
        _submitted.value = q
        _filter.value = filter
        if (record) viewModelScope.launch { c.library.addSearch(q) }
        val adv = _filters.value
        val p = if (adv.isDefault) {
            Pager(viewModelScope, { c.youtube.search(q, filter) }, { page -> c.youtube.searchMore(q, filter, page) }, { it.key })
        } else {
            // Filters NewPipe doesn't offer go through youtube.com's own search, as the desktop app does.
            val web = com.streamtube.app.data.innertube.YouTubeWeb
            fun page(r: com.streamtube.app.data.innertube.ItemPage) =
                com.streamtube.app.data.model.PagedResult(r.items, r.continuation?.let { org.schabi.newpipe.extractor.Page(it) })
            Pager(viewModelScope, { page(web.search(q, adv)) }, { pg -> page(web.searchMore(pg.url)) }, { it.key })
        }
        pager?.cancel()
        collectJob?.cancel()
        _results.value = ListState()
        pager = p
        collectJob = viewModelScope.launch { p.state.collect { _results.value = it } }
        p.load()
    }

    fun setFilter(f: SearchFilter) {
        // The quick chips and the sheet's "Type" are the same choice.
        val type = when (f) { SearchFilter.Videos -> 1; SearchFilter.Channels -> 2; SearchFilter.Playlists -> 3; else -> 0 }
        if (!_filters.value.isDefault) _filters.value = _filters.value.copy(type = type)
        _submitted.value?.let { submit(it, f) }
    }

    fun setFilters(f: SearchFilters) {
        _filters.value = f
        _filter.value = when (f.type) { 1 -> SearchFilter.Videos; 2 -> SearchFilter.Channels; 3 -> SearchFilter.Playlists; else -> if (_filter.value == SearchFilter.Music) SearchFilter.Music else SearchFilter.All }
        _submitted.value?.let { submit(it, _filter.value) }
    }
    fun loadMore() = pager?.loadMore()
    fun retryMore() = pager?.retryMore()
    fun retry() = pager?.load(refresh = true)
    fun deleteHistory(q: String) = viewModelScope.launch { c.library.deleteSearch(q) }
}

@Composable
fun SearchScreen(initial: String?) {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val vm: SearchViewModel = viewModel { SearchViewModel(c) }
    if (com.streamtube.app.ui.LocalTelevision.current) return com.streamtube.app.ui.screens.tv.TvSearchScreen(vm, initial)
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Back from a channel: the results are still there, with what was asked for.
    var field by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = TextFieldValue.Saver) { val q = vm.submitted.value ?: initial.orEmpty(); mutableStateOf(TextFieldValue(q, TextRange(q.length))) }
    var editing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initial.isNullOrBlank() && vm.submitted.value == null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    val submitted by vm.submitted.collectAsState()

    LaunchedEffect(Unit) {
        if (submitted == null) {
            val restored = if (editing) initial else field.text.ifBlank { initial.orEmpty() }
            if (!restored.isNullOrBlank()) vm.submit(restored, record = editing || restored == initial)
        }
    }
    LaunchedEffect(editing) { if (editing) runCatching { focus.requestFocus() } }

    fun closeEditor() {
        val saved = submitted ?: return actions.back()
        focusManager.clearFocus()
        editing = false
        field = TextFieldValue(saved, TextRange(saved.length))
        vm.input.value = saved
    }
    androidx.activity.compose.BackHandler(enabled = editing && submitted != null) { closeEditor() }
    val filter by vm.filter.collectAsState()
    val filters by vm.filters.collectAsState()
    val grid = androidx.compose.runtime.key(submitted, filter, filters) {
        rememberLazyGridState()
    }

    fun go(q: String) {
        if (q.isBlank()) return
        if (actions.handleLink(q.trim())) return
        // Losing focus may commit the keyboard's composing text, so clear focus
        // before applying the submitted query and switching to results.
        focusManager.clearFocus()
        field = TextFieldValue(q, TextRange(q.length))
        editing = false
        vm.submit(q)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        val entering = editing || submitted == null
        if (!entering) {
            Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { actions.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Leave search results") }
                Row(Modifier.weight(1f).heightIn(min = 48.dp).relief(18.dp)
                    .focusClickable(CircleShape, onClick = { vm.input.value = field.text; editing = true })
                    .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(com.streamtube.app.ui.icons.AppIcons.SearchBold, "Edit search", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Text(submitted.orEmpty(), Modifier.padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                }
                IconButton(onClick = { actions.listen { go(it) } }) { Icon(com.streamtube.app.ui.icons.AppIcons.Voice, "Search by voice") }
            }
        }
        AnimatedContent(entering, modifier = Modifier.weight(1f).fillMaxWidth(), transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "search") { showSuggestions ->
            if (showSuggestions) {
                Suggestions(vm, field.text, onPick = { go(it) }, onFill = { field = TextFieldValue("$it ", TextRange(it.length + 1)); vm.input.value = it; focus.requestFocus() }, onDelete = { confirmDelete = it })
            } else {
                Results(vm, grid)
            }
        }
        if (entering) Row(Modifier.widthIn(max = 660.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp).heightIn(min = 52.dp).clearEdge(androidx.compose.foundation.shape.CircleShape).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { closeEditor() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Close search editor") }
            com.streamtube.app.ui.components.SkyRing(22.dp)
            Spacer(Modifier.width(14.dp))
            Row(
                Modifier.weight(1f).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = field,
                    onValueChange = { field = it; vm.input.value = it.text; editing = true },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { go(field.text) }),
                    modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { if (it.isFocused) editing = true },
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (field.text.isEmpty()) Text("Videos, channels or links", maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                            inner()
                        }
                    },
                )
                if (field.text.isNotEmpty()) IconButton(onClick = { field = TextFieldValue(""); vm.input.value = ""; editing = true; focus.requestFocus() }) {
                    Icon(Icons.Filled.Close, "Clear", Modifier.size(20.dp))
                }
                IconButton(onClick = { focusManager.clearFocus(); actions.listen { go(it) } }) {
                    Icon(com.streamtube.app.ui.icons.AppIcons.Voice, "Search by voice", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    confirmDelete?.let { q ->
        GlassDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(q) },
            text = { Text("Remove from search history?") },
            confirmButton = { PanelButton(main = true, danger = true, onClick = { vm.deleteHistory(q); confirmDelete = null }) { Text("Remove") } },
            dismissButton = { PanelButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Suggestions(vm: SearchViewModel, text: String, onPick: (String) -> Unit, onFill: (String) -> Unit, onDelete: (String) -> Unit) {
    val suggestions by vm.suggestions.collectAsState()
    val history by vm.history.collectAsState()
    val settings = LocalSettings.current
    val actions = LocalActions.current
    val matchingHistory = if (settings.incognito) emptyList() else history.asSequence().map { it.query }
        .filter { text.isBlank() || it.contains(text.trim(), ignoreCase = true) }
        .distinct().take(if (text.isBlank()) 12 else 4).toList()
    val rest = suggestions.filter { s -> matchingHistory.none { it.equals(s, true) } }
    Box(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 10.dp), contentAlignment = Alignment.BottomCenter) {
      LazyColumn(Modifier.widthIn(max = 660.dp).fillMaxWidth().relief(24.dp, MaterialTheme.colorScheme.surfaceContainerLow),
          contentPadding = PaddingValues(vertical = 8.dp)) {
        if (text.isBlank()) {
            item("shortcuts") { SearchStart(vm, onVoice = { actions.listen { onPick(it) } }) }
            if (matchingHistory.isNotEmpty()) item("recent") { SearchHeading("Recent searches") }
        } else if (matchingHistory.isEmpty() && rest.isEmpty()) {
            item("submit") { SuggestionRow(com.streamtube.app.ui.icons.AppIcons.SearchBold, text.trim(), text, { onPick(text) }, { onFill(text.trim()) }, null) }
        }
        items(matchingHistory, key = { "h$it" }) { q -> SuggestionRow(Icons.Outlined.History, q, text, { onPick(q) }, { onFill(q) }, { onDelete(q) }) }
        if (text.isNotBlank()) items(rest, key = { "s$it" }) { q -> SuggestionRow(com.streamtube.app.ui.icons.AppIcons.SearchBold, q, text, { onPick(q) }, { onFill(q) }, null) }
      }
    }
}

@Composable
private fun SearchHeading(label: String) {
    Text(label, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What the empty search box offers: Sky, the places people go to, and what was watched last. */
@Composable
private fun SearchStart(vm: SearchViewModel, onVoice: () -> Unit) {
    val actions = LocalActions.current
    val settings = LocalSettings.current
    val container = LocalContainer.current
    val colours = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth().pressable(onClick = onVoice, corner = 20.dp).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            com.streamtube.app.ui.components.SkyRing(48.dp)
            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                Text("Hi, I'm Sky", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = colours.onSurface)
                Text("Tap me and say what to watch", style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            }
        }
        val shortcuts = listOf(
            Triple(com.streamtube.app.ui.icons.AppIcons.Download, "Downloads", { actions.openDownloads() }),
            Triple(Icons.Outlined.History, "History", { actions.openHistory() }),
            Triple(Icons.Outlined.Subscriptions, "Channels", { actions.openSubscriptionsManager() }),
            Triple(Icons.Outlined.Settings, "Settings", { actions.openSettings() }),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shortcuts, key = { it.second }) { (icon, label, open) ->
                Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(colours.onSurface.copy(alpha = 0.08f)).pressable(onClick = open, corner = 24.dp).padding(start = 14.dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(icon, null, Modifier.size(20.dp), tint = colours.primary)
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = colours.onSurface)
                }
            }
        }
        if (!settings.incognito && settings.resumePlayback) {
            val videos by container.library.unfinished.collectAsState(emptyList())
            val allowed by vm.contentFilter.collectAsState()
            val progress by vm.progress.collectAsState()
            val visible = remember(videos, allowed) { allowed?.apply(videos)?.take(4).orEmpty() }
            if (visible.isNotEmpty()) {
                SearchHeading("Continue watching")
                visible.forEach { v ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp).pressable(onClick = { actions.playVideo(v) }, corner = 16.dp).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        VideoThumbnail(v, Modifier.width(92.dp), shape = RoundedCornerShape(10.dp), progress = progress[v.id] ?: 0f)
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(v.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = colours.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(v.channelName, style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, q: String, typed: String, onClick: () -> Unit, onFill: () -> Unit, onLongClick: (() -> Unit)?) {
    val colours = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick).heightIn(min = 54.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(colours.onSurface.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(19.dp), tint = colours.onSurface)
        }
        Spacer(Modifier.width(14.dp))
        val label = buildAnnotatedString {
            val t = typed.trim()
            if (t.isNotEmpty() && q.startsWith(t, ignoreCase = true)) {
                append(q.substring(0, t.length))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(q.substring(t.length)) }
            } else append(q)
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = colours.onSurface, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onFill) { Icon(Icons.AutoMirrored.Outlined.CallMade, "Use", Modifier.size(20.dp), tint = colours.onSurfaceVariant) }
    }
}
@Composable
private fun Results(vm: SearchViewModel, gridState: LazyGridState) {
    val state by vm.results.collectAsState()
    val filter by vm.filter.collectAsState()
    val filters by vm.filters.collectAsState()
    var sheet by remember { mutableStateOf(false) }
    val cf by vm.contentFilter.collectAsState()
    val progress by vm.progress.collectAsState()
    val settings = LocalSettings.current
    val items = remember(state.items, cf) { cf?.apply(state.items, allowShorts = true) ?: state.items }
    // A full-width phone card becomes a screen-sized thumbnail on a TV. The grid keeps cards at a
    // readable size and shows several per row on tablets and TVs (#547), like Home and Subscriptions.
    val columns = com.streamtube.app.ui.screens.tv.videoColumns(settings)
    if (sheet) FiltersSheet(filters, onDismiss = { sheet = false }) { vm.setFilters(it); sheet = false }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterButton(filters.activeCount) { sheet = true }
            ChipRow(SearchFilter.entries.map { it.label }, filter.ordinal, { vm.setFilter(SearchFilter.entries[it]) }, contentPadding = PaddingValues(start = 4.dp, end = 12.dp))
        }
        when {
            state.loading && state.items.isEmpty() -> LazyVerticalGrid(columns, contentPadding = PaddingValues(bottom = 16.dp), userScrollEnabled = false) {
                items(6) { VideoCardSkeleton() }
            }
            state.error != null && state.items.isEmpty() -> ErrorState(state.error!!, onRetry = { vm.retry() })
            state.loaded && items.isEmpty() -> StateMessage(Icons.Outlined.SearchOff, "No results", "Try different keywords or remove filters.")
            else -> SearchResultGrid(
                items = items,
                progress = progress,
                columns = columns,
                gridState = gridState,
                loadingMore = state.loadingMore,
                moreError = state.moreError,
                onLoadMore = { vm.loadMore() },
                onRetryMore = { vm.retryMore() },
            )
        }
    }
}

/** The paged result grid; separate from [Results] so the wide-screen layout is testable offline. */
@Composable
internal fun SearchResultGrid(
    items: List<ContentItem>,
    progress: Map<String, Float>,
    modifier: Modifier = Modifier,
    columns: GridCells = GridCells.Adaptive(340.dp),
    gridState: LazyGridState = rememberLazyGridState(),
    loadingMore: Boolean = false,
    moreError: String? = null,
    onLoadMore: () -> Unit = {},
    onRetryMore: () -> Unit = {},
) {
    gridState.OnNearEnd { onLoadMore() }
    LazyVerticalGrid(columns = columns, state = gridState, modifier = modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        items(
            items = items,
            key = { it.key },
            span = { item -> if (item is VideoItem) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
        ) { item ->
            when (item) {
                is VideoItem -> VideoCard(item, Modifier.animateItem(), progress = progress[item.id] ?: 0f, queue = null)
                is ChannelItem -> ChannelRow(item)
                is PlaylistItem -> PlaylistRow(item)
            }
        }
        if (loadingMore) item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
        }
        if (moreError != null) item(span = { GridItemSpan(maxLineSpan) }) {
            ErrorState(moreError, onRetry = onRetryMore)
        }
    }
}

@Composable
private fun FilterButton(active: Int, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 12.dp, end = 4.dp).height(32.dp).clip(RoundedCornerShape(8.dp))
            .background(if (active > 0) MaterialTheme.colorScheme.onSurface else StreamTubeTheme.extra.chip)
            .focusClickable(RoundedCornerShape(8.dp), onClick = onClick).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tint = if (active > 0) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
            Icon(Icons.Outlined.Tune, "Search filters", Modifier.size(18.dp), tint = tint)
            if (active > 0) { Spacer(Modifier.width(4.dp)); Text("$active", style = MaterialTheme.typography.labelLarge, color = tint) }
        }
    }
}
