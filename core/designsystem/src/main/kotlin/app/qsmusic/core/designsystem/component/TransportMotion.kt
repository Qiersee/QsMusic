package app.qsmusic.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import app.qsmusic.core.designsystem.R

private fun smooth(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// A 24-unit viewport shared with ic_next. Mirror the entire sequence for previous.
internal fun triangleCenter(slot: Int, progress: Float): Float =
    7f + 10f * (slot + smooth(progress / .84f)) +
        1.12f * smooth((progress - .44f) / .31f) * (1f - smooth((progress - .75f) / .25f))

internal fun triangleScale(slot: Int, progress: Float): Float = when (slot) {
    1 -> 1f - smooth(progress / .48f)
    -1 -> smooth((progress - .20f) / .56f) *
        (1.12f - .12f * smooth((progress - .76f) / .24f))
    else -> 1f - .12f * smooth(progress / .36f) * (1f - smooth((progress - .36f) / .51f))
}

@Composable
fun SkipGlyph(previous: Boolean, clicks: Int, motion: Boolean, modifier: Modifier, tint: Color = Color.White) {
    val travel = remember { Animatable(1f) }
    LaunchedEffect(clicks, motion) {
        if (!motion || clicks == 0) travel.snapTo(1f) else {
            travel.snapTo(0f)
            travel.animateTo(1f, tween(450, easing = LinearEasing))
        }
    }
    val triangle = remember {
        Path().apply {
            moveTo(11.35f, 10.75f)
            lineTo(3.8f, 6.35f)
            cubicTo(2.85f, 5.8f, 1.75f, 6.48f, 1.75f, 7.58f)
            lineTo(1.75f, 16.42f)
            cubicTo(1.75f, 17.52f, 2.85f, 18.2f, 3.8f, 17.65f)
            lineTo(11.35f, 13.25f)
            cubicTo(12.28f, 12.7f, 12.28f, 11.3f, 11.35f, 10.75f)
            close()
        }
    }
    Canvas(modifier) {
        val t = travel.value
        val unit = size.minDimension / 24f
        translate(left = if (previous) size.width else 0f) {
            scale(if (previous) -unit else unit, unit, Offset.Zero) {
                for (slot in -1..1) {
                    val factor = triangleScale(slot, t)
                    if (factor <= 0f) continue
                    translate(left = triangleCenter(slot, t) - 7f) {
                        scale(factor, pivot = Offset(7f, 12f)) {
                            drawPath(triangle, tint, alpha = if (slot == 0) 1f else factor.coerceAtMost(1f))
                        }
                    }
                }
            }
        }
    }
}

internal fun playbackScale(t: Float): Float = when {
    t < .26f -> 1f - .89f * smooth(t / .26f)
    t < .63f -> .11f + 1.04f * smooth((t - .26f) / .37f)
    t < .85f -> 1.15f - .19f * smooth((t - .63f) / .22f)
    else -> .96f + .04f * smooth((t - .85f) / .15f)
}

@Composable
fun PlaybackGlyph(playing: Boolean, motion: Boolean, modifier: Modifier, tint: Color = Color.White) {
    var shown by remember { mutableStateOf(playing) }
    val phase = remember { Animatable(1f) }
    LaunchedEffect(playing, motion) {
        if (!motion || shown == playing) {
            shown = playing
            phase.snapTo(1f)
        } else {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(460, easing = LinearEasing)) {
                if (value >= .26f) shown = playing
            }
            shown = playing
        }
    }
    Icon(painterResource(if (shown) R.drawable.ic_pause else R.drawable.ic_play), null,
        modifier.graphicsLayer {
            val factor = playbackScale(phase.value)
            scaleX = factor
            scaleY = factor
            alpha = (.28f + factor).coerceAtMost(1f)
        }, tint = tint)
}
