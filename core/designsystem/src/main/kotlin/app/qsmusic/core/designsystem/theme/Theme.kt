package app.qsmusic.core.designsystem.theme

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.qsmusic.core.model.ThemeMode

@Immutable
data class QsColors(
    val isDark: Boolean,
    val background: Color,
    val secondaryBackground: Color,
    val groupedBackground: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val fill: Color,
    val accent: Color,
    val glassTint: Color,
    val netease: Color = Color(0xFFE60026),
    val spotify: Color = Color(0xFF1DB954),
)

val LightQsColors = QsColors(
    isDark = false,
    background = Color(0xFFFFFFFF),
    secondaryBackground = Color(0xFFF2F2F7),
    groupedBackground = Color(0xFFF2F2F7),
    label = Color(0xFF000000),
    secondaryLabel = Color(0x993C3C43),
    tertiaryLabel = Color(0x4D3C3C43),
    separator = Color(0x4A3C3C43),
    fill = Color(0x1F787880),
    accent = Color(0xFFFA2D48),
    glassTint = Color(0x14FFFFFF),
)

val DarkQsColors = QsColors(
    isDark = true,
    background = Color(0xFF000000),
    secondaryBackground = Color(0xFF1C1C1E),
    groupedBackground = Color(0xFF000000),
    label = Color(0xFFFFFFFF),
    secondaryLabel = Color(0x99EBEBF5),
    tertiaryLabel = Color(0x4DEBEBF5),
    separator = Color(0x99545458),
    fill = Color(0x3D767680),
    accent = Color(0xFFFF375F),
    glassTint = Color(0x1A1C1C1E),
)

val LocalQsColors = staticCompositionLocalOf { LightQsColors }

private val LocalAccent = staticCompositionLocalOf<Color?> { null }

private fun QsColors.withAccent(seed: Color?): QsColors {
    if (seed == null) return this
    val toward = if (isDark) Color.White else Color.Black
    var tint: Color = seed
    repeat(16) {
        if (if (isDark) tint.luminance() >= .26f else tint.luminance() <= .17f) return copy(accent = tint)
        tint = lerp(tint, toward, .1f)
    }
    return copy(accent = tint)
}

object Qs {
    val colors: QsColors @Composable get() {
        val palette = LocalQsColors.current
        val accent = LocalAccent.current
        return androidx.compose.runtime.remember(palette, accent) { palette.withAccent(accent) }
    }
}

private val QsTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.37.sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun QsMusicTheme(mode: ThemeMode, accent: Color? = null, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = (if (dark) DarkQsColors else LightQsColors).withAccent(accent)
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.background,
            surfaceVariant = colors.secondaryBackground,
            onBackground = colors.label,
            onSurface = colors.label,
            onSurfaceVariant = colors.secondaryLabel,
            outlineVariant = colors.separator,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            background = colors.background,
            surface = colors.background,
            surfaceVariant = colors.secondaryBackground,
            onBackground = colors.label,
            onSurface = colors.label,
            onSurfaceVariant = colors.secondaryLabel,
            outlineVariant = colors.separator,
        )
    }
    CompositionLocalProvider(
        LocalAccent provides accent,
        LocalQsColors provides colors,
        io.github.neoruaa.glasmio.core.LocalGlassAppearance provides io.github.neoruaa.glasmio.core.GlassAppearance(
            reduceTransparency = android.os.Build.VERSION.SDK_INT < 31,
        ),
    ) {
        MaterialTheme(colorScheme = scheme, typography = QsTypography) {
            CompositionLocalProvider(
                androidx.compose.foundation.LocalOverscrollFactory provides app.qsmusic.core.designsystem.component.rememberElasticOverscrollFactory(),
                content = content,
            )
        }
    }
}

fun lerpQsColors(from: QsColors, to: QsColors, fraction: Float): QsColors {
    if (fraction <= 0f) return from
    if (fraction >= 1f) return to
    fun c(a: Color, b: Color) = androidx.compose.ui.graphics.lerp(a, b, fraction)
    return QsColors(
        isDark = if (fraction < 0.5f) from.isDark else to.isDark,
        background = c(from.background, to.background),
        secondaryBackground = c(from.secondaryBackground, to.secondaryBackground),
        groupedBackground = c(from.groupedBackground, to.groupedBackground),
        label = c(from.label, to.label),
        secondaryLabel = c(from.secondaryLabel, to.secondaryLabel),
        tertiaryLabel = c(from.tertiaryLabel, to.tertiaryLabel),
        separator = c(from.separator, to.separator),
        fill = c(from.fill, to.fill),
        accent = c(from.accent, to.accent),
        glassTint = c(from.glassTint, to.glassTint),
        netease = c(from.netease, to.netease),
        spotify = c(from.spotify, to.spotify),
    )
}
