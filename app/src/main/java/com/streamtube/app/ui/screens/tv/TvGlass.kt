package com.streamtube.app.ui.screens.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.request.allowHardware
import coil3.toBitmap
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.components.glassRim
import com.streamtube.app.ui.theme.StreamTubeTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.exp

/*
 * The glass of the TV. Blurring what moves is more than a small TV box can do in each frame, so the glass lies on a
 * wallpaper that is soft from the start: a tiny picture, made once and stretched over the screen, which costs no more
 * than any other picture. What moves on it is only placed and faded, never laid out or built anew.
 */

/** Starts quickly and comes to rest softly. */
internal val TvEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** The picture behind every page, or null where the glass look is off. */
val LocalTvWallpaper = compositionLocalOf<ImageBitmap?> { null }

private const val WIDE = 128
private const val HIGH = 72

private class Light(val x: Float, val y: Float, val reach: Float, val colour: Int, val strength: Float)

@Composable
fun rememberTvWallpaper(): ImageBitmap? {
    val s = LocalSettings.current
    val extra = StreamTubeTheme.extra
    // Off only for those who chose the app's own theme here and plain surfaces there.
    if (s.tvBack == "app" && !s.glassTheme) return null
    return remember(extra.glow, extra.isDark) { wallpaper(extra.isDark, extra.glow.first()) }
}

/** Soft blue lights, melted into each other, on an off-white or on a deep night; the accent is only a breath in one corner. */
internal fun wallpaper(dark: Boolean, accent: Color): ImageBitmap {
    val ground = if (dark) 0xFF0A101D.toInt() else 0xFFF3F7FD.toInt()
    // A light accent, white say, gives its hue and not its brightness.
    fun calm(c: Color): Int {
        var x = c.copy(alpha = 1f)
        while (dark && x.luminance() > 0.16f) x = Color(x.red * 0.92f, x.green * 0.92f, x.blue * 0.92f)
        return x.toArgb()
    }
    val lights = if (dark) listOf(
        Light(0.04f, 0.00f, 0.50f, 0xFF1E3F8F.toInt(), 0.52f),
        Light(0.98f, 0.04f, 0.44f, 0xFF2B2F96.toInt(), 0.46f),
        Light(0.24f, 1.06f, 0.46f, 0xFF0C5A96.toInt(), 0.40f),
        Light(1.02f, 1.04f, 0.40f, calm(accent), 0.08f),
    ) else listOf(
        Light(0.02f, 0.00f, 0.52f, 0xFFA9CBFF.toInt(), 0.62f),
        Light(0.98f, 0.04f, 0.46f, 0xFFBCC4FF.toInt(), 0.55f),
        Light(0.22f, 1.06f, 0.46f, 0xFFA8E0F6.toInt(), 0.50f),
        Light(0.60f, 0.52f, 0.30f, 0xFFFFFFFF.toInt(), 0.45f),
        Light(1.02f, 1.04f, 0.42f, calm(accent), 0.03f),
    )
    val pixels = IntArray(WIDE * HIGH)
    for (y in 0 until HIGH) for (x in 0 until WIDE) {
        val u = x / (WIDE - 1f); val v = y / (HIGH - 1f)
        var r = (ground shr 16 and 255).toFloat(); var g = (ground shr 8 and 255).toFloat(); var b = (ground and 255).toFloat()
        for (l in lights) {
            val dx = u - l.x; val dy = (v - l.y) * HIGH / WIDE
            val a = l.strength * exp(-(dx * dx + dy * dy) / (l.reach * l.reach * 0.42f))
            r += ((l.colour shr 16 and 255) - r) * a; g += ((l.colour shr 8 and 255) - g) * a; b += ((l.colour and 255) - b) * a
        }
        pixels[y * WIDE + x] = (255 shl 24) or (r.toInt() shl 16) or (g.toInt() shl 8) or b.toInt()
    }
    return android.graphics.Bitmap.createBitmap(pixels, WIDE, HIGH, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

internal fun Modifier.wallpaper(picture: ImageBitmap) = drawBehind { drawImage(picture, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = FilterQuality.Low) }

/** The wallpaper once more, over the end of a list, so that its rows melt into it. */
@Composable
internal fun TvMelt(picture: ImageBitmap, screen: IntSize, modifier: Modifier) {
    var at by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.onGloballyPositioned { at = it.positionInRoot() }.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawBehind {
        drawImage(picture, dstOffset = IntOffset(-at.x.toInt(), -at.y.toInt()), dstSize = screen, filterQuality = FilterQuality.Low)
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)), blendMode = BlendMode.DstIn)
    })
}

/** The colour of a pane that lies on the wallpaper. */
internal fun paneColour(dark: Boolean) = if (dark) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.58f)

/**
 * A pane of glass on a TV: the wallpaper shines through, light falls on its upper edge and its rim is lit. [over] is
 * for one that lies on a picture, where it needs a ground of its own.
 */
@Composable
internal fun Modifier.tvGlass(shape: Shape, over: Boolean = false): Modifier {
    val scheme = MaterialTheme.colorScheme
    if (LocalTvWallpaper.current == null) return clip(shape).drawBehind { drawRect(scheme.surfaceContainer) }.border(1.dp, scheme.onSurface.copy(alpha = 0.12f), shape)
    val dark = StreamTubeTheme.extra.isDark
    val glow = com.streamtube.app.ui.components.TvLight
    val ground = if (over) scheme.background.copy(alpha = if (dark) 0.52f else 0.66f) else Color.Transparent
    return clip(shape).drawWithCache {
        val shine = Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.13f else 0.5f), 0.5f to Color.White.copy(alpha = if (dark) 0.02f else 0.1f), 1f to Color.Transparent, endY = minOf(size.height, 120.dp.toPx()).coerceAtLeast(1f))
        onDrawBehind {
            if (over) { air.value?.let { p -> drawImage(p, srcSize = IntSize(p.width, (p.height / 6).coerceAtLeast(1)), dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), alpha = 0.9f, filterQuality = FilterQuality.Low) }; drawRect(ground) }
            drawRect(paneColour(dark)); drawRect(shine) }
    }.border(1.dp, glassRim(dark, glow.last()), shape)
}

/** Melts a small picture into soft colour and keeps it in the range in which the theme's writing can be read. */
internal fun softened(source: android.graphics.Bitmap, wide: Int, high: Int, dark: Boolean): ImageBitmap {
    val small = android.graphics.Bitmap.createScaledBitmap(source, wide, high, true)
    var p = IntArray(wide * high); small.getPixels(p, 0, wide, 0, 0, wide, high)
    val reach = (wide / 14).coerceAtLeast(2)
    // Three passes of a box come close to a true blur; the edges repeat.
    repeat(3) { p = smear(p, wide, high, reach, true); p = smear(p, wide, high, reach, false) }
    for (i in p.indices) p[i] = calmed(p[i], dark)
    return android.graphics.Bitmap.createBitmap(p, wide, high, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun smear(p: IntArray, w: Int, h: Int, reach: Int, across: Boolean): IntArray {
    val out = IntArray(p.size); val n = reach * 2 + 1
    for (y in 0 until h) for (x in 0 until w) {
        var r = 0; var g = 0; var b = 0
        for (d in -reach..reach) {
            val c = if (across) p[y * w + (x + d).coerceIn(0, w - 1)] else p[(y + d).coerceIn(0, h - 1) * w + x]
            r += c shr 16 and 255; g += c shr 8 and 255; b += c and 255
        }
        out[y * w + x] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
    }
    return out
}

/** A little more colour, and never brighter than dark glass or darker than light glass may be. */
internal fun calmed(argb: Int, dark: Boolean): Int {
    val r = argb shr 16 and 255; val g = argb shr 8 and 255; val b = argb and 255
    val grey = 0.299f * r + 0.587f * g + 0.114f * b
    fun rich(v: Int) = (grey + (v - grey) * 1.35f).coerceIn(0f, 255f) / 255f
    var c = Color(rich(r), rich(g), rich(b))
    if (dark) while (c.luminance() > 0.045f) c = Color(c.red * 0.93f, c.green * 0.93f, c.blue * 0.93f)
    else while (c.luminance() < 0.60f) c = androidx.compose.ui.graphics.lerp(c, Color.White, 0.08f)
    return c.toArgb()
}

/** One soft picture of the page behind a panel. Without one the panel is the plain surface it always was. */
@Stable
internal class Frost {
    internal var picture by mutableStateOf<ImageBitmap?>(null)
    internal val shown = Animatable(0f)
    internal var at by mutableStateOf(Offset.Zero)
    internal var screen by mutableStateOf(IntSize.Zero)
    val place: Modifier = Modifier.onGloballyPositioned { if (it.isAttached) at = it.positionOnScreen() }

    fun androidx.compose.ui.graphics.drawscope.DrawScope.behind(base: Color) {
        val p = picture ?: return
        if (screen.width == 0) return
        drawImage(p, dstOffset = IntOffset(-at.x.toInt(), -at.y.toInt()), dstSize = screen, alpha = shown.value, filterQuality = FilterQuality.Low)
        drawRect(base.copy(alpha = 0.35f * shown.value))
    }
}

/** The panels of a TV open in windows of their own, so the page below stands still and one picture of it is enough. */
@Composable
internal fun rememberFrost(): Frost {
    val frost = remember { Frost() }
    val wall = LocalTvWallpaper.current
    val view = androidx.compose.ui.platform.LocalView.current
    val dark = StreamTubeTheme.extra.isDark
    androidx.compose.runtime.LaunchedEffect(wall != null, dark) {
        if (wall == null || view.parent !is androidx.compose.ui.window.DialogWindowProvider) return@LaunchedEffect
        var context = view.context
        while (context is android.content.ContextWrapper && context !is android.app.Activity) context = context.baseContext
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val size = IntSize(window.decorView.width, window.decorView.height)
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        val copy = android.graphics.Bitmap.createBitmap(160, 90, android.graphics.Bitmap.Config.ARGB_8888)
        val done = kotlinx.coroutines.withTimeoutOrNull(250) {
            kotlinx.coroutines.suspendCancellableCoroutine { next ->
                runCatching { android.view.PixelCopy.request(window, copy, { if (next.isActive) next.resumeWith(Result.success(it == android.view.PixelCopy.SUCCESS)) }, android.os.Handler(android.os.Looper.getMainLooper())) }
                    .onFailure { if (next.isActive) next.resumeWith(Result.success(false)) }
            }
        }
        if (done != true) return@LaunchedEffect
        frost.screen = size
        frost.picture = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { softened(copy, 160, 90, dark) }
        frost.shown.animateTo(1f, tween(220))
    }
    return frost
}

/** The colours of the video on Home, which also shine through the bar above it. */
private val air = mutableStateOf<ImageBitmap?>(null)

/** Lets the colours of the chosen video fill the page behind Home, softly and only there. */
@Composable
internal fun TvAmbience(thumbnail: String?) {
    if (LocalTvWallpaper.current == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    val dark = StreamTubeTheme.extra.isDark
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    androidx.compose.runtime.LaunchedEffect(thumbnail, dark) {
        // While the remote runs along a row nothing is fetched.
        kotlinx.coroutines.delay(260)
        val got = if (thumbnail == null) null else runCatching {
            val request = coil3.request.ImageRequest.Builder(context).data(thumbnail).allowHardware(false).size(96, 54).build()
            val image = (coil3.SingletonImageLoader.get(context).execute(request) as? coil3.request.SuccessResult)?.image
            image?.let { i -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { softened(i.toBitmap(96, 54, android.graphics.Bitmap.Config.ARGB_8888), 64, 36, dark) } }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
        picture = got; air.value = got
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { air.value = null } }
    androidx.compose.animation.Crossfade(picture, Modifier.fillMaxSize(), tween(700), label = "air") { p ->
        // It is gone at the foot of the page, where the rows melt into the wallpaper.
        if (p != null) Box(Modifier.fillMaxSize().graphicsLayer(alpha = 0.72f, compositingStrategy = CompositingStrategy.Offscreen).drawBehind {
            drawImage(p, dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1), filterQuality = FilterQuality.Low)
            drawRect(Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black.copy(alpha = 0.8f), 0.9f to Color.Transparent), blendMode = BlendMode.DstIn)
        })
    }
}

/**
 * The light under what the remote is on. There is one for a whole group, and it glides from place to place instead of
 * going out here and on again there. It is only drawn: nothing is measured or built while it moves.
 */
@Stable
internal class TvLens(private val scope: CoroutineScope) {
    internal var host: LayoutCoordinates? = null
    private var owner: Any? = null
    private var at by mutableStateOf(Rect.Zero)
    private var from = Rect.Zero
    private val way = Animatable(1f)
    internal val light = Animatable(0f)

    internal val place: Rect get() = lerp(from, at, way.value)

    private fun boundsOf(c: LayoutCoordinates): Rect? = host?.takeIf { it.isAttached && c.isAttached }?.localBoundingBoxOf(c, false)

    internal fun moved(who: Any, c: LayoutCoordinates) { if (who === owner) boundsOf(c)?.let { at = it } }

    internal fun take(who: Any, c: LayoutCoordinates?) {
        val next = c?.let(::boundsOf) ?: return
        val here = light.value > 0.05f
        from = if (here) place else next
        owner = who; at = next
        scope.launch { way.snapTo(if (here) 0f else 1f); way.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 850f)) }
        scope.launch { light.animateTo(1f, tween(80)) }
    }

    internal fun leave(who: Any) { if (who === owner) { owner = null; scope.launch { light.animateTo(0f, tween(130)) } } }
}

@Composable
internal fun rememberTvLens(): TvLens { val scope = rememberCoroutineScope(); return remember { TvLens(scope) } }

/** The group whose places share [lens]; [corner] is half its height where none is given. */
@Composable
internal fun Modifier.lensHost(lens: TvLens, corner: Dp = Dp.Unspecified): Modifier {
    val lit = MaterialTheme.colorScheme.onSurface
    return onGloballyPositioned { lens.host = it }.drawBehind {
        val a = lens.light.value
        if (a <= 0f) return@drawBehind
        val r = lens.place
        val round = CornerRadius(if (corner == Dp.Unspecified) r.height / 2 else corner.toPx())
        // A soft shade first: the light lies on the glass, not in it.
        drawRoundRect(Color(0xFF0B1B38).copy(alpha = 0.18f * a), r.topLeft + Offset(0f, 2.dp.toPx()), r.size, round)
        drawRoundRect(lit.copy(alpha = a), r.topLeft, r.size, round)
    }
}

/** A place of the group. */
@Composable
internal fun Modifier.lensSpot(lens: TvLens): Modifier {
    val spot = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onGloballyPositioned { spot[0] = it; lens.moved(spot, it) }.onFocusChanged { if (it.isFocused) lens.take(spot, spot[0]) else lens.leave(spot) }
}

/** The writing on a place: it turns with the light that comes to it. */
@Composable
internal fun lensInk(focused: Boolean, rest: Color): Color {
    val on = MaterialTheme.colorScheme.background
    val c by androidx.compose.animation.animateColorAsState(if (focused) on else rest, tween(if (focused) 90 else 110), label = "ink")
    return c
}

/** Lets a picture run out into the wallpaper towards its left and its lower edge, and dims it under the bar. */
internal fun Modifier.runsOut(): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.26f to Color.Black.copy(alpha = 0.06f), 0.42f to Color.Black.copy(alpha = 0.32f), 0.68f to Color.Black.copy(alpha = 0.92f), 1f to Color.Black), blendMode = BlendMode.DstIn)
    drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.85f), 0.5f to Color.Black.copy(alpha = 0.92f), 0.96f to Color.Transparent, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}
