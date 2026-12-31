package app.qsmusic.core.model

import kotlin.math.roundToInt

// A 54 dp settings row spans about 12.7% of the reference phone width.
private const val STANDARD_PHONE = 424f

enum class UiDensityMode { System, Custom, Compact, Standard, Relaxed }

/** All inputs are raw window/display metrics, never Compose dimensions after scaling. */
data class DisplayWindow(
    val widthPx: Int,
    val heightPx: Int,
    val displayWidthPx: Int,
    val displayHeightPx: Int,
    val systemDensity: Float,
    val densityDpi: Int,
    val stableDpi: Int,
    val systemFontScale: Float,
    val physicalWidthPx: Int,
    val physicalHeightPx: Int,
) {
    private val stable get() = if (stableDpi > 0) stableDpi / 160f else systemDensity

    fun resolve(mode: UiDensityMode, fontPercent: Int, scale: Int = 100): UiWindow {
        val density = if (mode == UiDensityMode.System || widthPx <= 0 || heightPx <= 0) systemDensity
            else if (mode == UiDensityMode.Custom) systemDensity * (scale.coerceIn(85, 120) / 100f)
            else adaptive(mode)
        return UiWindow(this, mode, density, systemFontScale * (fontPercent / 100f))
    }

    private fun adaptive(mode: UiDensityMode): Float {
        // Calibrate once against the full display's short edge. A half-width window
        // gets half the logical space, and rotating a phone keeps its control sizes.
        val shortPx = minOf(displayWidthPx, displayHeightPx).takeIf { it > 0 }
            ?: minOf(widthPx, heightPx)
        val short = shortPx / stable
        val target = when (mode) {
            UiDensityMode.Compact -> 448f
            UiDensityMode.Standard -> STANDARD_PHONE
            UiDensityMode.Relaxed -> 388f
            UiDensityMode.System, UiDensityMode.Custom -> return systemDensity
        }
        // Preserve compact phones and tablet grids, interpolating at the edges
        // instead of snapping to a different scale when the window changes class.
        val reference = when {
            short < 360f -> 360f + (short - 320f).coerceAtLeast(0f) * ((STANDARD_PHONE - 360f) / 40f)
            short <= 432f -> STANDARD_PHONE
            short < 600f -> STANDARD_PHONE + (short - 432f) * ((600f - STANDARD_PHONE) / 168f)
            else -> short
        }
        val span = (reference / STANDARD_PHONE).coerceAtLeast(.85f)
        val logicalShort = reference + (target - STANDARD_PHONE) * span
        val desired = (short / logicalShort).coerceIn(.80f, 1.14f)
        // Leave room for controls in very narrow split windows. Never scale a
        // pane back up to a full phone. The short axis matters in landscape too.
        val windowShort = minOf(widthPx, heightPx) / stable
        return stable * minOf(desired, (windowShort / 320f).coerceAtLeast(1f))
    }
}

data class UiWindow(
    val raw: DisplayWindow,
    val mode: UiDensityMode,
    val density: Float,
    val fontScale: Float,
) {
    val widthDp get() = (raw.widthPx / density).roundToInt()
    val heightDp get() = (raw.heightPx / density).roundToInt()

    fun diagnostic(): String = with(raw) {
        "UI mode=$mode window=${widthPx}x${heightPx}px physical=${physicalWidthPx}x${physicalHeightPx}px " +
            "system=$systemDensity dpi=$densityDpi stableDpi=$stableDpi " +
            "systemDp=${(widthPx / systemDensity).roundToInt()}x${(heightPx / systemDensity).roundToInt()} " +
            "app=$density appDp=${widthDp}x$heightDp systemFontScale=$systemFontScale appFontScale=$fontScale"
    }
}
