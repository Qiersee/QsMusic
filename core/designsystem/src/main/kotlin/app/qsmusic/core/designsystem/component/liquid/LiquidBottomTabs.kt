// Adapted from Kyant0/AndroidLiquidGlass LiquidBottomTabs.kt (Apache-2.0), Backdrop catalog,
// via the MorningOS port (press-anywhere tracking).
// https://github.com/Kyant0/AndroidLiquidGlass/blob/kmp/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidBottomTabs.kt
package app.qsmusic.core.designsystem.component.liquid

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.qsmusic.core.designsystem.component.qsFocusRing
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import app.qsmusic.core.designsystem.component.GlassTab
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.component.rememberFrostedBackdrop
import app.qsmusic.core.designsystem.component.LocalGlassLevel
import app.qsmusic.core.designsystem.component.glassTone
import app.qsmusic.core.designsystem.component.drawFrostedTint
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** The tab bar is the original catalog component scaled down uniformly to this factor. */
const val LiquidTabScale = 0.9f

private val S = LiquidTabScale

/**
 * Floating liquid-glass tab bar: a refractive capsule with a sliding glass bubble.
 * Pressing anywhere on the bar sends the bubble under the finger; it follows while held and
 * settles on the nearest tab on release.
 */
@Composable
fun LiquidBottomTabs(
    tabs: List<GlassTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    barHeight: androidx.compose.ui.unit.Dp = (64f * S).dp,
) {
    val tabsCount = tabs.size
    if (tabsCount == 0) return
    val effectiveBarHeight = barHeight.coerceAtLeast((64f * S).dp)
    val effectiveInnerHeight = (effectiveBarHeight - (8f * S).dp).coerceAtLeast((56f * S).dp)
    val colors = Qs.colors
    val legacy = android.os.Build.VERSION.SDK_INT < 31
    val accentColor = colors.accent
    val level = LocalGlassLevel.current
    val containerColor = colors.glassTint.glassTone(level)
    val rimAlpha = if (colors.isDark) 0.22f else 1f
    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(modifier.selectableGroup(), contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val edge = with(density) { (4f * S).dp.toPx() }
        val tabWidth = (constraints.maxWidth.toFloat() - edge * 2) / tabsCount

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) { (4f * S).dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction)) }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        val latestSelection = rememberUpdatedState(selectedIndex)
        val latestCommit = rememberUpdatedState(onSelect)
        var currentIndex by remember { mutableIntStateOf(selectedIndex) }
        val drag = remember(animationScope, tabWidth, tabsCount, isLtr) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedIndex.toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = 78f / 56f,
                onDragStarted = {},
                onDragStopped = {
                    val target = targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                    currentIndex = target
                    animateToValue(target.toFloat())
                    animationScope.launch { offsetAnimation.animateTo(0f, spring(1f, 300f, 0.5f)) }
                    latestCommit.value(target)
                },
                onDrag = { _, dragAmount ->
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat()),
                    )
                    animationScope.launch { offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x) }
                },
            )
        }
        // Follow outside changes (back navigation).
        LaunchedEffect(Unit) {
            snapshotFlow { latestSelection.value }.collectLatest {
                currentIndex = it
                drag.animateToValue(it.toFloat())
            }
        }

        val highlight = remember(animationScope, drag, tabWidth, isLtr) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, _ ->
                    Offset(
                        if (isLtr) (drag.value + 0.5f) * tabWidth + panelOffset
                        else size.width - (drag.value + 0.5f) * tabWidth + panelOffset,
                        size.height / 2f,
                    )
                },
            )
        }

        val row: @Composable RowScope.(mirrored: Boolean) -> Unit = { mirrored ->
            tabs.forEachIndexed { index, tab ->
                // Only the icon the bubble is over gets the accent colour, blended by overlap.
                val inside = (1f - abs(drag.value - index)).coerceIn(0f, 1f)
                val tint = if (mirrored) Color.White else lerpColor(colors.label, accentColor, inside)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(
                            if (mirrored) Modifier.clearAndSetSemantics {}.focusProperties { canFocus = false }
                            else Modifier
                                .qsFocusRing(Capsule())
                                .selectable(index == selectedIndex, interactionSource = null, indication = null, role = Role.Tab) { onSelect(index) }
                                .semantics(mergeDescendants = true) { contentDescription = tab.contentDescription },
                        )
                        .graphicsLayer {
                            val scale = if (mirrored) lerp(1f, 1.2f, drag.pressProgress) else 1f
                            scaleX = scale; scaleY = scale
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy((3f * S).dp, Alignment.CenterVertically),
                ) {
                    Icon(painterResource(tab.icon), null, Modifier.size((22.5f * S).dp), tint = tint)
                    Text(
                        tab.label,
                        color = tint,
                        style = TextStyle(
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // The bar itself.
        Row(
            Modifier
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = rememberFrostedBackdrop(backdrop),
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur((8f * S).dp.toPx())
                        lens((24f * S).dp.toPx(), (24f * S).dp.toPx())
                    },
                    layerBlock = {
                        val scale = lerp(1f, 1f + (16f * S).dp.toPx() / size.width, drag.pressProgress)
                        scaleX = scale; scaleY = scale
                    },
                    highlight = { Highlight.Default.copy(alpha = rimAlpha) },
                    onDrawSurface = { if (legacy) drawFrostedTint(colors.background, level = level) else drawRect(containerColor) },
                )
                .then(highlight.modifier)
                .height(effectiveBarHeight)
                .fillMaxWidth()
                .padding((4f * S).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { row(false) }

        // Invisible accent-tinted copy of the icons; the bubble refracts it, so icons under it turn accent.
        if (!legacy) Row(
            Modifier
                .clearAndSetSemantics {}
                .alpha(0f)
                .layerBackdrop(tabsBackdrop)
                .graphicsLayer { translationX = panelOffset }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        val progress = drag.pressProgress
                        vibrancy()
                        blur((8f * S).dp.toPx())
                        lens((24f * S).dp.toPx() * progress, (24f * S).dp.toPx() * progress)
                    },
                    highlight = { Highlight.Default.copy(alpha = drag.pressProgress * rimAlpha) },
                    onDrawSurface = { drawRect(containerColor) },
                )
                .then(highlight.modifier)
                .height(effectiveInnerHeight)
                .fillMaxWidth()
                .padding(horizontal = (4f * S).dp)
                .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
            verticalAlignment = Alignment.CenterVertically,
        ) { row(true) }

        // The glass bubble.
        Box(
            Modifier
                .padding(horizontal = (4f * S).dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) drag.value * tabWidth + panelOffset
                        else size.width - (drag.value + 1f) * tabWidth + panelOffset
                }
                .drawBackdrop(
                    backdrop = if (legacy) com.kyant.backdrop.backdrops.emptyBackdrop() else rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { Capsule() },
                    effects = {
                        val progress = drag.pressProgress
                        lens((10f * S).dp.toPx() * progress, (14f * S).dp.toPx() * progress, chromaticAberration = true)
                    },
                    highlight = { Highlight.Default.copy(alpha = drag.pressProgress * rimAlpha) },
                    shadow = { Shadow(alpha = drag.pressProgress) },
                    innerShadow = { InnerShadow(radius = (8f * S).dp * drag.pressProgress, alpha = drag.pressProgress) },
                    layerBlock = {
                        scaleX = drag.scaleX
                        scaleY = drag.scaleY
                        val velocity = drag.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = drag.pressProgress
                        drawRect(if (colors.isDark) Color.White.copy(0.1f) else Color.Black.copy(0.1f), alpha = 1f - progress)
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                        if (legacy) drawRect(colors.accent.copy(alpha = 0.09f + progress * 0.09f))
                    },
                )
                .height(effectiveInnerHeight)
                .fillMaxWidth(1f / tabsCount),
        )

        // Whole-bar gesture layer: press anywhere and the bubble jumps under the finger and follows it.
        // Consumed in the Initial pass so the tabs' own clicks don't navigate twice; screen readers
        // still use the tabs' semantics.
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(drag, tabWidth, isLtr) {
                    fun valueAt(x: Float): Float {
                        val local = if (isLtr) x else size.width - x
                        return ((local - edge) / tabWidth - 0.5f).fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down.consume()
                        drag.press()
                        highlight.start(down.position)
                        drag.updateValue(valueAt(down.position.x))
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                            val x = change.position.x
                            // Past either end the whole bar is pulled along a little.
                            val over = x - x.fastCoerceIn(0f, size.width.toFloat())
                            animationScope.launch { offsetAnimation.snapTo(over * 0.3f) }
                            drag.updateValue(valueAt(x))
                            highlight.move(change.position)
                        }
                        with(drag) { onDragStopped() }
                        drag.release()
                        highlight.end()
                    }
                },
        )
    }
}
