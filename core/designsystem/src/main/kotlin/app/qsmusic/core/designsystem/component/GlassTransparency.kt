package app.qsmusic.core.designsystem.component

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalGlassLevel = staticCompositionLocalOf { 1 }

internal fun Color.glassTone(level: Int): Color {
    val opacity = when (level) {
        0 -> if (alpha < .35f) alpha * .32f else alpha * .80f
        2 -> alpha + (1f - alpha) * .34f
        else -> return this
    }
    return copy(alpha = opacity)
}
