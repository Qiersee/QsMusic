package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.DarkQsColors
import app.qsmusic.core.designsystem.theme.LightQsColors
import app.qsmusic.core.designsystem.theme.chromePaletteForSurface
import app.qsmusic.core.designsystem.theme.lerpQsColors
import app.qsmusic.core.designsystem.theme.resolveChromeSurfaceDark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeSurfaceAndMiniPlayerPolicyTest {

    private val darkRoutes = setOf("artist", "album", "playlist")

    @Test
    fun globalDarkWithIndependentLightHomeUsesLightChromeEvenOnColdStart() {
        // Cold start frame 0: route is null, rootRoute is home, homeDark=false, globalDark=true
        val coldStartDark = resolveChromeSurfaceDark(
            route = null,
            rootRoute = "home",
            homeRoute = "home",
            alwaysDarkRoutes = darkRoutes,
            homeDark = false,
            globalDark = true,
            dailyOnDark = false,
            hasPageTint = false,
        )
        assertFalse("Cold start Light Home under Global Dark must use light chrome", coldStartDark)

        // Settled on home
        val homeDark = resolveChromeSurfaceDark(
            route = "home",
            rootRoute = "home",
            homeRoute = "home",
            alwaysDarkRoutes = darkRoutes,
            homeDark = false,
            globalDark = true,
            dailyOnDark = false,
            hasPageTint = false,
        )
        assertFalse(homeDark)

        // Contrast check: lerp(chromePaletteForSurface(false), chromePaletteForSurface(true), 0f) gives >= 4.5:1 on light surface
        val chrome = lerpQsColors(chromePaletteForSurface(false), chromePaletteForSurface(true), 0f)
        assertTrue(contrastRatio(chrome.label, LightQsColors.background) >= 4.5)
        assertTrue(contrastRatio(chrome.secondaryLabel, LightQsColors.background) >= 4.5)
    }

    @Test
    fun globalLightWithIndependentDarkHomeUsesDarkChromeAndDarkContrast() {
        val isDark = resolveChromeSurfaceDark(
            route = "home",
            rootRoute = "home",
            homeRoute = "home",
            alwaysDarkRoutes = darkRoutes,
            homeDark = true,
            globalDark = false,
            dailyOnDark = false,
            hasPageTint = false,
        )
        assertTrue(isDark)
        val chrome = lerpQsColors(LightQsColors, DarkQsColors, 1f)
        assertTrue(contrastRatio(chrome.label, DarkQsColors.background) >= 4.5)
        assertTrue(contrastRatio(chrome.secondaryLabel, DarkQsColors.background) >= 4.5)
    }

    @Test
    fun returningFromDarkSettingsToLightHomeRestoresLightChrome() {
        assertTrue(
            resolveChromeSurfaceDark(
                route = "settings",
                rootRoute = "home",
                homeRoute = "home",
                alwaysDarkRoutes = darkRoutes,
                homeDark = false,
                globalDark = true,
                dailyOnDark = false,
                hasPageTint = false,
            ),
        )
        assertFalse(
            resolveChromeSurfaceDark(
                route = "home",
                rootRoute = "home",
                homeRoute = "home",
                alwaysDarkRoutes = darkRoutes,
                homeDark = false,
                globalDark = true,
                dailyOnDark = false,
                hasPageTint = false,
            ),
        )
    }

    @Test
    fun miniPlayerActionTouchMatchesMeasuredBoundsExactly() {
        // 0 buttons: entire bar opens player
        assertFalse(isMiniPlayerActionTouch(300f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY))
        // 2 buttons measured at [240f, 336f]
        assertFalse(isMiniPlayerActionTouch(239.9f, 240f, 336f))
        assertTrue(isMiniPlayerActionTouch(240f, 240f, 336f))
        assertTrue(isMiniPlayerActionTouch(290f, 240f, 336f))
        assertTrue(isMiniPlayerActionTouch(336f, 240f, 336f))
        assertFalse(isMiniPlayerActionTouch(336.1f, 240f, 336f))
    }
}
