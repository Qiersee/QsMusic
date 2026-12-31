package app.qsmusic.core.designsystem.component.liquid

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// The whole menu uses the same two design A colors, regardless of the pixels
// under individual rows. Only the focused lens and current page use the accent.
internal fun menuInk(label: Color, accent: Color, lifted: Boolean, selected: Boolean, open: Float, press: Float) =
    when {
        lifted -> accent
        selected && open >= 1f && press <= 0f -> accent
        selected && open > 0f -> lerp(label, accent, open.coerceAtMost(1f) * (1f - press.coerceIn(0f, 1f)))
        else -> label
    }

internal fun menuReleaseIndex(
    x: Float, fromBottom: Float, width: Int, height: Float, pad: Float, itemHeight: Float, count: Int,
): Int? {
    if (x !in 0f..width.toFloat() || fromBottom !in 0f..height || count <= 0) return null
    return ((fromBottom - pad) / itemHeight).toInt().coerceIn(0, count - 1)
}
