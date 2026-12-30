package com.streamtube.app.ui.screens.tv

import android.view.KeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SpaceBar
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.streamtube.app.ui.components.freshOk
import com.streamtube.app.ui.components.pressable
import com.streamtube.app.ui.theme.StreamTubeTheme

/** The words being written, and where the next letter goes. */
internal data class Typing(val text: String = "", val at: Int = text.length) {
    fun put(s: String) = Typing(text.substring(0, at) + s + text.substring(at), at + s.length)
    fun erase(): Typing {
        if (at == 0) return this
        val from = text.offsetByCodePoints(at, -1)
        return Typing(text.removeRange(from, at), from)
    }
    fun step(by: Int): Typing = when {
        by < 0 && at > 0 -> copy(at = text.offsetByCodePoints(at, -1))
        by > 0 && at < text.length -> copy(at = text.offsetByCodePoints(at, 1))
        else -> this
    }
}

/** Every row has eleven keys of one size, so up and down never leave their column. */
private const val COLUMNS = 11
private val Letters = listOf("1234567890", "qwertyuiop-", "asdfghjkl'&", "zxcvbnm,.?")
private val Signs = listOf("1234567890", "@#$%&-+()/\\", "*\"':;!?_=~|", "€£¥₹[]{}<>")

/** What holding OK on a letter offers in place of the numbers. */
internal fun accentsOf(letter: Char): String? = when (letter) {
    'a' -> "áàâäãåæā"; 'c' -> "çćč"; 'd' -> "ðđ"; 'e' -> "éèêëēęė"; 'g' -> "ğ"; 'i' -> "íìîïīı"; 'l' -> "ł"; 'n' -> "ñńň"
    'o' -> "óòôöõøœō"; 'r' -> "ř"; 's' -> "ßśšş"; 'u' -> "úùûüūů"; 'y' -> "ýÿ"; 'z' -> "žźż"
    else -> null
}

private enum class Kind { Letter, Tool, Go }
private enum class Shift { Off, Once, Locked }

/**
 * A flat grid for the remote. It starts in the middle, where no letter is far. Left of the first key is the last one
 * of its row; right of the last key are the suggestions, or the first key where there are none.
 */
@Composable
internal fun TvKeyboard(
    start: FocusRequester, board: FocusRequester, beside: FocusRequester?, modifier: Modifier, type: (String) -> Unit, delete: () -> Unit, clear: () -> Unit, step: (Int) -> Unit,
    speak: () -> Unit, system: () -> Unit, search: () -> Unit,
) {
    var signs by rememberSaveable { mutableStateOf(false) }
    var shift by rememberSaveable { mutableStateOf(Shift.Off) }
    /** The accents over the letters, and the key they came from. */
    var accents by remember { mutableStateOf<String?>(null) }
    var from by remember { mutableIntStateOf(0) }
    val ok = remember { com.streamtube.app.ui.components.OkGuard() }
    val firsts = remember { List(5) { FocusRequester() } }
    val lasts = remember { List(5) { FocusRequester() } }
    val letters = remember { List(4 * COLUMNS) { FocusRequester() } }
    fun cased(ch: Char) = if (shift == Shift.Off || ch == 'ß') ch.toString() else ch.uppercase()
    fun write(s: String) { type(s); if (shift == Shift.Once) shift = Shift.Off }
    fun closeAccents() { if (accents != null) { runCatching { letters[from].requestFocus() }; accents = null } }
    LaunchedEffect(accents) { if (accents != null) runCatching { letters[0].requestFocus() } }
    androidx.activity.compose.BackHandler(accents != null) { closeAccents() }

    /** The ends of a row lead round, or over to the suggestions. */
    fun Modifier.end(row: Int, column: Int, last: Int) = when (column) {
        0 -> focusRequester(firsts[row]).focusProperties { left = lasts[row] }
        last -> focusRequester(lasts[row]).focusProperties { right = beside ?: firsts[row] }
        else -> this
    }

    BoxWithConstraints(modifier) {
        val gap = 4.dp
        val tall = ((maxHeight - 16.dp - gap * 4) / 5).coerceIn(24.dp, 46.dp)
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, com.streamtube.app.ui.components.glassRim(StreamTubeTheme.extra.isDark, StreamTubeTheme.extra.glow.last()), RoundedCornerShape(20.dp))
                .padding(8.dp).freshOk(ok).focusRequester(board).focusRestorer(start).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            // The keys stay where they are and only their signs change, so the remote is never without one.
            val rows = if (signs) Signs else Letters
            for (r in 0..3) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (k in 0 until COLUMNS) {
                    val place = Modifier.weight(1f).focusRequester(letters[r * COLUMNS + k]).end(r, k, COLUMNS - 1).then(if (r == 2 && k == 4) Modifier.focusRequester(start) else Modifier)
                    val over = accents?.takeIf { r == 0 }
                    when {
                        r == 0 && k == COLUMNS - 1 -> TvKey("Delete. Hold OK to go on", Icons.AutoMirrored.Outlined.Backspace, place, tall, Kind.Tool, repeats = true, onClick = delete)
                        over != null -> { val a = over.getOrNull(k); TvKey(a?.let(::cased) ?: "", null, place, tall, Kind.Letter, lit = a != null, name = a?.let(::cased) ?: "Back to the letters") { if (a != null) write(cased(a)); closeAccents() } }
                        r == 3 && k == 0 && !signs -> TvKey(
                            when (shift) { Shift.Off -> "Capital letter"; Shift.Once -> "Only capital letters"; else -> "Small letters" },
                            if (shift == Shift.Locked) Icons.Rounded.KeyboardCapslock else Icons.Rounded.Upload, place, tall, Kind.Tool, lit = shift != Shift.Off,
                        ) { shift = Shift.entries[(shift.ordinal + 1) % 3] }
                        r == 3 && k == 0 -> TvKey("Clear", null, place, tall, Kind.Tool, name = "Clear everything", onClick = clear)
                        else -> {
                            val ch = rows[r][if (r == 3) k - 1 else k]
                            val more = if (signs) null else accentsOf(ch)
                            TvKey(cased(ch), null, place, tall, Kind.Letter, onHold = if (more == null) null else ({ ok.held = true; from = r * COLUMNS + k; accents = more })) { write(cased(ch)) }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                TvKey(if (signs) "ABC" else "?123", null, Modifier.weight(1.5f).end(4, 0, 6), tall, Kind.Tool) { closeAccents(); signs = !signs }
                TvKey("Full keyboard, for every language", Icons.Outlined.Language, Modifier.weight(1f), tall, Kind.Tool, onClick = system)
                TvKey("Speak", com.streamtube.app.ui.icons.AppIcons.Voice, Modifier.weight(1f), tall, Kind.Tool, onClick = speak)
                TvKey("Space", Icons.Outlined.SpaceBar, Modifier.weight(3.5f), tall, Kind.Letter) { write(" ") }
                TvKey("Move left", Icons.AutoMirrored.Rounded.KeyboardArrowLeft, Modifier.weight(1f), tall, Kind.Tool, repeats = true) { step(-1) }
                TvKey("Move right", Icons.AutoMirrored.Rounded.KeyboardArrowRight, Modifier.weight(1f), tall, Kind.Tool, repeats = true) { step(1) }
                TvKey("Search", com.streamtube.app.ui.icons.AppIcons.SearchBold, Modifier.weight(2f).end(4, 6, 6), tall, Kind.Go, onClick = search)
            }
        }
    }
}

private fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

@Composable
private fun TvKey(
    label: String, icon: ImageVector?, modifier: Modifier, tall: Dp, kind: Kind, lit: Boolean = false, repeats: Boolean = false, name: String = label,
    onHold: (() -> Unit)? = null, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (focused) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 1_400f), label = "key")
    val ink = MaterialTheme.colorScheme.onSurface
    val glow = StreamTubeTheme.extra.glow
    val round = RoundedCornerShape(8.dp)
    Box(
        modifier.zIndex(if (focused) 1f else 0f).onFocusChanged { focused = it.isFocused }
            .graphicsLayer { val k = 1f + 0.10f * lift.value; scaleX = k; scaleY = k; shadowElevation = 6.dp.toPx() * lift.value; shape = round; clip = true }.height(tall)
            .drawBehind {
                when {
                    focused -> drawRect(ink)
                    kind == Kind.Go -> drawRect(Brush.linearGradient(glow))
                    lit -> drawRect(ink.copy(alpha = 0.32f))
                    kind == Kind.Tool -> drawRect(ink.copy(alpha = 0.055f))
                    else -> drawRect(ink.copy(alpha = 0.125f))
                }
            }
            // Held down, Delete and the arrows go on, as on any keyboard.
            .then(if (!repeats) Modifier else Modifier.onPreviewKeyEvent { e ->
                val k = e.nativeKeyEvent
                if (!isOk(k.keyCode)) return@onPreviewKeyEvent false
                if (k.action == KeyEvent.ACTION_DOWN && (k.repeatCount == 0 || k.repeatCount % 2 == 0)) onClick()
                true
            })
            .pressable(onClick = onClick, onLongClick = onHold, corner = 8.dp, sink = 0.94f, highlight = false, ring = false).semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        val c = if (focused) MaterialTheme.colorScheme.background else if (kind == Kind.Go) MaterialTheme.colorScheme.onPrimary else ink
        if (icon != null) Icon(icon, null, Modifier.size(21.dp), tint = c)
        else Text(label, color = c, fontSize = if (kind == Kind.Tool) 13.sp else 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** The line that is being written, with its cursor. OK on it opens Android's own keyboard. */
@Composable
internal fun TvTypingLine(typing: Typing, open: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    val shape = RoundedCornerShape(16.dp)
    // The cursor stays in view, wherever in a long line it is.
    LaunchedEffect(typing, laid) {
        val l = laid ?: return@LaunchedEffect
        val x = if (typing.text.isEmpty() || typing.at > l.layoutInput.text.length) 0 else l.getHorizontalPosition(typing.at, true).toInt()
        val seen = scroll.viewportSize
        if (x < scroll.value + 24) scroll.scrollTo((x - seen / 3).coerceAtLeast(0)) else if (x > scroll.value + seen - 24) scroll.scrollTo(x - seen + 48)
    }
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(shape).background(StreamTubeTheme.extra.chip).onFocusChanged { focused = it.isFocused }
            .border(if (focused) 3.dp else 1.dp, if (focused) ink else ink.copy(alpha = 0.16f), shape).pressable(onClick = open, corner = 16.dp, highlight = false, ring = false)
            .semantics { contentDescription = "Open system keyboard. ${typing.text}" }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Keyboard, null, Modifier.size(21.dp), tint = quiet)
        Box(Modifier.weight(1f).padding(start = 12.dp).horizontalScroll(scroll).padding(end = 3.dp)) {
            Text(
                typing.text.ifEmpty { "Search videos, channels or links" }, color = if (typing.text.isEmpty()) quiet else ink, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, onTextLayout = { laid = it },
                modifier = Modifier.drawWithContent {
                    drawContent()
                    val l = laid ?: return@drawWithContent
                    val x = if (typing.text.isEmpty() || typing.at > l.layoutInput.text.length) 0f else l.getHorizontalPosition(typing.at, true)
                    drawLine(accent, Offset(x + 1.dp.toPx(), size.height * 0.06f), Offset(x + 1.dp.toPx(), size.height * 0.94f), 2.dp.toPx())
                },
            )
        }
    }
}
