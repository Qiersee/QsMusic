package app.qsmusic.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object QsColorContrast {
    const val MIN_TEXT_CONTRAST = 4.5
    const val MIN_GRAPHIC_CONTRAST = 3.0

    val DefaultLightBrand = Color(0xFFFA2D48)
    val DefaultDarkBrand = Color(0xFFFF375F)

    val DefaultLightAction = Color(0xFFC11E43)
    val DefaultLightOnAction = Color(0xFFFFFFFF)
    val DefaultDarkAction = Color(0xFFFF7891)
    val DefaultDarkOnAction = Color(0xFF17171A)

    val DefaultLightSelectedSurface = Color(0xFFFFE9ED)
    val DefaultLightOnSelected = Color(0xFFC11E43)
    val DefaultDarkSelectedSurface = Color(0xFF431924)
    val DefaultDarkOnSelected = Color(0xFFFF7891)

    val DefaultLightDanger = Color(0xFFB42318)
    val DefaultLightOnDanger = Color(0xFFFFFFFF)
    val DefaultDarkDanger = Color(0xFFFF9589)
    val DefaultDarkOnDanger = Color(0xFF17171A)

    val DarkInk = Color(0xFF17171A)
    val LightInk = Color(0xFFFFFFFF)

    fun relativeLuminance(color: Color): Double {
        fun channel(v: Float): Double =
            if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    fun compositeSurface(opaqueBase: Color, overlays: List<Color>): Color {
        var acc = if (opaqueBase.alpha < 1f) opaqueBase.copy(alpha = 1f) else opaqueBase
        for (layer in overlays) {
            acc = if (layer.alpha >= 1f) layer else layer.compositeOver(acc)
        }
        return acc
    }

    fun compositeSurface(opaqueBase: Color, overlay: Color): Color =
        compositeSurface(opaqueBase, listOf(overlay))

    fun contrastRatio(foreground: Color, opaqueBackground: Color): Double {
        val bg = if (opaqueBackground.alpha < 1f) opaqueBackground.copy(alpha = 1f) else opaqueBackground
        val fg = if (foreground.alpha < 1f) foreground.compositeOver(bg) else foreground
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    fun contrastOnLayers(foreground: Color, opaqueBase: Color, overlays: List<Color>): Double =
        contrastRatio(foreground, compositeSurface(opaqueBase, overlays))

    fun pressedBackground(restBackground: Color, contentColor: Color): Color =
        lerp(restBackground, contentColor, 0.08f)

    fun pickReadableOnColor(
        backgroundOpaque: Color,
        lightCandidate: Color = LightInk,
        darkCandidate: Color = DarkInk,
    ): Color {
        val rLight = contrastRatio(lightCandidate, backgroundOpaque)
        val rDark = contrastRatio(darkCandidate, backgroundOpaque)
        return if (rLight >= rDark) lightCandidate else darkCandidate
    }

    fun solveReadableForeground(
        seed: Color,
        surfaces: List<Color>,
        isDark: Boolean,
        fallback: Color,
        minRatio: Double = MIN_TEXT_CONTRAST,
    ): Color {
        if (seed.alpha <= 0.01f) return fallback
        val opaqueSeed = seed.copy(alpha = 1f)
        fun passesAll(candidate: Color): Boolean = surfaces.all { contrastRatio(candidate, it) >= minRatio }
        if (passesAll(opaqueSeed)) return opaqueSeed

        val hsl = rgbToHsl(opaqueSeed)
        val sat = if (hsl[1] < 0.06f) 0f else hsl[1].coerceIn(0.20f, 0.90f)
        val startL = hsl[2]
        val step = if (isDark) 0.015f else -0.015f
        var l = startL
        repeat(80) {
            l = (l + step).coerceIn(0.04f, 0.96f)
            val cand = hslToColor(hsl[0], sat, l)
            if (passesAll(cand)) return cand
        }
        val mutedSat = min(sat, 0.65f)
        l = startL
        repeat(80) {
            l = (l + step).coerceIn(0.04f, 0.96f)
            val cand = hslToColor(hsl[0], mutedSat, l)
            if (passesAll(cand)) return cand
        }
        return fallback
    }

    fun solveSolidActionPair(
        seed: Color?,
        isDark: Boolean,
        surfaces: List<Color>,
    ): Pair<Color, Color> {
        val defaultPair = if (isDark) {
            DefaultDarkAction to DefaultDarkOnAction
        } else {
            DefaultLightAction to DefaultLightOnAction
        }
        val effectiveSeed = if (seed == null || seed.alpha <= 0.01f) {
            if (surfaces.all { contrastRatio(defaultPair.first, it) >= MIN_TEXT_CONTRAST }) {
                return defaultPair
            }
            defaultPair.first
        } else {
            seed
        }

        val opaqueSeed = effectiveSeed.copy(alpha = 1f)
        val hsl = rgbToHsl(opaqueSeed)
        val sat = if (hsl[1] < 0.08f) 0f else hsl[1].coerceIn(0.28f, 0.88f)

        fun validPair(bg: Color): Pair<Color, Color>? {
            val fg = pickReadableOnColor(bg)
            val fgOk = contrastRatio(fg, bg) >= MIN_TEXT_CONTRAST &&
                contrastRatio(fg, pressedBackground(bg, fg)) >= MIN_TEXT_CONTRAST
            if (!fgOk) return null
            val asTextOk = surfaces.all { contrastRatio(bg, it) >= MIN_TEXT_CONTRAST }
            return if (asTextOk) bg to fg else null
        }

        validPair(opaqueSeed)?.let { return it }

        val dir = if (isDark) 0.015f else -0.015f
        var l = hsl[2]
        repeat(80) {
            l = (l + dir).coerceIn(0.08f, 0.92f)
            validPair(hslToColor(hsl[0], sat, l))?.let { return it }
        }
        l = if (isDark) 0.58f else 0.42f
        repeat(60) {
            l = (l + dir).coerceIn(0.08f, 0.92f)
            validPair(hslToColor(hsl[0], sat, l))?.let { return it }
        }
        return defaultPair
    }

    fun solveSelectedPair(
        seed: Color?,
        isDark: Boolean,
        actionFallback: Color,
    ): Pair<Color, Color> {
        val defaultPair = if (isDark) {
            DefaultDarkSelectedSurface to DefaultDarkOnSelected
        } else {
            DefaultLightSelectedSurface to DefaultLightOnSelected
        }
        if (seed == null || seed.alpha <= 0.01f) return defaultPair

        val hsl = rgbToHsl(seed.copy(alpha = 1f))
        val sat = if (hsl[1] < 0.08f) 0f else hsl[1].coerceIn(0.25f, 0.72f)
        val selBg = if (isDark) {
            hslToColor(hsl[0], (sat * 0.65f).coerceAtMost(0.50f), 0.19f)
        } else {
            hslToColor(hsl[0], (sat * 0.85f).coerceAtMost(0.85f), 0.94f)
        }
        val selFg = solveReadableForeground(
            seed = seed,
            surfaces = listOf(selBg),
            isDark = isDark,
            fallback = actionFallback,
            minRatio = MIN_TEXT_CONTRAST,
        )
        return if (contrastRatio(selFg, selBg) >= MIN_TEXT_CONTRAST) {
            selBg to selFg
        } else {
            defaultPair
        }
    }

    internal fun rgbToHsl(color: Color): FloatArray {
        val r = color.red
        val g = color.green
        val b = color.blue
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val d = maxC - minC
        val l = (maxC + minC) * 0.5f
        val s = if (d < 1e-6f) 0f else d / (1f - abs(2f * l - 1f))
        val h = when {
            d < 1e-6f -> 0f
            maxC == r -> 60f * (((g - b) / d) % 6f)
            maxC == g -> 60f * (((b - r) / d) + 2f)
            else -> 60f * (((r - g) / d) + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    internal fun hslToColor(h: Float, s: Float, l: Float): Color {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c * 0.5f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return Color(
            red = (r1 + m).coerceIn(0f, 1f),
            green = (g1 + m).coerceIn(0f, 1f),
            blue = (b1 + m).coerceIn(0f, 1f),
            alpha = 1f,
        )
    }
}
