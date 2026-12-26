package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomChromeLayoutTest {
    @Test
    fun designBSpendsMarginsBeforeShrinkingPlayer() {
        val closed = planDesignBRow(576, 104, 104, 16, .9f, true)
        assertEquals(DesignBRow(29, 149, 398), closed)
        val exact = planDesignBRow(576, 162, 104, 16, .9f, true)
        assertEquals(DesignBRow(0, 178, 398), exact)
        assertEquals(397, planDesignBRow(576, 163, 104, 16, .9f, true).playerWidth)
        assertEquals(326, planDesignBRow(576, 234, 104, 16, .9f, true).playerWidth)
    }

    @Test
    fun designBHasNoOverlapAtAnyExpansionFrame() {
        for (width in listOf(576, 577, 656, 760)) {
            for (menu in 104..248) {
                val row = planDesignBRow(width, menu, 104, 16, .9f, true)
                assertEquals(row.menuStart + menu + 16, row.playerStart)
                assertTrue(row.menuStart >= 0 && row.playerStart + row.playerWidth <= width)
                assertTrue(row.playerWidth >= 312) // 156 dp, including the primary 48 dp button
                assertEquals(0, planDesignBRow(width, menu, 104, 16, .9f, false).playerWidth)
            }
        }
    }

    @Test
    fun branchResolutionCoversAllFourPaths() {
        assertEquals(BottomNavBranch.DesignBMenu, resolveBottomNavBranch(designB = true, tabCount = 5, sdkInt = 31))
        assertEquals(BottomNavBranch.SingleTabCircle, resolveBottomNavBranch(designB = false, tabCount = 1, sdkInt = 31))
        assertEquals(BottomNavBranch.LegacyLiquidApi29, resolveBottomNavBranch(designB = false, tabCount = 5, sdkInt = 30))
        assertEquals(BottomNavBranch.DefaultGlasmioApi31, resolveBottomNavBranch(designB = false, tabCount = 5, sdkInt = 31))
    }

    @Test
    fun miniPlayerHeightPreservesBaselineAt1xAndExpandsAt15xAnd20x() {
        val m10 = computeMiniPlayerMetrics(18f, 15f, availableWidthDp = 288f, isSideBySide = false, hasFailure = false)
        assertEquals(52f, m10.heightDp, 0.01f)
        assertTrue(m10.showSubtitle)

        val m15 = computeMiniPlayerMetrics(27f, 22.5f, availableWidthDp = 288f, isSideBySide = false, hasFailure = false)
        assertTrue("1.5x should fit 27+22.5+14=63.5 -> >=64 dp, got ${m15.heightDp}", m15.heightDp >= 64f)
        assertTrue(m15.showSubtitle)

        val m20 = computeMiniPlayerMetrics(36f, 30f, availableWidthDp = 288f, isSideBySide = false, hasFailure = false)
        assertTrue("2.0x should fit 36+30+14=80 dp, got ${m20.heightDp}", m20.heightDp >= 80f)
        assertTrue(m20.showSubtitle)
    }

    @Test
    fun miniPlayerSideBySideYieldsArtistSubtitleWhenTightButNeverHidesFailure() {
        val tightNormal = computeMiniPlayerMetrics(18f, 15f, availableWidthDp = 128f, isSideBySide = true, hasFailure = false)
        assertFalse(tightNormal.showSubtitle)

        val tightFailure = computeMiniPlayerMetrics(18f, 15f, availableWidthDp = 128f, isSideBySide = true, hasFailure = true)
        assertTrue("Failure prompt must never disappear with subtitle yield", tightFailure.showSubtitle)
    }

    @Test
    fun miniPlayerInlinePlanPreservesTitleAndPlayInCollapsed320dp20x() {
        val full320 = planMiniPlayerInlineContent(
            capsuleWidthDp = 288f,
            fontScale = 2.0f,
            actionCount = 2,
            requestedShowSubtitle = true,
            hasFailure = false,
        )
        assertTrue(full320.showArtwork)
        assertTrue(full320.showSubtitle)
        assertFalse(full320.singlePrimaryActionOnly)

        val collapsed320 = planMiniPlayerInlineContent(
            capsuleWidthDp = 168f,
            fontScale = 2.0f,
            actionCount = 2,
            requestedShowSubtitle = true,
            hasFailure = false,
        )
        assertFalse("Collapsed 320dp@2.0x yields artwork for legible song title", collapsed320.showArtwork)
        assertFalse(collapsed320.showSubtitle)
        assertTrue("Collapsed 320dp@2.0x keeps single Play/Pause action", collapsed320.singlePrimaryActionOnly)

        val collapsedFailure = planMiniPlayerInlineContent(
            capsuleWidthDp = 168f,
            fontScale = 2.0f,
            actionCount = 2,
            requestedShowSubtitle = false,
            hasFailure = true,
        )
        assertTrue("Failure subtitle must still show in collapsed 320dp@2.0x", collapsedFailure.showSubtitle)
    }

    @Test
    fun navBarMetricsPreserve58dpAt1xAndGrowAtLargeFontScales() {
        val n10 = computeNavBarMetrics(labelLineHeightDp = 12f, longestLabelWidthDp = 44f)
        assertEquals(58f, n10.barHeightDp, 0.01f)
        assertEquals(50f, n10.itemHeightDp, 0.01f)
        assertEquals(57.6f, n10.legacyBarHeightDp, 0.01f)
        assertEquals(54f, n10.designBItemHeightDp, 0.01f)

        val n15 = computeNavBarMetrics(labelLineHeightDp = 18f, longestLabelWidthDp = 66f)
        assertTrue("1.5x barHeight >= 64 dp, got ${n15.barHeightDp}", n15.barHeightDp >= 64f)
        assertEquals(n15.barHeightDp - 8f, n15.itemHeightDp, 0.01f)
        assertTrue(n15.designBExpandedWidthDp >= 82f)

        val n20 = computeNavBarMetrics(labelLineHeightDp = 24f, longestLabelWidthDp = 88f)
        assertTrue("2.0x barHeight >= 70 dp, got ${n20.barHeightDp}", n20.barHeightDp >= 70f)
        assertTrue("2.0x designB itemHeight >= 65 dp, got ${n20.designBItemHeightDp}", n20.designBItemHeightDp >= 65f)
        assertTrue(n20.designBExpandedWidthDp >= 104f)
    }

    @Test
    fun overflowPlanStepsFullToShortToMoreAndPreservesUserOrder() {
        // Custom user order: Search, Platforms, Library, Home, Me
        fun entries(scale: Float) = listOf(
            NavTabCandidate("Search", "Search", "Search", 32f * scale, 32f * scale),
            NavTabCandidate("Platforms", "Platforms", "Sources", 45f * scale, 37f * scale),
            NavTabCandidate("Library", "Library", "Library", 33f * scale, 33f * scale),
            NavTabCandidate("Home", "Home", "Home", 28f * scale, 28f * scale),
            NavTabCandidate("Me", "Me", "Me", 15f * scale, 15f * scale),
        )
        // 360dp wide @ 1.0x (inner 320px/dp -> 64 per slot, reserve 8 -> 56 available) -> ALL full labels fit!
        val p360 = planBottomNavTabs(entries(1.0f), "Library", availableInnerWidthPx = 320f, slotHorizontalReservePx = 8f, moreLabelWidthPx = 24f)
        assertEquals(NavLabelTier.Full, p360.tier)
        assertEquals(listOf("Search", "Platforms", "Library", "Home", "Me"), p360.visible.map { it.key })
        assertTrue(p360.overflow.isEmpty())

        // 320dp wide @ 1.5x (inner 280 -> 5 slots = 56 - 8 = 48; Platforms full 67.5, short 55.5 -> both > 48 -> triggers More!)
        // At 4 slots (3 visible + More): slot = 70 - 8 = 62 -> Search(48), Sources(55.5), Library(49.5), More(36) ALL fit!
        val p320x15 = planBottomNavTabs(entries(1.5f), "Home", availableInnerWidthPx = 280f, slotHorizontalReservePx = 8f, moreLabelWidthPx = 36f)
        assertEquals(NavLabelTier.OverflowShort, p320x15.tier)
        assertEquals(listOf("Search", "Platforms", "Library"), p320x15.visible.map { it.key })
        assertEquals(listOf("Home", "Me"), p320x15.overflow.map { it.key })
        assertTrue("Selected Home is in overflow", p320x15.selectedInOverflow)

        // 320dp wide @ 2.0x (inner 280 -> 3 slots = 93.3 - 8 = 85.3 -> Search(64), Sources(74), More(48) fit!)
        val p320x20 = planBottomNavTabs(entries(2.0f), "Library", availableInnerWidthPx = 280f, slotHorizontalReservePx = 8f, moreLabelWidthPx = 48f)
        assertTrue(p320x20.overflow.isNotEmpty())
        assertEquals(listOf("Search", "Platforms"), p320x20.visible.map { it.key })
        assertEquals(listOf("Library", "Home", "Me"), p320x20.overflow.map { it.key })
        assertTrue(p320x20.selectedInOverflow)
        // Changing selectedKey to an overflow tab MUST NOT reorder visible slots
        val p320x20Me = planBottomNavTabs(entries(2.0f), "Me", availableInnerWidthPx = 280f, slotHorizontalReservePx = 8f, moreLabelWidthPx = 48f)
        assertEquals(p320x20.visible.map { it.key }, p320x20Me.visible.map { it.key })
    }

    @Test
    fun bottomChromeInsetsSingleCountsSafeAreaAndDropsEmptyMiniLayer() {
        val withMini = computeBottomChromeInsets(
            designB = false,
            hasMiniPlayer = true,
            miniPlayerHeightDp = 80f,
            navBarHeightDp = 70f,
            navigationBarInsetDp = 48f,
        )
        assertEquals(158f, withMini.chromeHeightDp, 0.01f)
        assertEquals(158f + 8f + 48f + 24f, withMini.contentBottomPaddingDp, 0.01f)

        val noMini = computeBottomChromeInsets(
            designB = false,
            hasMiniPlayer = false,
            miniPlayerHeightDp = 80f,
            navBarHeightDp = 70f,
            navigationBarInsetDp = 48f,
        )
        assertEquals(70f, noMini.chromeHeightDp, 0.01f)

        val designBWithTallMini = computeBottomChromeInsets(
            designB = true,
            hasMiniPlayer = true,
            miniPlayerHeightDp = 80f,
            navBarHeightDp = 70f,
            tabMenuButtonSizeDp = 52f,
            navigationBarInsetDp = 48f,
        )
        assertEquals(80f, designBWithTallMini.chromeHeightDp, 0.01f)
    }
}
