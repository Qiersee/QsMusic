package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.theme.Qs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class FocusRingPalette(
    val ring: Color,
    val halo: Color,
)

fun qsFocusRingColors(onDarkSurface: Boolean): FocusRingPalette = if (onDarkSurface) {
    FocusRingPalette(
        ring = Color(0xF7FFFFFF),
        halo = Color(0xCC000000),
    )
} else {
    FocusRingPalette(
        ring = Color(0xFF141418),
        halo = Color(0xEBFFFFFF),
    )
}

fun relativeLuminance(color: Color): Double {
    fun channel(v: Float): Double =
        if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
}

fun contrastRatio(foreground: Color, background: Color): Double {
    val bgOpaque = if (background.alpha < 1f) background.compositeOver(Color.Black) else background
    val fgOpaque = if (foreground.alpha < 1f) foreground.compositeOver(bgOpaque) else foreground
    val l1 = relativeLuminance(fgOpaque)
    val l2 = relativeLuminance(bgOpaque)
    return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
}

fun Modifier.qsFocusRing(
    shape: Shape = CircleShape,
    inset: Dp = 2.dp,
    strokeWidth: Dp = 2.dp,
    onDark: Boolean? = null,
    focused: Boolean? = null,
    requireKeyboardMode: Boolean = true,
): Modifier = composed {
    val inputModeManager = LocalInputModeManager.current
    val darkSurface = onDark ?: (LocalChromeOnDark.current?.let { it >= 0.5f } ?: Qs.colors.isDark)
    val palette = remember(darkSurface) { qsFocusRingColors(darkSurface) }
    var observedFocused by remember { mutableStateOf(false) }
    val isFocused = focused ?: observedFocused
    val visible = isFocused && (!requireKeyboardMode || inputModeManager.inputMode != InputMode.Touch)

    val focusTracker = if (focused == null) {
        Modifier.onFocusChanged { observedFocused = it.isFocused }
    } else {
        Modifier
    }

    this
        .then(
            Modifier.drawWithContent {
                drawContent()
                if (!visible) return@drawWithContent
                val strokePx = strokeWidth.toPx()
                val haloPx = (strokeWidth + 2.dp).toPx()
                val insetPx = (inset.toPx() + strokePx * 0.5f).coerceAtMost(min(size.width, size.height) * 0.25f)
                val w = (size.width - insetPx * 2f).coerceAtLeast(1f)
                val h = (size.height - insetPx * 2f).coerceAtLeast(1f)
                val outline = shape.createOutline(Size(w, h), layoutDirection, this)
                translate(left = insetPx, top = insetPx) {
                    drawOutline(
                        outline = outline,
                        color = palette.halo,
                        style = Stroke(width = haloPx),
                    )
                    drawOutline(
                        outline = outline,
                        color = palette.ring,
                        style = Stroke(width = strokePx),
                    )
                }
            },
        )
        .then(focusTracker)
}

@Composable
fun rememberKeyboardFocusVisible(isFocused: Boolean): Boolean {
    val inputModeManager = LocalInputModeManager.current
    return isFocused && inputModeManager.inputMode != InputMode.Touch
}
