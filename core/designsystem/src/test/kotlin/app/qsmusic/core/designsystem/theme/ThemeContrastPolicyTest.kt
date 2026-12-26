package app.qsmusic.core.designsystem.theme

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import app.qsmusic.core.designsystem.component.qsFocusRingColors
import app.qsmusic.core.designsystem.component.tintPalette
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastPolicyTest {
    @Test fun phoneTintOnlySoftensOnDarkSurfaces() {
        val seed = Color(0xFF31DABC)
        assertEquals(LightQsColors.withAccent(seed), LightQsColors.withAccent(seed, true))
        val original = DarkQsColors.withAccent(seed)
        val soft = DarkQsColors.withAccent(seed, true)
        assertEquals(seed, original.controlTint)
        assertTrue(QsColorContrast.rgbToHsl(soft.controlTint)[1] < QsColorContrast.rgbToHsl(original.controlTint)[1])
        assertEquals(original.brand, soft.brand)
        assertEquals(original.danger, soft.danger)
        for (palette in listOf(LightQsColors, DarkQsColors)) {
            for (color in listOf(null, Color.Black, Color.White, Color.Yellow, Color.Cyan, seed)) {
                for (muted in listOf(true, false)) {
                    val c = palette.withAccent(color, muted)
                    for (surface in listOf(c.background, c.groupedBackground, c.surface, c.surfaceAlt)) {
                        assertTrue(QsColorContrast.contrastRatio(c.controlTint, surface) >= 3.0)
                        assertTrue(QsColorContrast.contrastRatio(c.action, surface) >= 4.5)
                    }
                }
            }
        }
    }


    private val testSeeds: List<Pair<String, Color?>> = listOf(
        "default" to null,
        "black" to Color(0xFF000000),
        "white" to Color(0xFFFFFFFF),
        "midGray" to Color(0xFF808080),
        "brightYellow" to Color(0xFFFFEE00),
        "saturatedCyanGreen" to Color(0xFF00E5B8),
        "nearLightBg" to Color(0xFFFAFAFC),
        "nearDarkBg" to Color(0xFF141418),
        "invalidTransparent" to Color(0x00000000),
    )

    @Test
    fun allSeedsAndSurfacesMeetUnroundedWcagTargets() {
        for (isDark in listOf(false, true)) {
            val basePalette = if (isDark) DarkQsColors else LightQsColors
            for ((seedName, seed) in testSeeds) {
                val c = basePalette.withAccent(seed)
                val surfaces = listOf(
                    "background" to c.background,
                    "grouped" to c.groupedBackground,
                    "surface" to c.surface,
                    "surfaceAlt" to c.surfaceAlt,
                )

                assertEquals(
                    "brand invariant ($seedName, dark=$isDark)",
                    if (isDark) QsColorContrast.DefaultDarkBrand else QsColorContrast.DefaultLightBrand,
                    c.brand,
                )
                assertEquals(
                    "danger invariant ($seedName, dark=$isDark)",
                    if (isDark) QsColorContrast.DefaultDarkDanger else QsColorContrast.DefaultLightDanger,
                    c.danger,
                )
                assertEquals(
                    "onDanger invariant ($seedName, dark=$isDark)",
                    if (isDark) QsColorContrast.DefaultDarkOnDanger else QsColorContrast.DefaultLightOnDanger,
                    c.onDanger,
                )

                for ((surfName, bg) in surfaces) {
                    assertTrue(
                        "label on $surfName ($seedName, dark=$isDark) < 4.5",
                        QsColorContrast.contrastRatio(c.label, bg) >= 4.5,
                    )
                    assertTrue(
                        "secondaryLabel on $surfName ($seedName, dark=$isDark) < 4.5",
                        QsColorContrast.contrastRatio(c.secondaryLabel, bg) >= 4.5,
                    )
                    assertTrue(
                        "tertiaryLabel on $surfName ($seedName, dark=$isDark) < 4.5",
                        QsColorContrast.contrastRatio(c.tertiaryLabel, bg) >= 4.5,
                    )
                    assertTrue(
                        "action text on $surfName ($seedName, dark=$isDark) < 4.5",
                        QsColorContrast.contrastRatio(c.action, bg) >= 4.5,
                    )
                    assertTrue(
                        "danger text on $surfName ($seedName, dark=$isDark) < 4.5",
                        QsColorContrast.contrastRatio(c.danger, bg) >= 4.5,
                    )
                    assertTrue(
                        "outline on $surfName ($seedName, dark=$isDark) < 3.0",
                        QsColorContrast.contrastRatio(c.outline, bg) >= 3.0,
                    )
                }

                val restBtnRatio = QsColorContrast.contrastRatio(c.onAction, c.action)
                val pressedBtnBg = QsColorContrast.pressedBackground(c.action, c.onAction)
                val pressedBtnRatio = QsColorContrast.contrastRatio(c.onAction, pressedBtnBg)
                assertTrue("onAction on action ($seedName, dark=$isDark) = $restBtnRatio < 4.5", restBtnRatio >= 4.5)
                assertTrue("onAction pressed ($seedName, dark=$isDark) = $pressedBtnRatio < 4.5", pressedBtnRatio >= 4.5)

                val dangerRestRatio = QsColorContrast.contrastRatio(c.onDanger, c.danger)
                val dangerPressedRatio = QsColorContrast.contrastRatio(
                    c.onDanger,
                    QsColorContrast.pressedBackground(c.danger, c.onDanger),
                )
                assertTrue("onDanger on danger (dark=$isDark) = $dangerRestRatio < 4.5", dangerRestRatio >= 4.5)
                assertTrue("onDanger pressed (dark=$isDark) = $dangerPressedRatio < 4.5", dangerPressedRatio >= 4.5)

                val selRatio = QsColorContrast.contrastRatio(c.onSelected, c.selectedSurface)
                assertTrue("onSelected on selectedSurface ($seedName, dark=$isDark) = $selRatio < 4.5", selRatio >= 4.5)

                val ring = qsFocusRingColors(isDark)
                for ((surfName, bg) in surfaces) {
                    val ringRatio = QsColorContrast.contrastRatio(ring.ring, bg)
                    assertTrue("focus ring on $surfName (dark=$isDark) = $ringRatio < 3.0", ringRatio >= 3.0)
                }
            }
        }
    }

    @Test
    fun translucentSurfaceCompositesOverTrueBaseNotAssumedBlack() {
        val lightOverlay = Color(0x20787880)
        val onWhiteComposite = QsColorContrast.compositeSurface(Color.White, lightOverlay)
        val onBlackComposite = QsColorContrast.compositeSurface(Color.Black, lightOverlay)

        assertTrue(
            "Dark ink on light translucent overlay over white must be >= 4.5",
            QsColorContrast.contrastRatio(LightQsColors.label, onWhiteComposite) >= 4.5,
        )
        assertTrue(
            "Light ink on light translucent overlay over white must fail 4.5",
            QsColorContrast.contrastRatio(Color.White, onWhiteComposite) < 4.5,
        )
        assertTrue(
            "White ink on same overlay over black must be >= 4.5",
            QsColorContrast.contrastRatio(DarkQsColors.label, onBlackComposite) >= 4.5,
        )
    }

    @Test
    fun crossPolarityLerpProtectsForegroundReadabilityAcrossAll101Steps() {
        val pairs = listOf(
            "default_light_to_dark" to (LightQsColors.withAccent(null) to DarkQsColors.withAccent(null)),
            "default_dark_to_light" to (DarkQsColors.withAccent(null) to LightQsColors.withAccent(null)),
            "yellow_light_to_dark" to (LightQsColors.withAccent(Color(0xFFFFEE00)) to DarkQsColors.withAccent(Color(0xFFFFEE00))),
            "cyan_dark_to_light" to (DarkQsColors.withAccent(Color(0xFF00E5B8)) to LightQsColors.withAccent(Color(0xFF00E5B8))),
        )
        for ((name, endpoints) in pairs) {
            val (from, to) = endpoints
            for (step in 0..100) {
                val f = step / 100f
                val mid = lerpQsColors(from, to, f)
                val surfaces = listOf(
                    "background" to mid.background,
                    "grouped" to mid.groupedBackground,
                    "surface" to mid.surface,
                    "surfaceAlt" to mid.surfaceAlt,
                )
                for ((surfName, bg) in surfaces) {
                    val rLabel = QsColorContrast.contrastRatio(mid.label, bg)
                    val rSec = QsColorContrast.contrastRatio(mid.secondaryLabel, bg)
                    val rTert = QsColorContrast.contrastRatio(mid.tertiaryLabel, bg)
                    val rAct = QsColorContrast.contrastRatio(mid.action, bg)
                    val rDanger = QsColorContrast.contrastRatio(mid.danger, bg)
                    val rOutline = QsColorContrast.contrastRatio(mid.outline, bg)
                    assertTrue("$name step=$step label on $surfName = $rLabel < 4.5", rLabel >= 4.5)
                    assertTrue("$name step=$step secondaryLabel on $surfName = $rSec < 4.5", rSec >= 4.5)
                    assertTrue("$name step=$step tertiaryLabel on $surfName = $rTert < 4.5", rTert >= 4.5)
                    assertTrue("$name step=$step action on $surfName = $rAct < 4.5", rAct >= 4.5)
                    assertTrue("$name step=$step danger on $surfName = $rDanger < 4.5", rDanger >= 4.5)
                    assertTrue("$name step=$step outline on $surfName = $rOutline < 3.0", rOutline >= 3.0)
                }
                val rOnAct = QsColorContrast.contrastRatio(mid.onAction, mid.action)
                val rOnActPressed = QsColorContrast.contrastRatio(mid.onAction, QsColorContrast.pressedBackground(mid.action, mid.onAction))
                assertTrue("$name step=$step onAction/action = $rOnAct < 4.5", rOnAct >= 4.5)
                assertTrue("$name step=$step onAction pressed = $rOnActPressed < 4.5", rOnActPressed >= 4.5)
                assertTrue("$name step=$step onSelected/selectedSurface < 4.5", QsColorContrast.contrastRatio(mid.onSelected, mid.selectedSurface) >= 4.5)
                assertTrue("$name step=$step onDanger/danger < 4.5", QsColorContrast.contrastRatio(mid.onDanger, mid.danger) >= 4.5)
            }
        }
    }

    @Test
    fun coverTintPaletteGuaranteesReadableTextOnExtremeCovers() {
        val extremeBases = listOf(
            Color(0xFF141418),
            Color(0xFF3A3A3E),
            Color(0xFF6B5A12),
            Color(0xFF125A4E),
            Color(0xFFE8D85A),
            Color(0xFFF5F5F7),
        )
        for (base in extremeBases) {
            val p = tintPalette(base)
            assertTrue("tint label on $base < 4.5", QsColorContrast.contrastRatio(p.label, p.background) >= 4.5)
            assertTrue("tint secondary on $base < 4.5", QsColorContrast.contrastRatio(p.secondary, p.background) >= 4.5)
            assertTrue("tint accent on $base < 4.5", QsColorContrast.contrastRatio(p.accent, p.background) >= 4.5)
            assertTrue("tint accent on band of $base < 4.5", QsColorContrast.contrastRatio(p.accent, p.band) >= 4.5)
        }
    }

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    private val immediateFrameClock = object : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(0L)
    }

    private fun runHeadlessComposition(content: @Composable () -> Unit) = runBlocking(immediateFrameClock) {
        val recomposer = Recomposer(coroutineContext)
        val job = launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer)
        try {
            composition.setContent(content)
        } finally {
            composition.dispose()
            recomposer.cancel()
            job.cancel()
        }
    }

    @Test
    fun composeHostReadingQsColorsMatchesProvidedAcrossAllSeedsAnd101Steps() {
        val scenarios: List<Pair<String, Color?>> = listOf(
            "default_null" to null,
            "custom_brightYellow" to Color(0xFFFFEE00),
            "custom_saturatedCyan" to Color(0xFF00E5B8),
            "cover_not_ready_null" to null,
            "cover_ready_warmGold" to Color(0xFFE8D85A),
            "cover_ready_deepBlue" to Color(0xFF2A4D8F),
        )
        for ((scenarioName, seed) in scenarios) {
            for (globalDark in listOf(false, true)) {
                var providedRoot: QsColors? = null
                var consumedRoot: QsColors? = null
                val providedSteps = arrayOfNulls<QsColors>(101)
                val consumedSteps = arrayOfNulls<QsColors>(101)
                var providedLocalNight: QsColors? = null
                var consumedLocalNight: QsColors? = null

                runHeadlessComposition {
                    ProvideQsColors(isDark = globalDark, accent = seed) { rootPalette ->
                        providedRoot = rootPalette
                        consumedRoot = Qs.colors

                        val startChrome = qsColorsForSurface(isDark = globalDark)
                        val endChrome = qsColorsForSurface(isDark = !globalDark)
                        for (step in 0..100) {
                            val chrome = lerpQsColors(startChrome, endChrome, step / 100f)
                            providedSteps[step] = chrome
                            CompositionLocalProvider(LocalQsColors provides chrome) {
                                consumedSteps[step] = Qs.colors
                            }
                        }

                        val localNightBase = DarkQsColors.copy(background = Color(0xFF060912), groupedBackground = Color(0xFF060912))
                        val localNight = qsColorsForPalette(localNightBase)
                        providedLocalNight = localNight
                        CompositionLocalProvider(LocalQsColors provides localNight) {
                            consumedLocalNight = Qs.colors
                        }
                    }
                }

                assertNotNull(providedRoot)
                assertEquals("root Qs.colors must equal provided ($scenarioName, dark=$globalDark)", providedRoot, consumedRoot)
                val localNightConsumed = consumedLocalNight!!
                assertEquals("local night Qs.colors must equal provided ($scenarioName)", providedLocalNight, localNightConsumed)
                assertTrue("local night action >= 4.5 ($scenarioName)", QsColorContrast.contrastRatio(localNightConsumed.action, localNightConsumed.background) >= 4.5)

                for (step in 0..100) {
                    val provided = providedSteps[step]!!
                    val consumed = consumedSteps[step]!!
                    assertEquals("Qs.colors must NOT overwrite provided lerp palette ($scenarioName, dark=$globalDark, step=$step)", provided, consumed)
                    assertEquals("accent alias must stay synced with action ($scenarioName, step=$step)", consumed.action, consumed.accent)

                    val surfaces = listOf(consumed.background, consumed.groupedBackground, consumed.surface, consumed.surfaceAlt)
                    for (bg in surfaces) {
                        assertTrue("$scenarioName dark=$globalDark step=$step label < 4.5", QsColorContrast.contrastRatio(consumed.label, bg) >= 4.5)
                        assertTrue("$scenarioName dark=$globalDark step=$step secondary < 4.5", QsColorContrast.contrastRatio(consumed.secondaryLabel, bg) >= 4.5)
                        assertTrue("$scenarioName dark=$globalDark step=$step action < 4.5", QsColorContrast.contrastRatio(consumed.action, bg) >= 4.5)
                        assertTrue("$scenarioName dark=$globalDark step=$step danger < 4.5", QsColorContrast.contrastRatio(consumed.danger, bg) >= 4.5)
                        assertTrue("$scenarioName dark=$globalDark step=$step outline < 3.0", QsColorContrast.contrastRatio(consumed.outline, bg) >= 3.0)
                    }
                    assertTrue("$scenarioName step=$step onAction/action < 4.5", QsColorContrast.contrastRatio(consumed.onAction, consumed.action) >= 4.5)
                    assertTrue(
                        "$scenarioName step=$step onAction pressed < 4.5",
                        QsColorContrast.contrastRatio(consumed.onAction, QsColorContrast.pressedBackground(consumed.action, consumed.onAction)) >= 4.5,
                    )
                    assertTrue("$scenarioName step=$step onSelected < 4.5", QsColorContrast.contrastRatio(consumed.onSelected, consumed.selectedSurface) >= 4.5)
                    assertTrue("$scenarioName step=$step onDanger < 4.5", QsColorContrast.contrastRatio(consumed.onDanger, consumed.danger) >= 4.5)
                }
            }
        }
    }

    @Test
    fun legacyWithAccentNullOnTransitionPaletteNeverDegradesActionContrast() {
        for (step in 0..100) {
            val mid = lerpQsColors(LightQsColors, DarkQsColors, step / 100f)
            val reapplied = mid.withAccent(null)
            assertEquals("accent alias must match action", reapplied.action, reapplied.accent)
            assertTrue(
                "legacy withAccent(null) at step=$step action/bg < 4.5",
                QsColorContrast.contrastRatio(reapplied.action, reapplied.background) >= 4.5,
            )
            assertTrue(
                "legacy withAccent(null) at step=$step onAction/action < 4.5",
                QsColorContrast.contrastRatio(reapplied.onAction, reapplied.action) >= 4.5,
            )
        }
    }
}
