package com.streamtube.app.ui

import androidx.compose.runtime.Immutable
import com.streamtube.app.data.model.PagedResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

@Immutable
data class ListState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val moreError: String? = null,
    val endReached: Boolean = false,
    val loaded: Boolean = false,
)

/** First page, more pages and pull-to-refresh for one list from NewPipe. */
class Pager<T>(
    private val scope: CoroutineScope,
    private val first: suspend () -> PagedResult<T>,
    private val more: suspend (Page) -> PagedResult<T>,
    private val dedupeKey: (T) -> Any = { it as Any },
) {
    private val _state = MutableStateFlow(ListState<T>())
    val state: StateFlow<ListState<T>> = _state.asStateFlow()
    private var next: Page? = null
    private var job: Job? = null
    private var failedAt = 0L
    private var generation = 0L

    /** Region/language change: old items and continuation tokens must disappear, even offline. */
    fun invalidateAndLoad() {
        job?.cancel()
        next = null
        failedAt = 0
        _state.value = ListState()
        load(refresh = true)
    }

    fun cancel() { generation++; job?.cancel() }

    fun load(refresh: Boolean = false) {
        if (!refresh && (_state.value.loaded || _state.value.loading)) return
        job?.cancel()
        val serial = ++generation
        _state.update { it.copy(loading = !refresh || it.items.isEmpty(), refreshing = refresh && it.items.isNotEmpty(), error = null, moreError = null, loadingMore = false) }
        job = scope.launch {
            try {
                val r = first()
                if (serial != generation) return@launch
                next = r.nextPage
                _state.value = ListState(
                    items = r.items.distinctBy(dedupeKey), loaded = true,
                    endReached = r.nextPage == null || !Page.isValid(r.nextPage),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (serial == generation) _state.update { it.copy(loading = false, refreshing = false, error = describe(e)) }
            }
        }
    }

    fun loadMore() {
        val s = _state.value
        val page = next
        if (s.loading || s.refreshing || s.loadingMore || s.endReached || page == null) return
        // After an error the list tries again by itself when somebody comes back to its end, but not at once.
        if (s.moreError != null && System.nanoTime() - failedAt < 5_000_000_000L) return
        val serial = ++generation
        _state.update { it.copy(loadingMore = true, moreError = null) }
        job = scope.launch {
            try {
                var r = again { more(page) }
                if (serial != generation) return@launch
                next = r.nextPage
                // A page of nothing but what is here already is no reason to stop.
                val here = _state.value.items.mapTo(HashSet(), dedupeKey)
                var empty = 0
                while (r.items.all { dedupeKey(it) in here } && r.nextPage != null && Page.isValid(r.nextPage) && empty++ < 4) {
                    val from = r.nextPage!!
                    r = again { more(from) }
                    if (serial != generation) return@launch
                    next = r.nextPage
                }
                _state.update {
                    val keys = it.items.map(dedupeKey).toHashSet()
                    it.copy(
                        items = it.items + r.items.filter { x -> keys.add(dedupeKey(x)) },
                        loadingMore = false,
                        endReached = r.nextPage == null || !Page.isValid(r.nextPage),
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (serial != generation) return@launch
                failedAt = System.nanoTime()
                _state.update { it.copy(loadingMore = false, moreError = describe(e)) }
            }
        }
    }

    /** A connection that drops for a moment isn't worth a word. */
    private suspend fun again(page: suspend () -> PagedResult<T>): PagedResult<T> {
        for (pause in longArrayOf(400, 1_500)) try { return page() } catch (e: java.io.IOException) { kotlinx.coroutines.delay(pause) }
        return page()
    }

    fun retryMore() {
        _state.update { it.copy(moreError = null) }
        loadMore()
    }
}

/** YouTube's own words out of the extractor's `Got error UNPLAYABLE: "This video is not available"`. */
fun youTubeReason(message: String): String =
    Regex("^Got error \\w+: \"(.*)\"$", RegexOption.DOT_MATCHES_ALL).find(message)?.groupValues?.get(1) ?: message

fun describe(e: Throwable): String {
    val name = e::class.java.simpleName
    return when {
        e is java.net.UnknownHostException || e is java.net.ConnectException -> "You're offline. Check your connection and try again."
        e is java.net.SocketTimeoutException -> "YouTube took too long to answer. Try again."
        name.contains("ReCaptcha") || name.contains("NotBot") || e.message.orEmpty().contains("not a bot", true) -> "YouTube is asking to confirm you're not a bot. Try again later or on another network."
        name.contains("ContentNotAvailable") || name.contains("NotAvailable") -> youTubeReason(e.message.orEmpty()).ifBlank { "This content isn't available." }
        e is java.io.IOException -> "Couldn't reach YouTube. Check your connection."
        else -> e.message?.takeIf { it.length < 160 } ?: "Something went wrong."
    }
}
