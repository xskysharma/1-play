package com.streamtube.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.streamtube.app.ui.LocalSettings
import com.streamtube.app.ui.LocalTelevision
import com.streamtube.app.ui.NavigationStyle
import com.streamtube.app.ui.theme.StreamTubeTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Bends the picture under a pane towards its edge, parts its colours a little there, and lights the rim,
 * as thick glass does. It works on the pane's own small, already blurred picture, so it costs one more
 * pass over that and nothing else.
 */
internal const val LENS = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float rim;
uniform float bend;
uniform float dark;
uniform float navigation;

half4 lensColor(half4 c) {
    half grey = dot(c.rgb, half3(0.2126, 0.7152, 0.0722));
    half3 vivid = clamp(mix(half3(grey), c.rgb, half(1.4)), half3(0.0), half3(c.a));
    return half4(mix(c.rgb, vivid, half(navigation)), c.a);
}

float box(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

half4 main(float2 at) {
    float2 b = size * 0.5;
    float2 p = at - b;
    float d = box(p, b, radius);
    if (d <= -rim) return lensColor(content.eval(at));
    float slope = 1.0 - clamp(-d / rim, 0.0, 1.0);
    float2 e = float2(1.0, 0.0);
    float2 n = float2(box(p + e.xy, b, radius) - box(p - e.xy, b, radius), box(p + e.yx, b, radius) - box(p - e.yx, b, radius));
    n = n / max(length(n), 0.0001);
    float lift = 1.0 - sqrt(max(1.0 - slope * slope, 0.0));
    float2 by = -n * lift * bend;
    half4 c = content.eval(clamp(at + by, float2(0.5), size - 0.5));
    c.r = content.eval(clamp(at + by * 1.10, float2(0.5), size - 0.5)).r;
    c.b = content.eval(clamp(at + by * 0.90, float2(0.5), size - 0.5)).b;
    float edge = smoothstep(0.80, 1.0, slope);
    float lit = pow(abs(dot(n, normalize(float2(-0.55, -0.85)))), 2.5);
    c.rgb += half3(edge * (0.05 + 0.26 * lit) * mix(0.6, 1.0, dark));
    return lensColor(half4(clamp(c.rgb, half3(0.0), half3(c.a)), c.a));
}
"""

@RequiresApi(33)
internal fun lensEffect(width: Float, height: Float, radius: Float, density: Float, dark: Boolean, s: RuntimeShader = RuntimeShader(LENS), navigation: Boolean = false): RenderEffect {
    s.setFloatUniform("size", width, height)
    s.setFloatUniform("radius", radius.coerceAtMost(minOf(width, height) / 2))
    // Refract a narrow band around a capsule, keeping the center undistorted.
    // Both values shrink with the capsule during a collapse.
    val band = if (navigation) minOf(radius * 0.55f, 12f * density, minOf(width, height) * 0.28f).coerceAtLeast(1f)
        else minOf(radius * 0.36f, 9f * density, minOf(width, height) * 0.2f).coerceAtLeast(1f)
    s.setFloatUniform("navigation", if (navigation) 1f else 0f)
    s.setFloatUniform("rim", band)
    s.setFloatUniform("bend", band * (if (navigation) 0.98f else 0.76f))
    s.setFloatUniform("dark", if (dark) 1f else 0f)
    return RenderEffect.createRuntimeShaderEffect(s, "content")
}

/** How much of its own colour the clear glass has: enough for white or black writing over any picture, see GlassTest. */
internal fun liquidTint(look: String, writing: Boolean = true) = if (writing) when (look) { "clear" -> 0.76f; "solid" -> 0.90f; else -> 0.80f }
    // Large marks alone need less behind them than words do, so the page shows through far more.
    else when (look) { "clear" -> 0.52f; "solid" -> 0.82f; else -> 0.60f }

/** The chosen place in a bar: a veil of the text colour and one of the accent, which fades towards the foot. */
internal fun beadInk() = 0.06f
internal fun beadAccent(dark: Boolean) = if (dark) 0.16f else 0.14f

internal fun liquidBase(dark: Boolean) = if (dark) Color(0xFF15161B) else Color(0xFFF7F7FA)

/** Navigation is its own material: always neutral graphite with white symbols, even on a light page.
 * Keep this separate from page glass, both visually and to avoid drawing an unnecessary backdrop.
 */
internal object NavigationChrome {
    val base = Color(NavigationStyle.baseArgb)
    val solid = Color(NavigationStyle.solidArgb)
    val lensTop = Color(NavigationStyle.selectionTopArgb)
    val lensBottom = Color(NavigationStyle.selectionBottomArgb)
    fun tint(writing: Boolean) = NavigationStyle.tint(writing)
    fun rim(glass: Boolean, light: Boolean = false) = Brush.linearGradient(
        if (light) listOf(Color.White.copy(alpha = if (glass) 0.96f else 0.65f),
            Color.White.copy(alpha = 0.40f), Color(0xFF5C6575).copy(alpha = if (glass) 0.28f else 0.16f),
            Color.White.copy(alpha = if (glass) 0.92f else 0.48f))
        else listOf(Color.White.copy(alpha = if (glass) 0.54f else 0.28f),
            Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.035f),
            Color.Black.copy(alpha = 0.34f), Color.White.copy(alpha = if (glass) 0.38f else 0.17f))
    )
}

/** The same captured scroll content is shared by the top and bottom controls.
 * Null on playback, old/low-memory hardware and when navigation glass is off. */
internal val LocalNavigationBackdrop = staticCompositionLocalOf<HazeState?> { null }

@Composable
internal fun mobileNavigationPalette(): NavigationStyle.MobilePalette =
    NavigationStyle.dockPalette(MaterialTheme.colorScheme.background.luminance() < 0.5f, LocalSettings.current.amoled)

@Composable
internal fun adaptiveNavigationInk(): Color =
    if (MaterialTheme.colorScheme.background.luminance() > .179f) Color.Black else Color.White

@Composable
internal fun adaptiveNavigationSelection(): Brush {
    val ink = adaptiveNavigationInk()
    return remember(ink) {
        Brush.verticalGradient(0f to ink.copy(alpha = .20f), .62f to ink.copy(alpha = .07f), 1f to ink.copy(alpha = .13f))
    }
}

@Composable
internal fun adaptiveSelectionRim(): Brush = remember {
    Brush.verticalGradient(listOf(Color.White.copy(alpha = .58f), Color.Black.copy(alpha = .17f), Color.White.copy(alpha = .22f)))
}

/** Matching rounded surface when a real backdrop cannot be sampled (TV,
 * reduced-cost fallback, or explicitly solid navigation). No extra blur layer. */
@Composable
internal fun Modifier.navigationSurface(shape: Shape, glass: Boolean, adaptivePhone: Boolean = false): Modifier {
    val mobile = !LocalTelevision.current
    if (adaptivePhone) return clearEdge(shape)
    val palette: NavigationStyle.MobilePalette? = null
    val face = remember(glass, mobile, palette) {
        if (glass) Brush.verticalGradient(if (palette != null) listOf(Color(palette.top), Color(palette.middle), Color(palette.bottom))
        else if (mobile) listOf(
            Color(NavigationStyle.mobileSurfaceTopArgb), Color(NavigationStyle.mobileSurfaceMiddleArgb), Color(NavigationStyle.mobileSurfaceBottomArgb)
        ) else listOf(
            Color(NavigationStyle.surfaceTopArgb), Color(NavigationStyle.surfaceMiddleArgb), Color(NavigationStyle.surfaceBottomArgb)
        )) else {
            val solid = if (palette != null) Color(palette.solid) else if (mobile) Color(NavigationStyle.mobileSolidArgb) else NavigationChrome.solid
            Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(solid, Color.White, 0.055f), solid, androidx.compose.ui.graphics.lerp(solid, Color.Black, 0.12f)))
        }
    }
    val rim = remember(glass, mobile, palette) { NavigationChrome.rim(glass, palette?.dark == false) }
    return background(face, shape).border(1.dp, rim, shape)
}

/** One pane of clear glass over what [state] sees. Only the glass: what stands on it is drawn on top, unbent. */
@Composable
fun LiquidPane(state: HazeState, shape: Shape, corner: Dp, modifier: Modifier = Modifier, sees: Boolean = true, writing: Boolean = true, navigation: Boolean = false, adaptivePhone: Boolean = false) {
    // A solid navigation preference must never make the pill itself disappear.
    // Page glass and its look do not change the independent navigation material.
    val settings = LocalSettings.current
    if (navigation && (!settings.glassBar || !sees)) {
        Box(modifier.navigationSurface(shape, settings.glassBar, adaptivePhone))
        return
    }
    if (!navigation && !settings.glassTheme) {
        Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        return
    }
    val look = settings.glassLook
    val palette = if (navigation && adaptivePhone && !LocalTelevision.current) mobileNavigationPalette() else null
    val dark = palette?.dark ?: (navigation || MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val accent = StreamTubeTheme.extra.glow.last()
    // Android 13 brought the shaders. A driver that refuses this one gets the plain frosted glass.
    val lens = remember(dark) { if (Build.VERSION.SDK_INT >= 33) Lens(dark) else null }
    val mobileNavigation = navigation && !LocalTelevision.current
    val base = if (palette != null) Color(palette.base) else if (mobileNavigation) Color(NavigationStyle.mobileBaseArgb) else if (navigation) NavigationChrome.base else liquidBase(dark)
    val rim = remember(dark, accent, lens, navigation, palette) {
        if (navigation) NavigationChrome.rim(true, palette?.dark == false)
        else if (dark) Brush.linearGradient(listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.22f)))
        else Brush.linearGradient(listOf(Color.White, Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.06f), Color.White.copy(alpha = 0.9f)))
    }
    Box(modifier.border(0.8.dp, rim, shape).clip(shape)) {
        if (!sees) Box(Modifier.matchParentSize().background(if (navigation) base.copy(alpha = 0.89f) else base))
        else Box(
            Modifier.matchParentSize()
                .graphicsLayer {
                    if (lens != null && Build.VERSION.SDK_INT >= 33) renderEffect = lens.at(size.width, size.height, corner.toPx(), density)
                }
                .hazeEffect(state) {
                    // Keep the underlying thumbnail colours distinct, especially in
                    // the icon-only dock. Labelled panes use a deeper frost.
                    blurRadius = if (navigation && !writing) 4.dp else if (navigation) 8.dp else if (writing) 7.dp else 5.dp
                    noiseFactor = 0f
                    inputScale = dev.chrisbanes.haze.HazeInputScale.Fixed(0.5f)
                    backgroundColor = base
                    tints = listOf(HazeTint(base.copy(alpha = if (palette != null) palette.tint(writing) else if (mobileNavigation) NavigationStyle.mobileTint(writing) else if (navigation) NavigationChrome.tint(writing) else liquidTint(look, writing))))
                    fallbackTint = HazeTint(if (palette != null) Color(palette.middle) else if (mobileNavigation) Color(NavigationStyle.mobileSurfaceMiddleArgb) else if (navigation) Color(NavigationStyle.surfaceMiddleArgb) else base.copy(alpha = 0.95f))
                },
        )
        val polish = remember(navigation, dark) {
            if (navigation) Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.07f),
                0.34f to Color.White.copy(alpha = 0.015f),
                0.58f to Color.Transparent,
                0.92f to Color.Black.copy(alpha = 0.09f),
                1f to Color.White.copy(alpha = 0.05f),
            ) else Brush.verticalGradient(0f to Color.White.copy(alpha = if (dark) 0.07f else 0.5f), 0.5f to Color.Transparent)
        }
        Box(Modifier.matchParentSize().background(polish))
    }
}

/** Keeps the effect of one pane, made anew only when the pane changes its size. */
@RequiresApi(33)
internal class Lens(private val dark: Boolean, private val navigation: Boolean = false) {
    // A dock resize changes the uniforms, never the program. Avoid a compilation per animation frame.
    private val shader by lazy { runCatching { RuntimeShader(LENS) }.getOrNull() }
    private var width = -1f
    private var height = -1f
    private var radius = -1f
    private var scale = -1f
    private var made: androidx.compose.ui.graphics.RenderEffect? = null

    fun at(w: Float, h: Float, r: Float, density: Float): androidx.compose.ui.graphics.RenderEffect? {
        if (w < 1f || h < 1f) return null
        val program = shader ?: return null
        if (w != width || h != height || r != radius || density != scale) {
            width = w
            height = h
            radius = r
            scale = density
            made = runCatching { lensEffect(w, h, r, density, dark, program, navigation).asComposeRenderEffect() }.getOrNull()
        }
        return made
    }
}

/** Clear glass on the page itself, where nothing moves behind it: a light body and the same rim, without a blur. */
@Composable
fun Modifier.capsule(shape: Shape = androidx.compose.foundation.shape.CircleShape): Modifier {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val ink = if (dark) Color.White else Color.Black
    val body = remember(dark) { Brush.verticalGradient(listOf(ink.copy(alpha = if (dark) 0.13f else 0.05f), ink.copy(alpha = if (dark) 0.07f else 0.03f))) }
    val rim = remember(dark) { Brush.linearGradient(listOf(ink.copy(alpha = if (dark) 0.30f else 0.14f), ink.copy(alpha = 0.06f), ink.copy(alpha = if (dark) 0.18f else 0.10f))) }
    return clip(shape).background(body).border(0.8.dp, rim, shape)
}
