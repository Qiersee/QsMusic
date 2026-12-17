package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.qsmusic.core.model.Source

@Composable
fun PlatformLogo(source: Source, modifier: Modifier = Modifier, size: Dp = 16.dp, color: Color) {
    Canvas(
        modifier
            .size(size)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .semantics { contentDescription = source.label },
    ) {
        val u = this.size.minDimension / 24f
        drawCircle(color, radius = 12f * u, center = Offset(12f * u, 12f * u))
        when (source) {
            Source.Spotify -> spotifyCuts(u)
            Source.Netease -> neteaseCuts(u)
            Source.Kugou -> kugouCuts(u)
            Source.QQ -> qqCuts(u)
            Source.AppleMusic -> appleMusicCuts(u)
            Source.YouTube -> youTubeMusicCuts(u)
            Source.Bilibili -> bilibiliCuts(u)
            Source.Qishui -> qishuiCuts(u)
            Source.Local -> localCuts(u)
        }
    }
}

private fun DrawScope.cut(path: Path, width: Float) = drawPath(
    path,
    Color.Black,
    style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round),
    blendMode = BlendMode.Clear,
)

private fun DrawScope.qishuiCuts(u: Float) {
    drawCircle(Color.Black, radius = 2.6f * u, center = Offset(9.5f * u, 15.8f * u), blendMode = BlendMode.Clear)
    cut(
        Path().apply {
            moveTo(11.6f * u, 15.2f * u)
            lineTo(11.6f * u, 7.6f * u)
            cubicTo(13.6f * u, 7.4f * u, 16.0f * u, 8.2f * u, 17.2f * u, 10.0f * u)
        },
        width = 2.1f * u,
    )
    drawCircle(Color.Black, radius = 1.45f * u, center = Offset(16.2f * u, 14.2f * u), blendMode = BlendMode.Clear)
    drawCircle(Color.Black, radius = 0.95f * u, center = Offset(17.8f * u, 11.8f * u), blendMode = BlendMode.Clear)
}

private fun DrawScope.spotifyCuts(u: Float) {
    fun arc(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, w: Float) = cut(
        Path().apply {
            moveTo(x0 * u, y0 * u)
            quadraticTo(cx * u, cy * u, x1 * u, y1 * u)
        },
        w * u,
    )
    arc(5.4f, 9.0f, 12.2f, 6.2f, 18.7f, 10.0f, 2.1f)
    arc(6.4f, 12.5f, 12.0f, 10.2f, 17.3f, 13.3f, 1.8f)
    arc(7.3f, 15.8f, 11.8f, 14.0f, 16.0f, 16.5f, 1.5f)
}

private fun DrawScope.neteaseCuts(u: Float) {
    val w = 1.75f * u
    drawArc(
        Color.Black,
        startAngle = -62f,
        sweepAngle = -284f,
        useCenter = false,
        topLeft = Offset((12.2f - 6.0f) * u, (13.4f - 6.0f) * u),
        size = Size(12f * u, 12f * u),
        style = Stroke(width = w, cap = StrokeCap.Round),
        blendMode = BlendMode.Clear,
    )
    drawCircle(
        Color.Black,
        radius = 2.3f * u,
        center = Offset(12.6f * u, 13.6f * u),
        style = Stroke(width = w),
        blendMode = BlendMode.Clear,
    )
    cut(
        Path().apply {
            moveTo(14.7f * u, 12.6f * u)
            lineTo(13.3f * u, 5.6f * u)
            quadraticTo(15.4f * u, 4.6f * u, 17.0f * u, 6.6f * u)
        },
        w,
    )
}

private fun DrawScope.kugouCuts(u: Float) {
    val w = 2.2f * u
    cut(
        Path().apply {
            moveTo(8.5f * u, 6.5f * u)
            lineTo(8.5f * u, 17.5f * u)
            moveTo(16.0f * u, 6.8f * u)
            lineTo(9.4f * u, 12.1f * u)
            lineTo(16.3f * u, 17.4f * u)
        },
        w,
    )
}

private fun DrawScope.qqCuts(u: Float) {
    val w = 2.0f * u
    drawCircle(
        Color.Black,
        radius = 2.6f * u,
        center = Offset(10.0f * u, 15.6f * u),
        blendMode = BlendMode.Clear,
    )
    cut(
        Path().apply {
            moveTo(12.2f * u, 15.2f * u)
            lineTo(12.2f * u, 6.8f * u)
            lineTo(17.4f * u, 8.6f * u)
        },
        w,
    )
}

private fun DrawScope.appleMusicCuts(u: Float) {
    val w = 1.9f * u
    drawOval(Color.Black, topLeft = Offset(6.2f * u, 14.6f * u), size = Size(4.4f * u, 3.6f * u), blendMode = BlendMode.Clear)
    drawOval(Color.Black, topLeft = Offset(13.4f * u, 13.0f * u), size = Size(4.4f * u, 3.6f * u), blendMode = BlendMode.Clear)
    cut(
        Path().apply {
            moveTo(10.0f * u, 16.0f * u)
            lineTo(10.0f * u, 7.8f * u)
            lineTo(17.2f * u, 6.2f * u)
            lineTo(17.2f * u, 14.4f * u)
        },
        w,
    )
    cut(Path().apply { moveTo(10.0f * u, 8.6f * u); lineTo(17.2f * u, 7.0f * u) }, 2.6f * u)
}

private fun DrawScope.youTubeMusicCuts(u: Float) {
    drawCircle(
        Color.Black,
        radius = 6.6f * u,
        center = Offset(12f * u, 12f * u),
        style = Stroke(width = 1.6f * u),
        blendMode = BlendMode.Clear,
    )
    drawPath(
        Path().apply {
            moveTo(10.2f * u, 8.9f * u)
            lineTo(15.4f * u, 12f * u)
            lineTo(10.2f * u, 15.1f * u)
            close()
        },
        Color.Black,
        blendMode = BlendMode.Clear,
    )
}

/** Bilibili: small TV outline with two antennae and eyes. */
private fun DrawScope.bilibiliCuts(u: Float) {
    val w = 1.5f * u
    cut(
        Path().apply {
            moveTo(8.6f * u, 6.4f * u)
            lineTo(10.6f * u, 8.6f * u)
            moveTo(15.4f * u, 6.4f * u)
            lineTo(13.4f * u, 8.6f * u)
        },
        w,
    )
    drawRoundRect(
        color = Color.Black,
        topLeft = Offset(5.8f * u, 8.8f * u),
        size = Size(12.4f * u, 9.0f * u),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.4f * u, 2.4f * u),
        style = Stroke(width = w),
        blendMode = BlendMode.Clear,
    )
    cut(
        Path().apply {
            moveTo(9.0f * u, 13.4f * u)
            lineTo(10.6f * u, 12.6f * u)
            moveTo(15.0f * u, 13.4f * u)
            lineTo(13.4f * u, 12.6f * u)
        },
        1.5f * u,
    )
}

/** Local storage: clean folder outline inside circle. */
private fun DrawScope.localCuts(u: Float) {
    cut(
        Path().apply {
            moveTo(6.2f * u, 8.2f * u)
            lineTo(10.0f * u, 8.2f * u)
            lineTo(11.4f * u, 9.8f * u)
            lineTo(17.8f * u, 9.8f * u)
            lineTo(17.8f * u, 16.4f * u)
            lineTo(6.2f * u, 16.4f * u)
            close()
        },
        1.6f * u,
    )
}
