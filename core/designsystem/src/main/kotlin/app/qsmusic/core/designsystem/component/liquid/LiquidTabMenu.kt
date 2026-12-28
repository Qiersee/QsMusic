//
package app.qsmusic.core.designsystem.component.liquid

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntRect
import app.qsmusic.core.designsystem.theme.QsColorContrast
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.qsmusic.core.designsystem.R as DesignR
import app.qsmusic.core.designsystem.component.qsFocusRing
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import app.qsmusic.core.designsystem.component.GlassTab
import app.qsmusic.core.designsystem.component.LocalGlassLevel
import app.qsmusic.core.designsystem.component.drawFrostedTint
import app.qsmusic.core.designsystem.component.liquidGlass
import app.qsmusic.core.designsystem.component.rememberFrostedBackdrop
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.LocalGlassAppearance
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.InteractiveHighlight as GlasmioInteractiveHighlight
import io.github.neoruaa.glasmio.glass.LocalGlassBackdrop
import io.github.neoruaa.glasmio.glass.NativeControlLensStyle
import io.github.neoruaa.glasmio.glass.nativeControlLens
import io.github.neoruaa.glasmio.glass.navigationGlassBackground
import io.github.neoruaa.glasmio.glass.rememberMorphingNavigationGlass
import io.github.neoruaa.glasmio.glass.rememberNavigationInnerShadows
import io.github.neoruaa.glasmio.glass.render.backdrops.emptyBackdrop as glasmioEmptyBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop as glasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCombinedBackdrop as rememberGlasmioCombinedBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop as rememberGlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.ProvideGlassMaterialContext
import io.github.neoruaa.glasmio.glass.render.drawPlainBackdrop
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

val TabMenuButtonSize: Dp = 52.dp

private val ItemHeight = 54.dp
private val Pad = 4.dp

@Composable
fun LiquidTabMenu(
    items: List<GlassTab>,
    selectedIndex: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    liquid: Boolean = false,
    itemHeight: Dp = ItemHeight,
    expandedWidth: Dp = TabMenuButtonSize,
) {
    val count = items.size
    if (count == 0) return

    val colors = Qs.colors
    val level = LocalGlassLevel.current
    val legacy = Build.VERSION.SDK_INT < 31
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()
    val maxIndex = (count - 1).toFloat()

    val glasmioBackdrop = LocalGlassBackdrop.current
    val glassColors = LocalGlassColors.current
    val appearance = LocalGlassAppearance.current
    val materialContext = rememberGlassMaterialContext()
    val innerShadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = 0.5f)
    val trackBackdrop = rememberGlasmioLayerBackdrop()
    val labelsBackdrop = rememberGlasmioLayerBackdrop()
    val indicatorBackdrop = rememberGlasmioCombinedBackdrop(glasmioBackdrop, trackBackdrop)

    val open = remember { Animatable(0f) }
    val bubble = remember { Animatable(0f) }
    val drag = remember(scope, count) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedIndex.coerceIn(0, count - 1).toFloat(),
            valueRange = 0f..maxIndex,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.04f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> },
        )
    }

    val latestSelected by rememberUpdatedState(selectedIndex.coerceIn(0, count - 1))
    val latestExpanded by rememberUpdatedState(expanded)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestExpand by rememberUpdatedState(onExpandedChange)

    val triggerFocus = remember { FocusRequester() }
    val itemFocusRequesters = remember(count) { List(count) { FocusRequester() } }
    var wasExpanded by remember { mutableStateOf(false) }
    val collapsedStateDesc = stringResource(DesignR.string.nav_menu_collapsed)
    val expandedPaneTitle = stringResource(DesignR.string.nav_menu_expanded)

    BackHandler(enabled = expanded) {
        latestExpand(false)
    }

    LaunchedEffect(expanded) {
        if (expanded) {
            wasExpanded = true
            launch { open.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 460f)) }
            launch { bubble.animateTo(1f, spring(dampingRatio = 1f, stiffness = 620f)) }
            itemFocusRequesters.getOrNull(latestSelected)?.let { runCatching { it.requestFocus() } }
        } else {
            launch { bubble.animateTo(0f, spring(dampingRatio = 1f, stiffness = 780f)) }
            launch { open.animateTo(0f, spring(dampingRatio = 0.90f, stiffness = 540f)) }
            if (wasExpanded) {
                wasExpanded = false
                runCatching { triggerFocus.requestFocus() }
            }
        }
    }
    LaunchedEffect(selectedIndex) {
        if (!latestExpanded) drag.updateValue(selectedIndex.coerceIn(0, count - 1).toFloat())
    }

    with(density) {
        val buttonPx = TabMenuButtonSize.toPx()
        val effectiveItemHeight = itemHeight.coerceAtLeast(ItemHeight)
        val effectiveExpandedWidth = expandedWidth.coerceAtLeast(TabMenuButtonSize)
        val itemPx = effectiveItemHeight.toPx()
        val expandedWidthPx = effectiveExpandedWidth.toPx()
        val padPx = Pad.toPx()
        fun widthPx(p: Float) = lerp(buttonPx, expandedWidthPx, p)
        fun heightPx(p: Float) = lerp(buttonPx, itemPx * count + padPx * 2f, p)
        fun centerFromBottom(index: Float, p: Float) = lerp(buttonPx / 2f, padPx + (index + 0.5f) * itemPx, p)
        fun indexAt(fromBottom: Float) = ((fromBottom - padPx) / itemPx - 0.5f).fastCoerceIn(0f, maxIndex)

        // Measure inside the actual menu, excluding the two end pads. A collapsed
        // trigger, a moving lens and the legacy/frosted surfaces never request a copy.
        var menuArea by remember(count, itemPx, expandedWidthPx) { mutableStateOf<IntRect?>(null) }
        val settled by remember(open, drag) {
            derivedStateOf { !open.isRunning && open.value == 1f && drag.pressProgress <= .01f }
        }
        val adaptive = !legacy && liquid && expanded
        val inks = if (adaptive && settled) {
            rememberMenuInks(menuArea, count, latestSelected, colors.label, colors.accent)
        } else null

        val gesture = remember { GestureState() }
        val highlight = remember(scope, drag, open) {
            GlasmioInteractiveHighlight(scope) { size, _ ->
                val cy = size.height - centerFromBottom(drag.value, open.value)
                Offset(size.width / 2f, cy.coerceIn(0f, size.height))
            }
        }
        val pressProgressState = remember(drag) { derivedStateOf { drag.pressProgress } }
        val morphing by remember(open) { derivedStateOf { open.value in 0.002f..0.998f } }
        val swellBlock: GraphicsLayerScope.() -> Unit = remember(drag) {
            {
                val longDim = maxOf(size.width, size.height).coerceAtLeast(1f)
                val s = lerp(1f, 1f + 4.dp.toPx() / longDim, drag.pressProgress)
                scaleX = s
                scaleY = s
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
        }

        fun moveBubble(to: Float) {
            gesture.target = to
            val rounded = to.fastRoundToInt()
            if (rounded != gesture.lastTick) {
                if (gesture.lastTick != -1) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                gesture.lastTick = rounded
            }
            drag.updateValue(to)
        }

        fun commit(index: Int, fromTouch: Boolean = true) {
            if (fromTouch) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            drag.updateValue(index.toFloat())
            drag.release()
            highlight.cancelPress()
            latestSelect(index)
            latestExpand(false)
        }

        @Composable
        fun BoxScope.ItemsLayer(lifted: Boolean) {
            items.forEachIndexed { index, item ->
                val pinned = index == latestSelected
                val isActionTail = count > 1 && index == count - 1
                val interactiveItem = !lifted && expanded
                val itemModifier = if (interactiveItem) {
                    Modifier
                        .qsFocusRing(Capsule())
                        .focusRequester(itemFocusRequesters[index])
                        // Items are indexed from the bottom. A directional key at an
                        // edge must not reach playback controls behind the open menu.
                        .focusProperties {
                            up = itemFocusRequesters.getOrNull(index + 1) ?: FocusRequester.Cancel
                            down = itemFocusRequesters.getOrNull(index - 1) ?: FocusRequester.Cancel
                            left = FocusRequester.Cancel
                            right = FocusRequester.Cancel
                            next = itemFocusRequesters[(index + count - 1) % count]
                            previous = itemFocusRequesters[(index + 1) % count]
                        }
                        .onKeyEvent { event ->
                            if (event.type == KeyEventType.KeyUp &&
                                (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar || event.key == Key.DirectionCenter)
                            ) {
                                commit(index, fromTouch = false)
                                true
                            } else false
                        }
                        .focusable()
                        .clearAndSetSemantics {
                            role = if (isActionTail) Role.Button else Role.Tab
                            if (!isActionTail) selected = pinned
                            contentDescription = item.contentDescription
                            onClick {
                                commit(index, fromTouch = false)
                                true
                            }
                        }
                } else {
                    Modifier
                        .clearAndSetSemantics {}
                        .focusProperties { canFocus = false }
                }
                Box(
                    Modifier
                        .layout { measurable, constraints ->
                            val w = constraints.maxWidth
                            val ih = itemPx.fastRoundToInt()
                            val placeable = measurable.measure(Constraints.fixed(w, ih))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                val cy = constraints.maxHeight - centerFromBottom(index.toFloat(), open.value)
                                placeable.place(0, (cy - ih / 2f).fastRoundToInt())
                            }
                        }
                        .graphicsLayer {
                            val p = open.value.fastCoerceIn(0f, 1f)
                            alpha = if (pinned) 1f else ((p - 0.25f) / 0.75f).fastCoerceIn(0f, 1f)
                            val s = if (lifted) lerp(1f, 1.16f, drag.pressProgress) else 1f
                            scaleX = s
                            scaleY = s
                        }
                        .then(itemModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    val p = open.value.fastCoerceIn(0f, 1f)
                    val itemColor = when {
                        lifted -> glassColors.accent
                        pinned -> lerpColor(
                            colors.label,
                            lerpColor(colors.accent, colors.label, drag.pressProgress),
                            p,
                        )
                        else -> colors.label
                    }
                    val ink = if (lifted) null else inks?.getOrNull(index)
                    val textColor = ink?.label ?: itemColor
                    val lightInk = if (ink == null) colors.isDark else QsColorContrast.relativeLuminance(textColor) > .18
                    Icon(
                        painterResource(item.icon),
                        null,
                        tint = ink?.icon ?: itemColor,
                        modifier = Modifier
                            .graphicsLayer {
                                val q = open.value.fastCoerceIn(0f, 1f)
                                translationY = -(effectiveItemHeight * 0.17f).toPx() * q
                                val s = lerp(24f / 21f, 1f, q)
                                scaleX = s
                                scaleY = s
                            }
                            .size(21.dp),
                    )
                    Text(
                        item.label,
                        color = textColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = TextStyle(
                            // Only the glyphs cast a soft shadow. Keep the user's glass and pill untouched.
                            shadow = if (!legacy && liquid && !lifted) {
                                androidx.compose.ui.graphics.Shadow(
                                    color = if (lightInk) Color.Black.copy(alpha = if (ink?.mixedLabel == true) 1f else .95f)
                                    else Color.White.copy(alpha = if (ink?.mixedLabel == true) 1f else .9f),
                                    offset = Offset.Zero,
                                    blurRadius = with(density) { (if (ink?.mixedLabel == true) 5.dp else 1.25.dp).toPx() },
                                )
                            } else null,
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (lifted || pinned) FontWeight.SemiBold else FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        modifier = Modifier.graphicsLayer {
                            val q = open.value.fastCoerceIn(0f, 1f)
                            alpha = ((q - 0.42f) / 0.58f).fastCoerceIn(0f, 1f)
                            translationY = (effectiveItemHeight * 0.25f).toPx() * q
                        },
                    )
                }
            }
        }

        val morphingSurface = rememberMorphingNavigationGlass(
            backdrop = glasmioBackdrop,
            active = !legacy && liquid && morphing,
            shape = Capsule(),
            tint = glassColors.container,
            navigationMaterial = appearance.usesBackdrop,
            isDark = materialContext.isDark,
            darkFraction = materialContext.darkFraction,
            pressProgress = { pressProgressState.value },
            layerBlock = swellBlock,
        )
        val staticLiquidSurface = remember(
            glasmioBackdrop, glassColors.container, innerShadows, materialContext, appearance, pressProgressState, swellBlock,
        ) {
            Modifier.navigationGlassBackground(
                backdrop = glasmioBackdrop,
                shape = { Capsule() },
                containerColor = glassColors.container,
                navigationMaterial = appearance.usesBackdrop,
                innerShadows = innerShadows,
                isDark = materialContext.isDark,
                appearance = appearance,
                materialContext = materialContext,
                pressProgressState = pressProgressState,
                layerBlock = swellBlock,
            )
        }
        val trackSurfaceModifier: Modifier = when {
            legacy -> Modifier
                .graphicsLayer(swellBlock)
                .drawBackdrop(
                    backdrop = rememberFrostedBackdrop(backdrop, liquid),
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur((if (liquid) 4f else 8f).dp.toPx())
                        lens(10.dp.toPx(), (if (liquid) 22f else 16f).dp.toPx())
                    },
                    onDrawSurface = { drawFrostedTint(colors.background, liquid = liquid, level = level) },
                )
            !liquid -> Modifier
                .graphicsLayer(swellBlock)
                .then(if (appearance.usesBackdrop) Modifier.glasmioLayerBackdrop(trackBackdrop, reuseContent = true) else Modifier)
                .liquidGlass(backdrop)
            morphing -> Modifier
                .then(if (appearance.usesBackdrop) Modifier.glasmioLayerBackdrop(trackBackdrop, reuseContent = true) else Modifier)
                .then(morphingSurface)
                .then(highlight.modifier)
            else -> Modifier
                .then(if (appearance.usesBackdrop) Modifier.glasmioLayerBackdrop(trackBackdrop, reuseContent = true) else Modifier)
                .then(staticLiquidSurface)
                .then(highlight.modifier)
        }

        ProvideGlassMaterialContext(materialContext) {
        val outerFocusAndSemantics = if (!expanded) {
            Modifier
                .qsFocusRing(CircleShape)
                .focusRequester(triggerFocus)
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp &&
                        (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar || event.key == Key.DirectionCenter)
                    ) {
                        latestExpand(true)
                        true
                    } else false
                }
                .focusable()
                .semantics {
                    role = Role.Button
                    contentDescription = items.getOrNull(latestSelected)?.contentDescription ?: ""
                    stateDescription = collapsedStateDesc
                    onClick { latestExpand(true); true }
                }
        } else {
            Modifier
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyUp && (event.key == Key.Escape || event.key == Key.Back)) {
                        latestExpand(false)
                        true
                    } else false
                }
                .semantics {
                    paneTitle = expandedPaneTitle
                }
        }
        Box(
            modifier
                .layout { measurable, _ ->
                    val w = widthPx(open.value.coerceIn(0f, 1f)).fastRoundToInt()
                    val h = heightPx(open.value).fastRoundToInt()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .then(outerFocusAndSemantics)
                .pointerInput(count, itemPx, expandedWidthPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        down.consume()
                        val wasOpen = latestExpanded
                        val startFromBottom = size.height - down.position.y
                        drag.press()
                        if (wasOpen) {
                            gesture.lastTick = -1
                            moveBubble(indexAt(startFromBottom))
                        } else {
                            gesture.target = latestSelected.toFloat()
                            gesture.lastTick = latestSelected
                            drag.updateValue(gesture.target)
                            latestExpand(true)
                        }
                        var dragging = wasOpen
                        var released = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) {
                                // During a fast upward swipe the top edge still trails the finger.
                                // Use the final vertical reach, but keep the live horizontal guard
                                // so releasing over the adjacent mini player still cancels.
                                val point = change.position
                                val distance = size.height - point.y
                                if (!dragging && abs(distance - startFromBottom) > touchSlop) dragging = true
                                val reach = if (dragging && !wasOpen) heightPx(1f) else size.height.toFloat()
                                released = point.x in 0f..size.width.toFloat() && distance in 0f..reach
                                if (released && dragging) moveBubble(indexAt(distance))
                                break
                            }
                            val fromBottom = size.height - change.position.y
                            if (!dragging && abs(fromBottom - startFromBottom) > touchSlop) dragging = true
                            if (dragging) moveBubble(indexAt(fromBottom))
                        }
                        if (released && dragging && (latestExpanded || !wasOpen)) {
                            commit(gesture.target.fastRoundToInt().fastCoerceIn(0, count - 1))
                        } else {
                            if (dragging) {
                                drag.updateValue(latestSelected.toFloat())
                                if (!released) latestExpand(false)
                            }
                            drag.release()
                            highlight.cancelPress()
                        }
                    }
                },
        ) {
            androidx.compose.runtime.key(backdrop, !legacy && liquid && morphing) {
                Box(Modifier.matchParentSize().then(trackSurfaceModifier))
            }

            val idlePillAlpha = bubble.value * (1f - drag.pressProgress).coerceIn(0f, 1f)
            if (idlePillAlpha > 0.01f) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer(swellBlock)
                        .clearAndSetSemantics {},
                ) {
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                val bw = (constraints.maxWidth - padPx * 2f).fastRoundToInt().coerceAtLeast(1)
                                val bh = itemPx.fastRoundToInt().coerceAtLeast(1)
                                val placeable = measurable.measure(Constraints.fixed(bw, bh))
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    val cy = constraints.maxHeight - centerFromBottom(drag.value, open.value)
                                    placeable.place(padPx.fastRoundToInt(), (cy - bh / 2f).fastRoundToInt())
                                }
                            }
                            .graphicsLayer { alpha = idlePillAlpha }
                            .clip(Capsule())
                            .background((if (colors.isDark) Color.White else Color.Black).copy(alpha = if (colors.isDark) 0.14f else 0.09f)),
                    )
                }
            }

            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer(swellBlock)
                    .clip(Capsule())
                    .then(if (adaptive) Modifier.onGloballyPositioned { coordinates ->
                        if (coordinates.size.height == heightPx(1f).fastRoundToInt()) {
                            val origin = coordinates.positionInWindow()
                            val x = origin.x.fastRoundToInt()
                            val y = origin.y.fastRoundToInt()
                            val pad = padPx.fastRoundToInt()
                            menuArea = IntRect(x, y + pad, x + coordinates.size.width, y + coordinates.size.height - pad)
                        }
                    } else Modifier),
            ) { ItemsLayer(lifted = false) }

            val liftedActive = !legacy && appearance.usesRefraction && bubble.value > 0.01f && drag.pressProgress > 0.01f
            if (liftedActive) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clearAndSetSemantics {}
                        .focusProperties { canFocus = false }
                        .alpha(0f)
                        .glasmioLayerBackdrop(labelsBackdrop)
                        .drawWithContent {
                            if (drawContext.graphicsLayer === labelsBackdrop.graphicsLayer) drawContent()
                        }
                        .graphicsLayer(swellBlock),
                ) { ItemsLayer(lifted = true) }
            }

            if (liftedActive) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer(swellBlock)
                        .clearAndSetSemantics {},
                ) {
                    Box(
                        Modifier
                            .layout { measurable, constraints ->
                                val bw = (constraints.maxWidth - padPx * 2f).fastRoundToInt().coerceAtLeast(1)
                                val bh = itemPx.fastRoundToInt().coerceAtLeast(1)
                                val placeable = measurable.measure(Constraints.fixed(bw, bh))
                                layout(constraints.maxWidth, constraints.maxHeight) {
                                    val cy = constraints.maxHeight - centerFromBottom(drag.value, open.value)
                                    placeable.place(padPx.fastRoundToInt(), (cy - bh / 2f).fastRoundToInt())
                                }
                            }
                            .graphicsLayer { alpha = (bubble.value * drag.pressProgress).coerceIn(0f, 1f) },
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .layout { measurable, constraints ->
                                    val progress = drag.pressProgress
                                    val w = (constraints.maxWidth + 12.dp.toPx() * progress).roundToInt().coerceAtLeast(1)
                                    val h = (constraints.maxHeight + 10.dp.toPx() * progress).roundToInt().coerceAtLeast(1)
                                    val child = measurable.measure(Constraints.fixed(w, h))
                                    layout(constraints.maxWidth, constraints.maxHeight) {
                                        child.place((constraints.maxWidth - w) / 2, (constraints.maxHeight - h) / 2)
                                    }
                                }
                                .drawPlainBackdrop(
                                    backdrop = indicatorBackdrop,
                                    shape = { Capsule() },
                                    effects = {
                                        nativeControlLens(
                                            style = NativeControlLensStyle.TabBarIndicator,
                                            liftProgress = drag.pressProgress,
                                            isDark = materialContext.isDark,
                                            liftedContent = labelsBackdrop,
                                        )
                                    },
                                    layerBlock = {
                                        val velocity = drag.velocity / 12f
                                        scaleY = drag.scaleY / (1f - (velocity * 0.55f).fastCoerceIn(-0.14f, 0.14f))
                                        scaleX = drag.scaleX * (1f - (velocity * 0.20f).fastCoerceIn(-0.12f, 0.12f))
                                    },
                                ),
                        )
                    }
                }
            }
        }
        }
    }
}

private class GestureState {
    var lastTick = -1
    var target = 0f
}
