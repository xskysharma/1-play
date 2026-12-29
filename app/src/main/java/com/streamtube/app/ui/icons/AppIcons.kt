package com.streamtube.app.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** The app's navigation icons. */
object AppIcons {
    /** Shorts: a portrait video card with a play mark, and the next card peeking out behind it. */
    val Shorts: ImageVector by lazy { shorts(filled = true) }
    val ShortsOutlined: ImageVector by lazy { shorts(filled = false) }
    // The dock has one thin, rounded outline per destination.
    val DockShorts by lazy {
        icon("DockShorts") { ink ->
            line(ink) {
                moveTo(17.7f, 10f)
                curveTo(21.9f, 7f, 18.5f, 0.6f, 13.9f, 3f)
                lineTo(6.9f, 6.7f)
                curveTo(3.9f, 8.4f, 4.1f, 12.6f, 6.5f, 14.1f)
                curveTo(2.3f, 17.1f, 5.7f, 23.5f, 10.3f, 21.1f)
                lineTo(17.3f, 17.4f)
                curveTo(20.3f, 15.7f, 20.1f, 11.5f, 17.7f, 10f)
                close()
            }
            path(fill = ink) { moveTo(10.3f, 8.9f); lineTo(15.6f, 12f); lineTo(10.3f, 15.1f); close() }
        }
    }
    val DockAdd by lazy {
        icon("DockAdd") { ink ->
            line(ink) {
                moveTo(12f, 2.5f)
                arcToRelative(9.5f, 9.5f, 0f, true, true, 0f, 19f)
                arcToRelative(9.5f, 9.5f, 0f, true, true, 0f, -19f)
                close()
                moveTo(8f, 12f); horizontalLineTo(16f)
                moveTo(12f, 8f); verticalLineTo(16f)
            }
        }
    }
    val Home: ImageVector by lazy { home(filled = true) }
    val HomeOutlined: ImageVector by lazy { home(filled = false) }
    val Subs: ImageVector by lazy { subs(filled = true) }
    val SubsOutlined: ImageVector by lazy { subs(filled = false) }
    val Library: ImageVector by lazy { you(filled = true) }
    val LibraryOutlined: ImageVector by lazy { you(filled = false) }
    val Download by lazy {
        icon("DownloadTray") { ink ->
            line(ink) {
                moveTo(12f, 3f); verticalLineTo(14.5f)
                moveTo(7.5f, 10f); lineTo(12f, 14.5f); lineTo(16.5f, 10f)
                moveTo(3f, 14f); verticalLineTo(17f)
                curveTo(3f, 19f, 4f, 20f, 6f, 20f); horizontalLineTo(18f)
                curveTo(20f, 20f, 21f, 19f, 21f, 17f); verticalLineTo(14f)
            }
        }
    }
    val Voice by lazy { voice() }
    val SearchBold by lazy { search() }
    // A wider silhouette gives the floating controls contrast over bright video art.
    internal val VoiceShadow by lazy { voice(3.6f) }
    internal val SearchShadow by lazy { search(3.6f) }
}

/** One hand for all of them: round ends, a line of 1.9, and the chosen place filled in. */
private fun icon(name: String, build: ImageVector.Builder.(SolidColor) -> Unit): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply { build(SolidColor(Color.Black)) }.build()

private fun ImageVector.Builder.line(ink: SolidColor, filled: Boolean = false, build: PathBuilder.() -> Unit) =
    path(fill = if (filled) ink else null, stroke = ink, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathFillType = PathFillType.EvenOdd, pathBuilder = build)

private fun home(filled: Boolean) = icon(if (filled) "HomeFilled" else "HomeOutlined") { ink ->
    line(ink, filled) {
        moveTo(3.6f, 10.9f); lineTo(10.7f, 4.4f); curveTo(11.4f, 3.7f, 12.6f, 3.7f, 13.3f, 4.4f); lineTo(20.4f, 10.9f)
        moveTo(20.4f, 10.9f); lineTo(20.4f, 10.9f)
        close()
    }
    line(ink, filled) {
        moveTo(5.4f, 9.6f); verticalLineTo(18.3f); curveTo(5.4f, 19.5f, 6.3f, 20.4f, 7.5f, 20.4f); horizontalLineTo(9.7f)
        verticalLineTo(15.6f); curveTo(9.7f, 14.9f, 10.2f, 14.4f, 10.9f, 14.4f); horizontalLineTo(13.1f); curveTo(13.8f, 14.4f, 14.3f, 14.9f, 14.3f, 15.6f)
        verticalLineTo(20.4f); horizontalLineTo(16.5f); curveTo(17.7f, 20.4f, 18.6f, 19.5f, 18.6f, 18.3f); verticalLineTo(9.6f)
        if (filled) close()
    }
}

private fun subs(filled: Boolean) = icon(if (filled) "SubsFilled" else "SubsOutlined") { ink ->
    line(ink) { moveTo(7.6f, 3.4f); horizontalLineTo(16.4f) }
    line(ink) { moveTo(5.4f, 6.5f); horizontalLineTo(18.6f) }
    line(ink, filled) {
        moveTo(6.2f, 9.8f); horizontalLineTo(17.8f); curveTo(19.4f, 9.8f, 20.6f, 11f, 20.6f, 12.6f); verticalLineTo(17.8f)
        curveTo(20.6f, 19.4f, 19.4f, 20.6f, 17.8f, 20.6f); horizontalLineTo(6.2f); curveTo(4.6f, 20.6f, 3.4f, 19.4f, 3.4f, 17.8f); verticalLineTo(12.6f)
        curveTo(3.4f, 11f, 4.6f, 9.8f, 6.2f, 9.8f); close()
        if (filled) { moveTo(10.4f, 12.9f); lineTo(14.6f, 15.2f); lineTo(10.4f, 17.5f); close() }
    }
    if (!filled) path(fill = ink) { moveTo(10.3f, 12.7f); lineTo(14.8f, 15.2f); lineTo(10.3f, 17.7f); close() }
}

private fun you(filled: Boolean) = icon(if (filled) "YouFilled" else "YouOutlined") { ink ->
    line(ink, filled) { moveTo(12f, 3.6f); arcToRelative(4.1f, 4.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 0f, dy1 = 8.2f); arcToRelative(4.1f, 4.1f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 0f, dy1 = -8.2f); close() }
    line(ink, filled) { moveTo(4.4f, 19.2f); curveTo(5f, 16.4f, 8.1f, 14.6f, 12f, 14.6f); curveTo(15.9f, 14.6f, 19f, 16.4f, 19.6f, 19.2f); curveTo(19.7f, 19.9f, 19.2f, 20.4f, 18.5f, 20.4f); horizontalLineTo(5.5f); curveTo(4.8f, 20.4f, 4.3f, 19.9f, 4.4f, 19.2f); close() }
}

private fun voice(width: Float = 1.85f) = icon("Voice") { ink ->
    path(fill = ink, stroke = ink, strokeLineWidth = width) {
        roundRect(9.6f, 2.9f, 4.8f, 10.5f, 2.4f)
    }
    path(stroke = ink, strokeLineWidth = width, strokeLineCap = StrokeCap.Round) {
        moveTo(5.5f, 10.6f)
        curveTo(5.5f, 19.3f, 18.5f, 19.3f, 18.5f, 10.6f)
        moveTo(12f, 17.2f); verticalLineTo(21.2f)
        moveTo(9.5f, 21.2f); horizontalLineTo(14.5f)
    }
}

private fun search(width: Float = 1.9f) = icon("Search") { ink ->
    path(stroke = ink, strokeLineWidth = width, strokeLineCap = StrokeCap.Round) {
        moveTo(10.3f, 3f)
        arcToRelative(7.3f, 7.3f, 0f, true, true, 0f, 14.6f)
        arcToRelative(7.3f, 7.3f, 0f, true, true, 0f, -14.6f)
        close()
        moveTo(15.55f, 15.55f); lineTo(21f, 21f)
    }
}

private fun shorts(filled: Boolean): ImageVector =
    ImageVector.Builder(if (filled) "ShortsFilled" else "ShortsOutlined", 24.dp, 24.dp, 24f, 24f).apply {
        val ink = SolidColor(Color.Black)
        // The next card, peeking out above and to the right.
        path(stroke = ink, strokeLineWidth = 1.9f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(8.6f, 2.6f)
            horizontalLineTo(17.2f)
            arcTo(2.4f, 2.4f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 19.6f, y1 = 5f)
            verticalLineTo(16.4f)
        }
        if (filled) {
            // Solid card with the play mark cut out.
            path(fill = ink, pathFillType = PathFillType.EvenOdd) {
                roundRect(3.6f, 6f, 12.6f, 16.4f, 2.8f)
                playMark()
            }
        } else {
            path(stroke = ink, strokeLineWidth = 1.9f, strokeLineJoin = StrokeJoin.Round) {
                roundRect(4.55f, 6.95f, 10.7f, 14.5f, 2.2f)
            }
            path(fill = ink, stroke = ink, strokeLineWidth = 0.8f, strokeLineJoin = StrokeJoin.Round) { playMark() }
        }
    }.build()

private fun PathBuilder.playMark() {
    moveTo(8.3f, 10.9f)
    lineTo(12.9f, 14.2f)
    lineTo(8.3f, 17.5f)
    close()
}

private fun PathBuilder.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
    moveTo(x + r, y)
    horizontalLineTo(x + w - r)
    arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = x + w, y1 = y + r)
    verticalLineTo(y + h - r)
    arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = x + w - r, y1 = y + h)
    horizontalLineTo(x + r)
    arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = x, y1 = y + h - r)
    verticalLineTo(y + r)
    arcTo(r, r, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = x + r, y1 = y)
    close()
}
