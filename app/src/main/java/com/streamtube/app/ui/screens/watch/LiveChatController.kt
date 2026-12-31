package com.streamtube.app.ui.screens.watch

import com.streamtube.app.AppContainer
import com.streamtube.app.data.innertube.ChatMessage
import com.streamtube.app.data.innertube.ChatTokens
import com.streamtube.app.data.innertube.LiveChat
import com.streamtube.app.ui.describe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LiveChatState(
    val messages: List<ChatMessage> = emptyList(),
    val top: Boolean = true,
    val loading: Boolean = true,
    val unavailable: Boolean = false,
    val error: String? = null,
    val sending: Boolean = false,
    /** The connection was lost; what was read stays while it is joined again. */
    val reconnecting: Boolean = false,
)

/** Reads a live stream's chat while it is open on the watch page, and sends to it. */
class LiveChatController(
    private val scope: CoroutineScope,
    private val c: AppContainer,
    val videoId: String,
    private val channelUrl: String,
) {
    private val _state = MutableStateFlow(LiveChatState())
    val state: StateFlow<LiveChatState> = _state.asStateFlow()
    private var tokens: ChatTokens? = null
    private var sendParams: String? = null
    private var ownerId: String? = null
    private var job: Job? = null

    /**
     * Follows the chat for as long as the page is open. A lost connection, a token that went out of date and an
     * answer without a chat are all met the same way: what was read stays on screen, and the chat is joined anew.
     * It ends only when YouTube, asked afresh, twice says that there is none any more.
     */
    fun start() {
        job?.cancel()
        job = scope.launch {
            var auth = runCatching { c.account.webAuth() }.getOrNull()
            var failures = 0
            var gone = 0
            while (true) {
                inSight()
                val fetched = try {
                    tokens ?: LiveChat.tokens(videoId, auth).also { tokens = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (auth != null && refused(e)) { auth = null; continue }
                    failures++
                    lost(e, failures)
                    delay(pause(failures)); continue
                }
                if (fetched == null) {
                    // Never had one: turned off. Had one: the stream may be over, or YouTube slipped once.
                    if (_state.value.messages.isEmpty() && gone == 0 && !joined) { _state.update { it.copy(loading = false, unavailable = true, error = null) }; return@launch }
                    if (++gone >= 2) { _state.update { it.copy(loading = false, error = "The chat has ended", reconnecting = false) }; return@launch }
                    delay(5_000); continue
                }
                fetched.sendParams?.let { sendParams = it }
                var token: String? = if (_state.value.top) fetched.top else fetched.all
                var first = true
                while (token != null) {
                    // Nobody reads it while the app is out of sight.
                    if (inSight()) { tokens = null; break }
                    val batch = try {
                        LiveChat.poll(token, auth)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: com.streamtube.app.data.innertube.ChatEnded) {
                        tokens = null; break
                    } catch (e: Exception) {
                        if (auth != null && refused(e)) { auth = null; continue }
                        failures++
                        lost(e, failures)
                        delay(pause(failures))
                        // The place in the chat may be what fails: after a few tries, a new one.
                        if (failures % 3 == 0) { tokens = null; break }
                        continue
                    }
                    failures = 0; gone = 0; joined = true
                    batch.sendParams?.let { sendParams = it }
                    take(batch, atOnce = first)
                    first = false
                    token = batch.next
                    if (token == null) tokens = null
                }
                delay(1_000)
            }
        }
    }

    /** Whether the chat was ever there. */
    private var joined = false

    private fun refused(e: Exception) = (e as? com.streamtube.app.data.innertube.InnerTube.ApiException)?.status in listOf(400, 401, 403)

    private fun pause(failures: Int): Long = (1_500L shl (failures - 1).coerceIn(0, 4)).coerceAtMost(20_000L)

    private fun lost(e: Exception, failures: Int) {
        // A single miss shows as nothing: the next answer brings what was said meanwhile.
        if (failures >= 2) _state.update { it.copy(loading = false, reconnecting = true, error = if (it.messages.isEmpty()) describe(e) else null) }
    }

    /** Waits until the app is on screen. True: it was away for long enough that the place in the chat is out of date. */
    private suspend fun inSight(): Boolean {
        val life = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentStateFlow
        if (life.value.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return false
        val left = android.os.SystemClock.elapsedRealtime()
        life.first { it.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
        return android.os.SystemClock.elapsedRealtime() - left > 60_000
    }

    /** Shows a batch over the time until the next one, as it was written, instead of all in one jump. */
    private suspend fun take(batch: com.streamtube.app.data.innertube.ChatBatch, atOnce: Boolean) {
        val parts = if (atOnce || batch.messages.size < 2) listOf(batch.messages)
            else batch.messages.chunked((batch.messages.size + STEPS - 1) / STEPS)
        val each = batch.timeoutMs / parts.size.coerceAtLeast(1)
        parts.forEachIndexed { i, part ->
            _state.update { s ->
                val seen = s.messages.mapTo(HashSet()) { it.id }
                val fresh = part.filter { it.id.isEmpty() || seen.add(it.id) }
                val kept = if (i > 0 || (batch.removed.isEmpty() && batch.removedAuthors.isEmpty())) s.messages
                    else s.messages.filterNot { it.id in batch.removed || (it.authorId != null && it.authorId in batch.removedAuthors) }
                if (fresh.isEmpty() && kept === s.messages && !s.loading && !s.reconnecting && s.error == null) s
                else s.copy(messages = (kept + fresh).takeLast(MAX), loading = false, error = null, reconnecting = false, unavailable = false)
            }
            delay(each)
        }
    }

    fun setTop(top: Boolean) {
        if (_state.value.top == top) return
        _state.update { it.copy(top = top, messages = emptyList(), loading = true, error = null) }
        start()
    }

    fun stop() { job?.cancel() }

    /** Sends [text]; returns an error message, or null when YouTube took it. */
    suspend fun send(text: String): String? {
        _state.update { it.copy(sending = true) }
        return try {
            val web = c.account.webAuth()
            // youtube.com's own params for this account: YouTube rejects the hand-built ones
            // ("Precondition check failed") on most streams. Read them again when the chat
            // was opened signed out, or its first reads didn't carry them.
            if (web != null && sendParams == null) {
                val fresh = runCatching { LiveChat.tokens(videoId, web) }.getOrNull()
                fresh?.channelId?.let { ownerId = it }
                sendParams = fresh?.sendParams
                    ?: fresh?.let { f -> runCatching { LiveChat.poll(f.top, web).sendParams }.getOrNull() }
            }
            val channelId = channelId() ?: return "Couldn't find the stream's channel"
            c.account.sendLiveChat(channelId, videoId, text.trim(), sendParams); null
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            e.message?.takeIf { it.length < 200 } ?: describe(e)
        } finally {
            _state.update { it.copy(sending = false) }
        }
    }

    /** The stream's channel ("UC…"): from its link, else from the watch page (a handle link has none). */
    private suspend fun channelId(): String? {
        channelUrl.substringAfter("/channel/", "").substringBefore('/').substringBefore('?')
            .takeIf { it.startsWith("UC") }?.let { return it }
        (ownerId ?: tokens?.channelId)?.let { return it }
        return runCatching { LiveChat.tokens(videoId) }.getOrNull()?.channelId?.also { ownerId = it }
    }

    companion object { const val MAX = 250; private const val STEPS = 8 }
}
