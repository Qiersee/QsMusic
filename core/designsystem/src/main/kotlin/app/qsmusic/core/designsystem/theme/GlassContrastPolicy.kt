package app.qsmusic.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class GlassBackingSpec(
    val capsuleInnerScrim: Color,
    val selectedPillBacking: Color,
    val selectedPillBorder: Color,
)

object GlassContrastPolicy {
    // Reference tones for the existing glass, never fills painted on the surface.
    fun navigationInk(action: Color, dark: Boolean): Color = QsColorContrast.solveReadableForeground(
        seed = action,
        surfaces = listOf(if (dark) Color(0xFF595963) else Color(0xFFD8D8DC)),
        isDark = dark,
        fallback = if (dark) Color.White else Color.Black,
        minRatio = 4.8,
    )

    val SyntheticWorstBackdrops: List<Pair<String, Color>> = listOf(
        "black" to Color(0xFF000000),
        "white" to Color(0xFFFFFFFF),
        "midGray" to Color(0xFF808080),
        "neonRed" to Color(0xFFFF0033),
        "neonGreen" to Color(0xFF00FF66),
        "warmGold" to Color(0xFFFFCC00),
        "deepBlue" to Color(0xFF001A66),
    )

    private val LightScrimBase = Color(0xFFFDFDFE)
    private val LightPillBase = Color(0xFFFFFFFF)
    private val DarkScrimBase = Color(0xFF14161D)
    private val DarkPillBase = Color(0xFF1C1E26)

    fun navBackingFor(
        chromeDark: Float,
        colors: QsColors,
        isLiquid: Boolean = false,
    ): GlassBackingSpec {
        val t = chromeDark.coerceIn(0f, 1f)
        val darkSide = t >= 0.5f
        val liquidBoost = if (isLiquid) 0.02f else 0f
        return if (!darkSide) {
            val transitionBoost = (t / 0.5f).coerceIn(0f, 1f) * 0.06f
            GlassBackingSpec(
                capsuleInnerScrim = LightScrimBase.copy(alpha = (0.72f + liquidBoost + transitionBoost).coerceAtMost(0.86f)),
                selectedPillBacking = LightPillBase.copy(alpha = (0.84f + liquidBoost).coerceAtMost(0.92f)),
                selectedPillBorder = colors.action.copy(alpha = 0.34f),
            )
        } else {
            val transitionBoost = ((1f - t) / 0.5f).coerceIn(0f, 1f) * 0.06f
            GlassBackingSpec(
                capsuleInnerScrim = DarkScrimBase.copy(alpha = (0.78f + liquidBoost + transitionBoost).coerceAtMost(0.88f)),
                selectedPillBacking = DarkPillBase.copy(alpha = (0.80f + liquidBoost).coerceAtMost(0.90f)),
                selectedPillBorder = Color.White.copy(alpha = 0.24f),
            )
        }
    }

    fun miniPlayerInnerScrim(
        chromeDark: Float,
        isLiquid: Boolean = false,
    ): Color {
        val t = chromeDark.coerceIn(0f, 1f)
        val boost = if (isLiquid) 0.01f else 0f
        return if (t < 0.5f) {
            LightPillBase.copy(alpha = (0.96f + boost).coerceAtMost(0.97f))
        } else {
            DarkScrimBase.copy(alpha = (0.92f + boost).coerceAtMost(0.94f))
        }
    }

    fun overlayInnerScrim(onDark: Boolean): Color =
        if (onDark) DarkScrimBase.copy(alpha = 0.92f) else LightPillBase.copy(alpha = 0.96f)

    fun worstContrastAcrossBackdrops(
        foreground: Color,
        overlays: List<Color>,
        backdrops: List<Pair<String, Color>> = SyntheticWorstBackdrops,
    ): Pair<String, Double> {
        var worstName = backdrops.first().first
        var worstRatio = Double.POSITIVE_INFINITY
        for ((name, base) in backdrops) {
            val r = QsColorContrast.contrastOnLayers(foreground, base, overlays)
            if (r < worstRatio) {
                worstRatio = r
                worstName = name
            }
        }
        return worstName to worstRatio
    }
}
