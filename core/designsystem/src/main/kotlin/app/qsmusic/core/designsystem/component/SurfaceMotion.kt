package app.qsmusic.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import android.os.Build
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

object SurfaceMotion {
    val present = spring<Float>(dampingRatio = .89f, stiffness = 430f)
    val dismiss = spring<Float>(dampingRatio = 1f, stiffness = 570f)
    val release = spring<Float>(dampingRatio = .82f, stiffness = 580f)
    val replace = spring<Float>(dampingRatio = 1f, stiffness = 610f)
}

/** Only the changing section may defocus. Never blur the live input or backdrop. */
@Composable
fun Modifier.qsDepthTransition(direction: Float, contentKey: Any?): Modifier {
    if (rememberReducedMotion()) return this
    // Build the new layer at its starting depth before the first draw. A new key cancels the old animation.
    val last = remember { mutableStateOf(contentKey) }
    val progress = remember(contentKey) { Animatable(if (last.value == contentKey) 1f else 0f) }
    LaunchedEffect(progress) {
        last.value = contentKey
        if (progress.value < 1f) progress.animateTo(1f, SurfaceMotion.replace)
    }
    return graphicsLayer {
        val t = progress.value.coerceIn(0f, 1f)
        val remaining = 1f - t
        alpha = t
        translationX = direction * remaining * 16.dp.toPx()
        scaleX = 1f - .035f * remaining
        scaleY = scaleX
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = 4.dp.toPx() * remaining
            renderEffect = if (radius > .5f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }
    }
}

/** All lengths in pixels. Full-width rows should never grow beyond the window. */
internal fun previewScale(width: Float, height: Float, availableWidth: Float, availableHeight: Float): Float {
    if (width <= 0f || height <= 0f || width >= height * 1.6f) return 1f
    return minOf(1.32f, availableWidth / width, availableHeight / height).coerceAtLeast(1f)
}

internal fun previewShift(start: Float, length: Float, scale: Float, low: Float, high: Float): Float {
    val extra = length * (scale - 1f) * .5f
    val min = low + extra - start
    val max = high - (start + length + extra)
    return 0f.coerceIn(min, max.coerceAtLeast(min))
}

fun parseSwatch(input: String): Int? {
    val hex = input.trim().removePrefix("#")
    if (hex.length != 6 || !hex.all { it in "0123456789abcdefABCDEF" }) return null
    return hex.toInt(16) or 0xff000000.toInt()
}

fun swatchHex(argb: Int): String = (argb and 0xffffff).toString(16).padStart(6, '0').uppercase()

