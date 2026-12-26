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

/** Apple Music–like palette, modelled on iOS system colors. */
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
    val surface: Color = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
    val surfaceAlt: Color = if (isDark) Color(0xFF29292D) else Color(0xFFF2F2F7),
    val outline: Color = if (isDark) Color(0xFF9899A3) else Color(0xFF82838D),
    val brand: Color = if (isDark) QsColorContrast.DefaultDarkBrand else QsColorContrast.DefaultLightBrand,
    val action: Color = if (isDark) QsColorContrast.DefaultDarkAction else QsColorContrast.DefaultLightAction,
    val onAction: Color = if (isDark) QsColorContrast.DefaultDarkOnAction else QsColorContrast.DefaultLightOnAction,
    val selectedSurface: Color = if (isDark) QsColorContrast.DefaultDarkSelectedSurface else QsColorContrast.DefaultLightSelectedSurface,
    val onSelected: Color = if (isDark) QsColorContrast.DefaultDarkOnSelected else QsColorContrast.DefaultLightOnSelected,
    val danger: Color = if (isDark) QsColorContrast.DefaultDarkDanger else QsColorContrast.DefaultLightDanger,
    val controlTint: Color = action,
    val onDanger: Color = if (isDark) QsColorContrast.DefaultDarkOnDanger else QsColorContrast.DefaultLightOnDanger,
)

val LightQsColors = QsColors(
    isDark = false,
    background = Color(0xFFFFFFFF),
    secondaryBackground = Color(0xFFF2F2F7),
    groupedBackground = Color(0xFFF2F2F7),
    label = Color(0xFF17171A),
    secondaryLabel = Color(0xFF60616A),
    tertiaryLabel = Color(0xFF67676F),
    separator = Color(0xFFE2E2E8),
    fill = Color(0x1F787880),
    accent = QsColorContrast.DefaultLightAction,
    glassTint = Color(0x14FFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF2F2F7),
    outline = Color(0xFF82838D),
    brand = QsColorContrast.DefaultLightBrand,
    action = QsColorContrast.DefaultLightAction,
    onAction = QsColorContrast.DefaultLightOnAction,
    selectedSurface = QsColorContrast.DefaultLightSelectedSurface,
    onSelected = QsColorContrast.DefaultLightOnSelected,
    danger = QsColorContrast.DefaultLightDanger,
    onDanger = QsColorContrast.DefaultLightOnDanger,
)

val DarkQsColors = QsColors(
    isDark = true,
    background = Color(0xFF000000),
    secondaryBackground = Color(0xFF1C1C1E),
    groupedBackground = Color(0xFF000000),
    label = Color(0xFFFAFAFC),
    secondaryLabel = Color(0xFFB7B7BF),
    tertiaryLabel = Color(0xFF9899A3),
    separator = Color(0xFF39393F),
    fill = Color(0x3D767680),
    accent = QsColorContrast.DefaultDarkAction,
    glassTint = Color(0x1A1C1C1E),
    surface = Color(0xFF1C1C1E),
    surfaceAlt = Color(0xFF29292D),
    outline = Color(0xFF9899A3),
    brand = QsColorContrast.DefaultDarkBrand,
    action = QsColorContrast.DefaultDarkAction,
    onAction = QsColorContrast.DefaultDarkOnAction,
    selectedSurface = QsColorContrast.DefaultDarkSelectedSurface,
    onSelected = QsColorContrast.DefaultDarkOnSelected,
    danger = QsColorContrast.DefaultDarkDanger,
    onDanger = QsColorContrast.DefaultDarkOnDanger,
)

val LocalQsColors = staticCompositionLocalOf { LightQsColors }

private val LocalSoftenDarkAccent = staticCompositionLocalOf { false }
private val LocalAccent = staticCompositionLocalOf<Color?> { null }

fun QsColors.withAccent(seed: Color?, softenDark: Boolean = false): QsColors {
    val source = seed ?: brand
    val tone = when {
        !isDark -> seed
        !softenDark -> source
        seed == null -> null
        else -> {
            val hsl = QsColorContrast.rgbToHsl(seed)
            QsColorContrast.hslToColor(hsl[0], hsl[1] * .68f, hsl[2])
        }
    }
    val surfaces = listOf(background, groupedBackground, surface, surfaceAlt)
    val (solvedAction, solvedOnAction) = QsColorContrast.solveSolidActionPair(tone, isDark, surfaces)
    val (solvedSelBg, solvedOnSel) = QsColorContrast.solveSelectedPair(tone, isDark, solvedAction)
    return copy(
        // Controls use the original hue whenever it contrasts with the surrounding surface.
        controlTint = QsColorContrast.solveReadableForeground(
            tone ?: if (isDark) solvedAction else source, surfaces, isDark, solvedAction, 3.0),
        accent = solvedAction,
        action = solvedAction,
        onAction = solvedOnAction,
        selectedSurface = solvedSelBg,
        onSelected = solvedOnSel,
        brand = if (isDark) QsColorContrast.DefaultDarkBrand else QsColorContrast.DefaultLightBrand,
        danger = if (isDark) QsColorContrast.DefaultDarkDanger else QsColorContrast.DefaultLightDanger,
        onDanger = if (isDark) QsColorContrast.DefaultDarkOnDanger else QsColorContrast.DefaultLightOnDanger,
    )
}

object Qs {
    val colors: QsColors
        @Composable
        @androidx.compose.runtime.ReadOnlyComposable
        get() = LocalQsColors.current
}

fun chromePaletteForSurface(isDark: Boolean): QsColors =
    if (isDark) DarkQsColors else LightQsColors

@Composable
fun qsColorsForSurface(isDark: Boolean): QsColors {
    val accent = LocalAccent.current
    val base = chromePaletteForSurface(isDark)
    val soft = LocalSoftenDarkAccent.current
    return androidx.compose.runtime.remember(base, accent, soft) { base.withAccent(accent, soft) }
}

@Composable
fun qsColorsForPalette(base: QsColors): QsColors {
    val accent = LocalAccent.current
    val soft = LocalSoftenDarkAccent.current
    return androidx.compose.runtime.remember(base, accent, soft) { base.withAccent(accent, soft) }
}

fun resolveChromeSurfaceDark(
    route: String?,
    rootRoute: String,
    homeRoute: String,
    alwaysDarkRoutes: Set<String>,
    homeDark: Boolean,
    globalDark: Boolean,
    dailyOnDark: Boolean,
    hasPageTint: Boolean,
): Boolean {
    val effectiveRoute = route ?: rootRoute
    val pageDark = when {
        effectiveRoute == homeRoute -> homeDark
        effectiveRoute in alwaysDarkRoutes -> true
        else -> dailyOnDark || globalDark
    }
    return pageDark || hasPageTint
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
internal fun ProvideQsColors(
    isDark: Boolean,
    accent: Color?,
    softenDark: Boolean = false,
    content: @Composable (QsColors) -> Unit,
) {
    val colors = androidx.compose.runtime.remember(isDark, accent, softenDark) {
        (if (isDark) DarkQsColors else LightQsColors).withAccent(accent, softenDark)
    }
    CompositionLocalProvider(
        LocalAccent provides accent,
        LocalSoftenDarkAccent provides softenDark,
        LocalQsColors provides colors,
    ) {
        content(colors)
    }
}

@Composable
fun QsMusicTheme(mode: ThemeMode, accent: Color? = null, softenDark: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    ProvideQsColors(isDark = dark, accent = accent, softenDark = softenDark) { colors ->
        val scheme = if (dark) {
            darkColorScheme(
                primary = colors.action,
                secondary = colors.action,
                onSecondary = colors.onAction,
                secondaryContainer = colors.selectedSurface,
                onSecondaryContainer = colors.onSelected,
                onPrimary = colors.onAction,
                primaryContainer = colors.selectedSurface,
                onPrimaryContainer = colors.onSelected,
                error = colors.danger,
                onError = colors.onDanger,
                background = colors.background,
                surface = colors.surface,
                surfaceVariant = colors.surfaceAlt,
                onBackground = colors.label,
                onSurface = colors.label,
                onSurfaceVariant = colors.secondaryLabel,
                outline = colors.outline,
                outlineVariant = colors.separator,
            )
        } else {
            lightColorScheme(
                primary = colors.action,
                secondary = colors.action,
                onSecondary = colors.onAction,
                secondaryContainer = colors.selectedSurface,
                onSecondaryContainer = colors.onSelected,
                onPrimary = colors.onAction,
                primaryContainer = colors.selectedSurface,
                onPrimaryContainer = colors.onSelected,
                error = colors.danger,
                onError = colors.onDanger,
                background = colors.background,
                surface = colors.surface,
                surfaceVariant = colors.surfaceAlt,
                onBackground = colors.label,
                onSurface = colors.label,
                onSurfaceVariant = colors.secondaryLabel,
                outline = colors.outline,
                outlineVariant = colors.separator,
            )
        }
        CompositionLocalProvider(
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
}

fun lerpQsColors(from: QsColors, to: QsColors, fraction: Float): QsColors {
    val f = fraction.coerceIn(0f, 1f)
    if (f <= 0f) return from
    if (f >= 1f) return to
    fun c(a: Color, b: Color) = androidx.compose.ui.graphics.lerp(a, b, f)
    val crossPolarity = from.isDark != to.isDark
    if (!crossPolarity) {
        val action = c(from.action, to.action)
        return QsColors(
            isDark = if (f < 0.5f) from.isDark else to.isDark,
            background = c(from.background, to.background),
            secondaryBackground = c(from.secondaryBackground, to.secondaryBackground),
            groupedBackground = c(from.groupedBackground, to.groupedBackground),
            label = c(from.label, to.label),
            secondaryLabel = c(from.secondaryLabel, to.secondaryLabel),
            tertiaryLabel = c(from.tertiaryLabel, to.tertiaryLabel),
            separator = c(from.separator, to.separator),
            fill = c(from.fill, to.fill),
            accent = action,
            controlTint = c(from.controlTint, to.controlTint),
            glassTint = c(from.glassTint, to.glassTint),
            netease = c(from.netease, to.netease),
            spotify = c(from.spotify, to.spotify),
            surface = c(from.surface, to.surface),
            surfaceAlt = c(from.surfaceAlt, to.surfaceAlt),
            outline = c(from.outline, to.outline),
            brand = c(from.brand, to.brand),
            action = action,
            onAction = c(from.onAction, to.onAction),
            selectedSurface = c(from.selectedSurface, to.selectedSurface),
            onSelected = c(from.onSelected, to.onSelected),
            danger = c(from.danger, to.danger),
            onDanger = c(from.onDanger, to.onDanger),
        )
    }

    val onToSide = f >= 0.5f
    val polarityTarget = if (onToSide) to else from
    val surfaceT = if (!onToSide) {
        (f / 0.5f) * 0.30f
    } else {
        1f - ((1f - f) / 0.5f) * 0.30f
    }
    fun cs(a: Color, b: Color) = androidx.compose.ui.graphics.lerp(a, b, surfaceT)
    val bg = cs(from.background, to.background)
    val secBg = cs(from.secondaryBackground, to.secondaryBackground)
    val grouped = cs(from.groupedBackground, to.groupedBackground)
    val surf = cs(from.surface, to.surface)
    val surfAlt = cs(from.surfaceAlt, to.surfaceAlt)
    val allSurfaces = listOf(bg, grouped, surf, surfAlt)
    val neutralInk = if (polarityTarget.isDark) Color.White else Color.Black

    fun protectText(seed: Color, minRatio: Double = QsColorContrast.MIN_TEXT_CONTRAST): Color =
        QsColorContrast.solveReadableForeground(
            seed = seed,
            surfaces = allSurfaces,
            isDark = polarityTarget.isDark,
            fallback = neutralInk,
            minRatio = minRatio,
        )

    val label = protectText(polarityTarget.label)
    val secondaryLabel = protectText(polarityTarget.secondaryLabel)
    val tertiaryLabel = protectText(polarityTarget.tertiaryLabel)
    val outline = protectText(polarityTarget.outline, QsColorContrast.MIN_GRAPHIC_CONTRAST)
    val danger = protectText(polarityTarget.danger)
    val onDanger = if (
        QsColorContrast.contrastRatio(polarityTarget.onDanger, danger) >= QsColorContrast.MIN_TEXT_CONTRAST &&
        QsColorContrast.contrastRatio(
            polarityTarget.onDanger,
            QsColorContrast.pressedBackground(danger, polarityTarget.onDanger),
        ) >= QsColorContrast.MIN_TEXT_CONTRAST
    ) {
        polarityTarget.onDanger
    } else {
        QsColorContrast.pickReadableOnColor(danger, lightCandidate = Color.White, darkCandidate = Color.Black)
    }

    val (action, onAction) = run {
        val solved = QsColorContrast.solveSolidActionPair(
            seed = polarityTarget.action,
            isDark = polarityTarget.isDark,
            surfaces = allSurfaces,
        )
        val okOnSurfaces = allSurfaces.all { QsColorContrast.contrastRatio(solved.first, it) >= QsColorContrast.MIN_TEXT_CONTRAST }
        val okOnButton = QsColorContrast.contrastRatio(solved.second, solved.first) >= QsColorContrast.MIN_TEXT_CONTRAST &&
            QsColorContrast.contrastRatio(
                solved.second,
                QsColorContrast.pressedBackground(solved.first, solved.second),
            ) >= QsColorContrast.MIN_TEXT_CONTRAST
        if (okOnSurfaces && okOnButton) {
            solved
        } else {
            val neutralAction = protectText(polarityTarget.action)
            val neutralOnAction = QsColorContrast.pickReadableOnColor(
                neutralAction,
                lightCandidate = Color.White,
                darkCandidate = Color.Black,
            )
            neutralAction to neutralOnAction
        }
    }

    return QsColors(
        isDark = polarityTarget.isDark,
        background = bg,
        secondaryBackground = secBg,
        groupedBackground = grouped,
        label = label,
        secondaryLabel = secondaryLabel,
        tertiaryLabel = tertiaryLabel,
        separator = cs(from.separator, to.separator),
        fill = cs(from.fill, to.fill),
        accent = action,
        controlTint = polarityTarget.controlTint,
        glassTint = c(from.glassTint, to.glassTint),
        netease = c(from.netease, to.netease),
        spotify = c(from.spotify, to.spotify),
        surface = surf,
        surfaceAlt = surfAlt,
        outline = outline,
        brand = polarityTarget.brand,
        action = action,
        onAction = onAction,
        selectedSurface = polarityTarget.selectedSurface,
        onSelected = polarityTarget.onSelected,
        danger = danger,
        onDanger = onDanger,
    )
}
