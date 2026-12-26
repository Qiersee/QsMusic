package app.qsmusic.core.designsystem.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

@Immutable
data class DesignBRow(val menuStart: Int, val playerStart: Int, val playerWidth: Int)

/** Use the menu's measured width, including intermediate frames and interrupted animations. */
fun planDesignBRow(
    width: Int,
    menuWidth: Int,
    buttonWidth: Int,
    gap: Int,
    restingScale: Float,
    hasPlayer: Boolean,
): DesignBRow {
    val margin = ((width - (width * restingScale).roundToInt()) / 2).coerceAtLeast(0)
    if (!hasPlayer) return DesignBRow(margin.coerceAtMost((width - menuWidth).coerceAtLeast(0)), width, 0)
    // Spend the two outer margins before asking the player to shed secondary controls.
    val excess = (menuWidth - buttonWidth).coerceAtLeast(0)
    val start = (margin - (excess + 1) / 2).coerceAtLeast(0)
    val end = (margin - excess / 2).coerceAtLeast(0)
    val playerStart = (start + menuWidth + gap).coerceAtMost(width)
    return DesignBRow(start, playerStart, (width - end - playerStart).coerceAtLeast(0))
}

enum class BottomNavBranch {
    SingleTabCircle,
    DefaultGlasmioApi31,
    LegacyLiquidApi29,
    DesignBMenu,
}

fun resolveBottomNavBranch(
    designB: Boolean,
    tabCount: Int,
    sdkInt: Int,
): BottomNavBranch = when {
    designB -> BottomNavBranch.DesignBMenu
    tabCount <= 1 -> BottomNavBranch.SingleTabCircle
    sdkInt < 31 -> BottomNavBranch.LegacyLiquidApi29
    else -> BottomNavBranch.DefaultGlasmioApi31
}

@Immutable
data class MiniPlayerMetrics(
    val heightDp: Float,
    val showSubtitle: Boolean,
)

@Immutable
data class MiniPlayerInlinePlan(
    val showArtwork: Boolean,
    val showSubtitle: Boolean,
    val singlePrimaryActionOnly: Boolean,
)

fun planMiniPlayerInlineContent(
    capsuleWidthDp: Float,
    fontScale: Float,
    actionCount: Int,
    requestedShowSubtitle: Boolean,
    hasFailure: Boolean,
): MiniPlayerInlinePlan {
    val minTitleDp = (64f * fontScale.coerceAtLeast(1f)).coerceIn(64f, 112f)
    val perActionDp = if (actionCount >= 3) 44f else 48f
    val allActionsDp = actionCount * perActionDp
    val horizontalPadDp = 20f
    val artworkBlockDp = 45f

    val fullTitleSpace = capsuleWidthDp - horizontalPadDp - artworkBlockDp - allActionsDp
    if (fullTitleSpace >= minTitleDp) {
        return MiniPlayerInlinePlan(
            showArtwork = true,
            showSubtitle = requestedShowSubtitle || hasFailure,
            singlePrimaryActionOnly = false,
        )
    }
    val singleActionOnly = actionCount > 1
    val reducedActionsDp = if (singleActionOnly) 48f else allActionsDp
    val spaceWithArtwork = capsuleWidthDp - horizontalPadDp - artworkBlockDp - reducedActionsDp
    return MiniPlayerInlinePlan(
        showArtwork = spaceWithArtwork >= minTitleDp,
        showSubtitle = hasFailure,
        singlePrimaryActionOnly = singleActionOnly,
    )
}

fun computeMiniPlayerMetrics(
    titleLineHeightDp: Float,
    subtitleLineHeightDp: Float,
    availableWidthDp: Float,
    isSideBySide: Boolean,
    hasFailure: Boolean,
    minHeightDp: Float = 52f,
): MiniPlayerMetrics {
    val showSubtitle = hasFailure || !isSideBySide || availableWidthDp >= 156f
    val lineGapDp = if (showSubtitle) 2f else 0f
    val verticalPadDp = 12f
    val textBlockDp = if (showSubtitle) {
        titleLineHeightDp + subtitleLineHeightDp + lineGapDp
    } else {
        titleLineHeightDp
    }
    val required = ceil((textBlockDp + verticalPadDp).toDouble()).toFloat()
    val height = maxOf(minHeightDp, required)
    return MiniPlayerMetrics(
        heightDp = height,
        showSubtitle = showSubtitle,
    )
}

@Immutable
data class NavBarMetrics(
    val barHeightDp: Float,
    val itemHeightDp: Float,
    val legacyBarHeightDp: Float,
    val designBItemHeightDp: Float,
    val designBExpandedWidthDp: Float,
)

fun computeNavBarMetrics(
    labelLineHeightDp: Float,
    longestLabelWidthDp: Float,
    minBarHeightDp: Float = 58f,
    minLegacyBarHeightDp: Float = 57.6f,
    minDesignBItemHeightDp: Float = 54f,
    minDesignBWidthDp: Float = 52f,
): NavBarMetrics {
    val requiredBar = ceil((28f + 10f + labelLineHeightDp + 8f).toDouble()).toFloat()
    val barHeight = maxOf(minBarHeightDp, requiredBar)
    val itemHeight = (barHeight - 8f).coerceAtLeast(50f)
    val legacyRequired = ceil((22f + 10f + labelLineHeightDp + 10f).toDouble()).toFloat()
    val legacyHeight = maxOf(minLegacyBarHeightDp, legacyRequired)
    val designBRequiredItem = ceil((21f + 10f + labelLineHeightDp + 10f).toDouble()).toFloat()
    val designBItemHeight = maxOf(minDesignBItemHeightDp, designBRequiredItem)
    val designBWidth = maxOf(minDesignBWidthDp, ceil((longestLabelWidthDp + 16f).toDouble()).toFloat())
        .coerceAtMost(124f)
    return NavBarMetrics(
        barHeightDp = barHeight,
        itemHeightDp = itemHeight,
        legacyBarHeightDp = legacyHeight,
        designBItemHeightDp = designBItemHeight,
        designBExpandedWidthDp = designBWidth,
    )
}

enum class NavLabelTier {
    Full,
    Short,
    OverflowFull,
    OverflowShort,
}

@Immutable
data class NavTabCandidate<T>(
    val key: T,
    val fullLabel: String,
    val shortLabel: String,
    val fullWidthPx: Float,
    val shortWidthPx: Float,
)

@Immutable
data class NavVisibleSlot<T>(
    val key: T,
    val displayLabel: String,
    val fullLabel: String,
)

@Immutable
data class NavOverflowPlan<T>(
    val visible: List<NavVisibleSlot<T>>,
    val overflow: List<NavTabCandidate<T>>,
    val selectedInOverflow: Boolean,
    val tier: NavLabelTier,
)

fun <T> planBottomNavTabs(
    entries: List<NavTabCandidate<T>>,
    selectedKey: T,
    availableInnerWidthPx: Float,
    slotHorizontalReservePx: Float,
    moreLabelWidthPx: Float,
): NavOverflowPlan<T> {
    if (entries.isEmpty()) {
        return NavOverflowPlan(emptyList(), emptyList(), selectedInOverflow = false, tier = NavLabelTier.Full)
    }
    if (entries.size == 1 || availableInnerWidthPx <= 1f) {
        val slots = entries.map { NavVisibleSlot(it.key, it.fullLabel, it.fullLabel) }
        return NavOverflowPlan(slots, emptyList(), selectedInOverflow = false, tier = NavLabelTier.Full)
    }

    fun slotWidthFor(slotCount: Int): Float =
        (availableInnerWidthPx / slotCount.coerceAtLeast(1) - slotHorizontalReservePx).coerceAtLeast(1f)

    val fullSlotWidth = slotWidthFor(entries.size)
    if (entries.all { it.fullWidthPx <= fullSlotWidth }) {
        return NavOverflowPlan(
            visible = entries.map { NavVisibleSlot(it.key, it.fullLabel, it.fullLabel) },
            overflow = emptyList(),
            selectedInOverflow = false,
            tier = NavLabelTier.Full,
        )
    }

    if (entries.all { it.shortWidthPx <= fullSlotWidth }) {
        return NavOverflowPlan(
            visible = entries.map { NavVisibleSlot(it.key, it.shortLabel, it.fullLabel) },
            overflow = emptyList(),
            selectedInOverflow = false,
            tier = NavLabelTier.Short,
        )
    }

    for (visibleCount in (entries.size - 1) downTo 1) {
        val totalSlots = visibleCount + 1
        val sw = slotWidthFor(totalSlots)
        val prefix = entries.take(visibleCount)
        val overflow = entries.drop(visibleCount)
        val selectedInOverflow = overflow.any { it.key == selectedKey }
        if (moreLabelWidthPx <= sw && prefix.all { it.fullWidthPx <= sw }) {
            return NavOverflowPlan(
                visible = prefix.map { NavVisibleSlot(it.key, it.fullLabel, it.fullLabel) },
                overflow = overflow,
                selectedInOverflow = selectedInOverflow,
                tier = NavLabelTier.OverflowFull,
            )
        }
        if (moreLabelWidthPx <= sw && prefix.all { it.shortWidthPx <= sw }) {
            return NavOverflowPlan(
                visible = prefix.map { NavVisibleSlot(it.key, it.shortLabel, it.fullLabel) },
                overflow = overflow,
                selectedInOverflow = selectedInOverflow,
                tier = NavLabelTier.OverflowShort,
            )
        }
    }

    val prefix = entries.take(1)
    val overflow = entries.drop(1)
    return NavOverflowPlan(
        visible = prefix.map { NavVisibleSlot(it.key, it.shortLabel, it.fullLabel) },
        overflow = overflow,
        selectedInOverflow = overflow.any { it.key == selectedKey },
        tier = NavLabelTier.OverflowShort,
    )
}

@Immutable
data class BottomChromeInsets(
    val chromeHeightDp: Float,
    val bottomChromeClearanceDp: Float,
    val contentBottomPaddingDp: Float,
)

fun computeBottomChromeInsets(
    designB: Boolean,
    hasMiniPlayer: Boolean,
    miniPlayerHeightDp: Float,
    navBarHeightDp: Float,
    tabMenuButtonSizeDp: Float = 52f,
    chromeGapDp: Float = 8f,
    chromeBottomMarginDp: Float = 8f,
    navigationBarInsetDp: Float = 0f,
    extraScrollClearanceDp: Float = 24f,
): BottomChromeInsets {
    val chromeHeight = when {
        designB -> if (hasMiniPlayer) maxOf(tabMenuButtonSizeDp, miniPlayerHeightDp) else tabMenuButtonSizeDp
        hasMiniPlayer -> miniPlayerHeightDp + chromeGapDp + navBarHeightDp
        else -> navBarHeightDp
    }
    val clearance = chromeHeight + chromeBottomMarginDp + 16f
    val contentBottom = chromeHeight + chromeBottomMarginDp + navigationBarInsetDp + extraScrollClearanceDp
    return BottomChromeInsets(
        chromeHeightDp = chromeHeight,
        bottomChromeClearanceDp = clearance,
        contentBottomPaddingDp = contentBottom,
    )
}

@Composable
fun rememberMiniPlayerMetrics(
    availableWidthDp: Float,
    isSideBySide: Boolean,
    hasFailure: Boolean,
): MiniPlayerMetrics {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp)
    val subtitleStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp)
    return remember(density.density, density.fontScale, titleStyle, subtitleStyle, availableWidthDp, isSideBySide, hasFailure) {
        val titlePx = measurer.measure("Ag中", style = titleStyle, maxLines = 1).size.height
        val subPx = measurer.measure("Ag中", style = subtitleStyle, maxLines = 1).size.height
        with(density) {
            computeMiniPlayerMetrics(
                titleLineHeightDp = titlePx.toDp().value,
                subtitleLineHeightDp = subPx.toDp().value,
                availableWidthDp = availableWidthDp,
                isSideBySide = isSideBySide,
                hasFailure = hasFailure,
            )
        }
    }
}

@Composable
fun rememberNavBarMetrics(
    labels: List<String>,
): NavBarMetrics {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val navLabelStyle = remember {
        TextStyle(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Medium,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )
    }
    return remember(density.density, density.fontScale, labels) {
        val sampleH = measurer.measure("Ag中", style = navLabelStyle, maxLines = 1).size.height
        val maxW = labels.maxOfOrNull { label ->
            measurer.measure(label, style = navLabelStyle, maxLines = 1, softWrap = false).size.width
        } ?: 0
        with(density) {
            computeNavBarMetrics(
                labelLineHeightDp = sampleH.toDp().value,
                longestLabelWidthDp = maxW.toDp().value,
            )
        }
    }
}
