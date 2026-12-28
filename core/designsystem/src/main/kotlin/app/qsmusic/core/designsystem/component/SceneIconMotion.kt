package app.qsmusic.core.designsystem.component

import android.content.res.Resources
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.R
import kotlin.math.PI
import kotlin.math.sin
import org.xmlpull.v1.XmlPullParser

// All scene vectors use one 24-unit path with absolute M contours. Split only the tapped
// resource, so the idle grid still uses cached vector painters and never ticks a clock.
private fun Resources.contours(icon: Int): List<Path> = getXml(icon).use { xml ->
    while (xml.next() != XmlPullParser.END_DOCUMENT) {
        if (xml.eventType == XmlPullParser.START_TAG && xml.name == "path") {
            val data = xml.getAttributeValue("http://schemas.android.com/apk/res/android", "pathData")
            return data.split('M').drop(1).map { PathParser().parsePathString("M" + it.trim()).toPath() }
        }
    }
    emptyList()
}

@Composable
internal fun PresetIcon(icon: Int, ink: Color, tap: Int) {
    val reduced = rememberReducedMotion()
    val modifier = Modifier.size(24.dp)
    val position = remember(icon) { Animatable(0f) }
    var active by remember(icon) { mutableStateOf(false) }
    LaunchedEffect(icon, tap) {
        if (tap == 0 || reduced) return@LaunchedEffect
        active = true
        // A repeated tap completes the current gesture and carries its phase into the next.
        val end = position.value.toInt() + if (position.value % 1f > .12f) 2f else 1f
        val duration = when (icon) {
            R.drawable.ic_scene_soft, R.drawable.ic_scene_vinyl, R.drawable.ic_scene_slowed -> 780
            R.drawable.ic_scene_faster, R.drawable.ic_scene_video, R.drawable.ic_scene_deep -> 500
            else -> 640
        }
        position.animateTo(end, tween(duration, easing = LinearEasing))
        position.snapTo(0f)
        active = false
    }
    if (!active || reduced) {
        Icon(painterResource(icon), null, modifier, tint = ink)
        return
    }
    val resources = LocalResources.current
    val paths = remember(icon, resources) { resources.contours(icon) }
    Canvas(modifier) {
        scale(size.width / 24f, size.height / 24f, Offset.Zero) {
            drawScene(icon, paths, ink, position.value % 1f)
        }
    }
}

private val sceneStroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private fun Float.section(from: Float, to: Float): Float {
    val t = ((this - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun DrawScope.drawScene(icon: Int, paths: List<Path>, ink: Color, t: Float) {
    fun beat(start: Float = 0f, end: Float = 1f): Float =
        sin(PI * t.section(start, end)).toFloat().coerceAtLeast(0f)
    val pulse = beat()
    val center = Offset(12f, 12f)
    fun part(i: Int, pivot: Offset = center, sx: Float = 1f, sy: Float = sx,
             x: Float = 0f, y: Float = 0f, turn: Float = 0f, opacity: Float = 1f) {
        val path = paths.getOrNull(i) ?: return
        withTransform({
            translate(x, y)
            rotate(turn, pivot)
            scale(sx, sy, pivot)
        }) { drawPath(path, ink, alpha = opacity, style = sceneStroke) }
    }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, alpha: Float = 1f) {
        drawLine(ink, Offset(x1, y1), Offset(x2, y2), 1.7f, cap = StrokeCap.Round, alpha = alpha)
    }
    when (icon) {
        R.drawable.ic_scene_room -> { // Five meters ripple between fixed walls.
            for (i in 0..2) part(i)
            for (i in 3..7) {
                val start = (i - 3) * .095f
                part(i, sy = 1f + (if (i == 5) 10f else 1.3f) * beat(start, start + .54f))
            }
        }
        R.drawable.ic_scene_hall -> { // A stage impulse travels through the two arches.
            part(0)
            val stage = Offset(12f, 16f)
            part(3, stage, sy = 1f + .55f * beat(0f, .42f))
            part(4, stage, sy = 1f + 1.3f * beat(.05f, .48f))
            part(2, stage, 1f + .38f * beat(.12f, .75f))
            part(1, stage, 1f + .18f * beat(.32f, 1f))
        }
        R.drawable.ic_scene_air -> {
            part(0, Offset(10f, 12f), 1f - .27f * beat(0f, .63f), turn = 90f * t.section(0f, .88f) * pulse)
            for (i in 1..2) part(i, Offset(18.5f, 5.5f), 1f + .44f * beat(.16f, .76f), turn = 90f * t.section(.1f, .76f))
            for (i in 3..4) part(i, Offset(18f, 18.5f), 1f + .6f * beat(.34f, 1f), turn = -90f * t.section(.34f, 1f))
        }
        R.drawable.ic_scene_echo -> {
            part(0, sy = 1f + .8f * beat(0f, .4f))
            for (i in 1..3) {
                val wave = beat(.16f * i - .1f, .16f * i + .52f)
                part(i, sy = 1f + .2f * wave, x = 1.4f * wave, opacity = 1f - .57f * wave)
            }
        }
        R.drawable.ic_scene_warm -> {
            part(0)
            part(1, Offset(12f, 13f), sy = 1f - .78f * beat(0f, .56f), y = -1.25f * beat(.32f, .92f))
            for (i in 2..4) part(i, Offset(12f, 13f), 1f - .32f * beat(0f, .54f), opacity = 1f - beat(0f, .6f))
            part(5, sx = 1f - .55f * pulse)
        }
        R.drawable.ic_scene_clear -> { // The diamond turns edge-on, then the facets catch light.
            val angle = 1f - .85f * beat(0f, .8f)
            part(0, sx = angle, sy = 1f)
            part(1, sx = angle, sy = 1f, y = 2f * pulse)
            for (i in 2..3) part(i, sx = angle, sy = 1f, opacity = 1f - beat(.08f * i, .75f))
            val flash = beat(.55f, 1f)
            line(19f - 2f * flash, 4f, 19f + 2f * flash, 4f, flash)
            line(19f, 4f - 2f * flash, 19f, 4f + 2f * flash, flash)
        }
        R.drawable.ic_scene_bass -> {
            val hit = beat(0f, .46f) + .66f * beat(.46f, 1f)
            part(0, sx = 1f + .16f * hit)
            part(1, sx = 1f - .25f * hit)
            for (i in 2..3) part(i, y = 1.6f * hit)
        }
        R.drawable.ic_scene_presence -> {
            part(0, Offset(12f, 14f), sy = 1f - .23f * beat(0f, .48f))
            for (i in 1..3) part(i)
            val shine = beat(.2f, 1f)
            for (i in 4..5) part(i, Offset(19f, 5f), 1f + .52f * shine, turn = 180f * t.section(.2f, 1f))
            for (i in 0..2) line(10.5f, 6f + 2 * i, 13.5f, 6f + 2 * i, beat(.22f + .09f * i, .83f + .08f * i))
        }
        R.drawable.ic_scene_close -> {
            part(0, Offset(7f, 17f), turn = -8f * pulse)
            part(1, Offset(11f, 12f), 1f - .46f * beat(.28f, 1f))
            for (i in 0..1) {
                val near = t.section(i * .18f, .72f + i * .18f)
                val x = 22f - 4f * near
                line(x, 9f + near, x, 14f - near, beat(i * .18f, .72f + i * .18f))
            }
        }
        R.drawable.ic_scene_soft -> { // Fold to the stem, grow the leaf, then unfold the vein.
            val stem = Offset(3f, 21f)
            val bud = 1f - t.section(0f, .25f)
            val growth = .12f + .88f * (bud + t.section(.25f, .88f)) + .045f * beat(.68f, 1f)
            part(0, stem, growth, turn = 22f * (1f - growth))
            part(1, stem, .12f + .88f * (bud + t.section(.26f, .9f)))
            part(2, stem, growth, opacity = bud + t.section(.65f, 1f))
        }
        R.drawable.ic_scene_surround -> {
            val angle = 180f * t.section(0f, 1f)
            for (i in 0..5) part(i, turn = angle)
            part(6, sx = 1f - .3f * pulse)
        }
        R.drawable.ic_scene_chorus -> {
            // The two voices draw together, then separate in opposite phase.
            val sway = sin(4.0 * PI * t).toFloat() * pulse
            part(0, Offset(12f, 9f), sy = 1f + .5f * sway, y = 2.75f * pulse)
            part(1, Offset(12f, 16f), sy = 1f - .5f * sway, y = -2.75f * pulse)
        }
        R.drawable.ic_scene_live -> {
            for (i in 0..3) part(i, sx = 1f + .25f * beat(.2f, .91f))
            part(4, sy = 1f + .95f * beat(0f, .54f) + .5f * beat(.54f, 1f))
        }
        R.drawable.ic_scene_vinyl -> {
            part(0)
            part(1)
            for (i in 2..3) part(i, turn = 360f * t.section(0f, 1f))
        }
        R.drawable.ic_scene_tape -> {
            part(0)
            part(1)
            part(4)
            // Wind the tape onto the second spool.
            for (i in 0..1) {
                val hub = Offset(8f + 8 * i, 10f)
                val radius = 1f + .39f * (if (i == 0) -1 else 1) * pulse
                part(2 + i, hub, radius, y = 2f * (radius - 1f))
                rotate(360f * t.section(0f, 1f), hub) {
                    line(hub.x, 10f, hub.x + 1.5f, 10f, pulse)
                }
            }
        }
        R.drawable.ic_scene_lofi -> {
            val heights = floatArrayOf(13f, 8f, 4f, 10f, 19f, 15f, 11f)
            val steps = Path()
            var x = 2f
            for (i in heights.indices) {
                val y = heights[i] + (12f - heights[i]) * beat(i * .075f, .55f + i * .075f)
                if (i == 0) steps.moveTo(x, y) else steps.lineTo(x, y)
                x = minOf(22f, x + 3f)
                steps.lineTo(x, y)
            }
            drawPath(steps, ink, style = sceneStroke)
        }
        R.drawable.ic_scene_video -> {
            part(0)
            clipRect(5f, 3f, 19f, 21f) {
                val slide = t.section(.06f, .91f) * 16f
                part(1, y = -slide)
                part(1, y = 16f - slide)
            }
        }
        R.drawable.ic_scene_slowed -> {
            part(0)
            part(1, turn = -360f * t.section(0f, 1f))
            for (i in 2..3) part(i, x = -1f * beat(.1f, .58f), y = -1f * beat(.1f, .58f))
        }
        R.drawable.ic_scene_faster -> {
            part(0, x = 3.4f * beat(.12f, .92f))
            part(1, x = 2.6f * beat(0f, .78f))
        }
        R.drawable.ic_scene_deep -> {
            part(0, y = 3.5f * beat(0f, .58f))
            part(1, y = 2.7f * beat(.16f, .74f))
            part(2, sx = 1f + 1.45f * beat(.35f, 1f), sy = 1f)
        }
        else -> paths.indices.forEach { part(it) }
    }
}
