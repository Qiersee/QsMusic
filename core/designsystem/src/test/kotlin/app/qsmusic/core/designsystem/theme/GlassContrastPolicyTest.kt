package app.qsmusic.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassContrastPolicyTest {

    private val seeds: List<Pair<String, Color?>> = listOf(
        "default" to null,
        "brightYellow" to Color(0xFFFFEE00),
        "saturatedCyan" to Color(0xFF00E5B8),
        "pureBlack" to Color(0xFF000000),
        "pureWhite" to Color(0xFFFFFFFF),
        "coverWarmGold" to Color(0xFFE8D85A),
    )

    @Test
    fun navigationInkProtectsTheReferenceTonesAndObservedLegacySamples() {
        for (dark in listOf(false, true)) {
            val samples = if (dark) listOf(Color(0xFF595963), Color(0xFF483D41), Color(0xFF43373C))
                else listOf(Color(0xFFD8D8DC), Color(0xFFF9EDEF))
            for ((_, seed) in seeds) {
                val base = seed ?: if (dark) DarkQsColors.action else LightQsColors.action
                val ink = GlassContrastPolicy.navigationInk(base, dark)
                for (bg in samples) assertTrue(QsColorContrast.contrastRatio(ink, bg) >= 4.5)
            }
        }
    }

    @Test
    fun navBarSelectedAndUnselectedTextMeet45AcrossAllBackdropsSeedsAnd101Steps() {
        for (isLiquid in listOf(false, true)) {
            for ((seedName, seed) in seeds) {
                val light = LightQsColors.withAccent(seed)
                val dark = DarkQsColors.withAccent(seed)
                for (step in 0..100) {
                    val f = step / 100f
                    val chrome = lerpQsColors(light, dark, f)
                    val backing = GlassContrastPolicy.navBackingFor(f, chrome, isLiquid = isLiquid)

                    val (uName, uRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(
                        foreground = chrome.label,
                        overlays = listOf(backing.capsuleInnerScrim),
                    )
                    assertTrue(
                        "Unselected nav label failed: liquid=$isLiquid seed=$seedName step=$step backdrop=$uName ratio=$uRatio",
                        uRatio >= QsColorContrast.MIN_TEXT_CONTRAST,
                    )

                    val (sName, sRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(
                        foreground = chrome.action,
                        overlays = listOf(backing.capsuleInnerScrim, backing.selectedPillBacking),
                    )
                    assertTrue(
                        "Selected nav label failed: liquid=$isLiquid seed=$seedName step=$step backdrop=$sName ratio=$sRatio",
                        sRatio >= QsColorContrast.MIN_TEXT_CONTRAST,
                    )
                }
            }
        }
    }

    @Test
    fun miniPlayerTitleSubtitleAndFailureMeet45AcrossExtremeBackdrops() {
        for (isLiquid in listOf(false, true)) {
            for ((seedName, seed) in seeds) {
                val light = LightQsColors.withAccent(seed)
                val dark = DarkQsColors.withAccent(seed)
                for (f in listOf(0f, 0.25f, 0.49f, 0.50f, 0.75f, 1f)) {
                    val chrome = lerpQsColors(light, dark, f)
                    val scrim = GlassContrastPolicy.miniPlayerInnerScrim(f, isLiquid = isLiquid)

                    val (tName, tRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(chrome.label, listOf(scrim))
                    assertTrue("Mini title failed: liquid=$isLiquid seed=$seedName f=$f bg=$tName ratio=$tRatio", tRatio >= 4.5)

                    val (subName, subRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(chrome.secondaryLabel, listOf(scrim))
                    assertTrue("Mini subtitle failed: liquid=$isLiquid seed=$seedName f=$f bg=$subName ratio=$subRatio", subRatio >= 4.5)

                    val (actName, actRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(chrome.action, listOf(scrim))
                    assertTrue("Mini failure/action failed: liquid=$isLiquid seed=$seedName f=$f bg=$actName ratio=$actRatio", actRatio >= 4.5)
                }
            }
        }
    }

    @Test
    fun overlayBannerScrimMeets45OnBothLightAndDarkSurfaces() {
        for (onDark in listOf(false, true)) {
            val palette = chromePaletteForSurface(onDark).withAccent(null)
            val scrim = GlassContrastPolicy.overlayInnerScrim(onDark)
            val (lName, lRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(palette.label, listOf(scrim))
            assertTrue("Banner title failed: onDark=$onDark bg=$lName ratio=$lRatio", lRatio >= 4.5)
            val (sName, sRatio) = GlassContrastPolicy.worstContrastAcrossBackdrops(palette.secondaryLabel, listOf(scrim))
            assertTrue("Banner icon failed: onDark=$onDark bg=$sName ratio=$sRatio", sRatio >= 4.5)
        }
    }
}
