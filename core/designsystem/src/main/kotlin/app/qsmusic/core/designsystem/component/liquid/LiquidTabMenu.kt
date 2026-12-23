// QsMusic 导航栏「设计 B」——基于 Glasmio（iOS 27 Liquid Glass）原生玻璃体系重做。
// 平时是一颗圆形玻璃键（当前页图标）；点按或按住上拖，圆键向上平滑变形为竖向胶囊，
// 自下而上依次为各入口与「回到顶部」；松手选中或再次点选后平滑缩回圆形。
//
// 材质与折射架构严格对齐 Glasmio（GlassBottomBar / GlasmioTabBar）：
// - 液态玻璃：变形过程使用 rememberMorphingNavigationGlass，静置使用 navigationGlassBackground + InteractiveHighlight；
// - 磨砂玻璃：与设计 A 底栏、迷你播放条共享同一 Modifier.liquidGlass(backdrop)；
// - 滑动气泡：通过 trackBackdrop + labelsBackdrop 录制，交由 Glasmio 原生 nativeControlLens(TabBarIndicator) 渲染，
//   彻底消除旧版窄胶囊 lens 越界畸变与双重折射发糊，并与迷你播放条视觉完全统一。
package app.qsmusic.core.designsystem.component.liquid

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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

/** 设计 B 圆键直径（与设计 A 收起后的圆键及迷你播放条高度一致）。 */
val TabMenuButtonSize: Dp = 52.dp

private val ItemHeight = 54.dp
private val Pad = 4.dp

/**
 * 设计 B 的竖向液态玻璃导航菜单（Glasmio 原生材质与透镜驱动）。
 *
 * [items] 自下而上排列；[selectedIndex] 是当前页面（收起时显示在圆键里的那一项）。
 * [onSelect] 收到被选中项的下标（包括「回到顶部」这类非页面项，由调用方决定怎么处理）。
 */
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

    // Glasmio 材质上下文与录制层（与 GlasmioNavigationBar / GlasmioTabBar 同一套管线）
    val glasmioBackdrop = LocalGlassBackdrop.current
    val glassColors = LocalGlassColors.current
    val appearance = LocalGlassAppearance.current
    val materialContext = rememberGlassMaterialContext()
    val innerShadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = 0.5f)
    val trackBackdrop = rememberGlasmioLayerBackdrop()
    val labelsBackdrop = rememberGlasmioLayerBackdrop()
    val indicatorBackdrop = rememberGlasmioCombinedBackdrop(glasmioBackdrop, trackBackdrop)

    // 展开进度：0 = 52dp 圆键，1 = 竖向胶囊。
    val open = remember { Animatable(0f) }
    // 气泡指示器可见度：展开时淡入，收起时快速渐隐。
    val bubble = remember { Animatable(0f) }
    // 气泡位置、按压进度与速度：阻尼弹簧跟踪手指。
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

    LaunchedEffect(expanded) {
        if (expanded) {
            launch { open.animateTo(1f, spring(dampingRatio = 0.80f, stiffness = 460f)) }
            launch { bubble.animateTo(1f, spring(dampingRatio = 1f, stiffness = 620f)) }
        } else {
            launch { bubble.animateTo(0f, spring(dampingRatio = 1f, stiffness = 780f)) }
            launch { open.animateTo(0f, spring(dampingRatio = 0.90f, stiffness = 540f)) }
        }
    }
    LaunchedEffect(selectedIndex) {
        if (!latestExpanded) drag.updateValue(selectedIndex.coerceIn(0, count - 1).toFloat())
    }

    with(density) {
        val buttonPx = TabMenuButtonSize.toPx()
        val itemPx = ItemHeight.toPx()
        val padPx = Pad.toPx()
        fun heightPx(p: Float) = lerp(buttonPx, itemPx * count + padPx * 2f, p)
        fun centerFromBottom(index: Float, p: Float) = lerp(buttonPx / 2f, padPx + (index + 0.5f) * itemPx, p)
        fun indexAt(fromBottom: Float) = ((fromBottom - padPx) / itemPx - 0.5f).fastCoerceIn(0f, maxIndex)

        val gesture = remember { GestureState() }
        val highlight = remember(scope, drag, open) {
            GlasmioInteractiveHighlight(scope) { size, _ ->
                val cy = size.height - centerFromBottom(drag.value, open.value)
                Offset(size.width / 2f, cy.coerceIn(0f, size.height))
            }
        }
        val pressProgressState = remember(drag) { derivedStateOf { drag.pressProgress } }
        val morphing by remember(open) { derivedStateOf { open.value in 0.002f..0.998f } }
        // 按 Glasmio 规范以长边归一化微鼓缩放，避免竖向长胶囊被横向宽度的比例过度拉伸导致顶部滑不到。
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

        fun commit(index: Int) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            drag.updateValue(index.toFloat())
            drag.release()
            highlight.cancelPress()
            latestSelect(index)
            latestExpand(false)
        }

        /**
         * 图标与文字层。
         * - [lifted] = false：正常绘制在底板上的入口（展开时当前选中项带强调色，按压气泡覆盖时过渡回常规色）；
         * - [lifted] = true：隐藏录制进 [labelsBackdrop] 供 Glasmio 透镜折射放大的强调色层。
         */
        @Composable
        fun BoxScope.ItemsLayer(lifted: Boolean) {
            items.forEachIndexed { index, item ->
                val pinned = index == latestSelected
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
                        },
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
                    Icon(
                        painterResource(item.icon),
                        null,
                        tint = itemColor,
                        modifier = Modifier
                            .graphicsLayer {
                                val q = open.value.fastCoerceIn(0f, 1f)
                                translationY = -7.dp.toPx() * q
                                val s = lerp(24f / 21f, 1f, q)
                                scaleX = s
                                scaleY = s
                            }
                            .size(21.dp),
                    )
                    Text(
                        item.label,
                        color = itemColor,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = if (lifted || pinned) FontWeight.SemiBold else FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        modifier = Modifier.graphicsLayer {
                            val q = open.value.fastCoerceIn(0f, 1f)
                            alpha = ((q - 0.42f) / 0.58f).fastCoerceIn(0f, 1f)
                            translationY = 13.dp.toPx() * q
                        },
                    )
                }
            }
        }

        // Glasmio 变形中玻璃（圆键 ↔ 竖胶囊），仅在液态玻璃 + API 31+ 激活。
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
        Box(
            modifier
                .layout { measurable, _ ->
                    val w = TabMenuButtonSize.roundToPx()
                    val h = heightPx(open.value).fastRoundToInt()
                    val placeable = measurable.measure(Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .semantics {
                    role = Role.Button
                    contentDescription = items.getOrNull(latestSelected)?.label ?: ""
                    onClick { latestExpand(!latestExpanded); true }
                }
                .pointerInput(count) {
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
                                released = true
                                break
                            }
                            val fromBottom = size.height - change.position.y
                            if (!dragging && abs(fromBottom - startFromBottom) > touchSlop) dragging = true
                            if (dragging) moveBubble(indexAt(fromBottom))
                        }
                        if (released && dragging) {
                            commit(gesture.target.fastRoundToInt().fastCoerceIn(0, count - 1))
                        } else {
                            drag.release()
                            highlight.cancelPress()
                        }
                    }
                },
        ) {
            // 1. 胶囊底板：使用 key(morphing) 遵循 Glasmio 切换规范，并开启 reuseContent 保证透镜取样绝不出现透明空洞。
            androidx.compose.runtime.key(!legacy && liquid && morphing) {
                Box(Modifier.matchParentSize().then(trackSurfaceModifier))
            }

            // 2. 静置态选中胶囊底衬（置于图标下方，按压升起时淡出交棒给 Glasmio 透镜，绝不会在气泡下挖空或遮住图标）。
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

            // 3. 正常可见的图标与标题层
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer(swellBlock)
                    .clip(Capsule()),
            ) { ItemsLayer(lifted = false) }

            // 4. Glasmio 隐藏强调色门户层：仅按压拖动期间录制进 labelsBackdrop，供透镜折射放大（与 GlassBottomBar 一致）
            val liftedActive = !legacy && appearance.usesRefraction && bubble.value > 0.01f && drag.pressProgress > 0.01f
            if (liftedActive) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clearAndSetSemantics {}
                        .alpha(0f)
                        .glasmioLayerBackdrop(labelsBackdrop)
                        .drawWithContent {
                            if (drawContext.graphicsLayer === labelsBackdrop.graphicsLayer) drawContent()
                        }
                        .graphicsLayer(swellBlock),
                ) { ItemsLayer(lifted = true) }
            }

            // 5. Glasmio 原生 TabBarIndicator 升起透镜：仅按压拖动期间淡入，并与底板/图标共用同一 swellBlock 坐标系，滑到最顶严格对齐。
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
