package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.kyant.shapes.Capsule
import androidx.compose.ui.graphics.Color

val LocalGlassLevel = staticCompositionLocalOf { 1 }

// Glasmio's navigation material builds its own fill from diffusion. Container
// alpha alone only controls the fallback fill on some render paths.
fun glassDiffusion(level: Int): Float = when (level) {
    0 -> .08f
    2 -> .94f
    else -> .5f
}

// Glasmio defaults to 1.25 for the container and 1 for material paint.
// Change just the material, never the foreground or its touch feedback.
internal fun glassContainerMultiplier(level: Int) = when (level) {
    0 -> .45f
    2 -> 1.8f
    else -> 1.25f
}

internal fun glassPaintAlpha(level: Int) = if (level == 0) .52f else 1f

internal fun Modifier.tintNavigationGlass(level: Int, dark: Boolean): Modifier =
    if (level == 2) background(if (dark) Color(0xAA3A3A42) else Color(0xB3FFFFFF), Capsule()) else this

internal fun Color.glassTone(level: Int): Color {
    if (alpha == 0f) return this
    val opacity = when (level) {
        0 -> if (alpha < .35f) alpha * .12f else alpha * .68f
        2 -> alpha + (1f - alpha) * .52f
        else -> return this
    }
    return copy(alpha = opacity)
}
