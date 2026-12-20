package app.qsmusic.core.designsystem.component.liquid

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.launch
import kotlin.math.abs

val TabMenuButtonSize: Dp = 52.dp

private val ItemHeight = 54.dp
private val Pad = 4.dp
private const val S = LiquidTabScale

@Composable
fun LiquidTabMenu(
    items: List<GlassTab>,
    selectedIndex: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val count = items.size
    if (count == 0) return
    val colors = Qs.colors
    val legacy = android.os.Build.VERSION.SDK_INT < 31
    val level = LocalGlassLevel.current
    val tabTint = colors.glassTint.glassTone(level)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()

    val rimAlpha = if (colors.isDark) 0.22f else 1f
    val buttonRim = if (colors.isDark) 0.14f else 0.45f
    val maxIndex = (count - 1).toFloat()
    val itemsBackdrop = rememberLayerBackdrop()

    val open = remember { Animatable(0f) }

    val bubble = remember { Animatable(0f) }

    val drag = remember(scope, count) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..maxIndex,
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 78f / 56f,
            onDragStarted = {},
            onDragStopped = {},
            onDrag = { _, _ -> },
        )
    }

    val latestSelected by rememberUpdatedState(selectedIndex)
    val latestExpanded by rememberUpdatedState(expanded)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestExpand by rememberUpdatedState(onExpandedChange)

    LaunchedEffect(expanded) {
        if (expanded) {
            launch { open.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 420f)) }
            launch { bubble.animateTo(1f, spring(1f, 600f)) }
        } else {
            launch { bubble.animateTo(0f, spring(1f, 700f)) }
            launch { open.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 460f)) }
        }
    }

    LaunchedEffect(selectedIndex) {
        if (!latestExpanded) drag.updateValue(selectedIndex.toFloat())
    }

    with(density) {
        val buttonPx = TabMenuButtonSize.toPx()
        val itemPx = ItemHeight.toPx()
        val padPx = Pad.toPx()
        fun heightPx(p: Float) = lerp(buttonPx, itemPx * count + padPx * 2, p)

        fun centerFromBottom(index: Float, p: Float) = lerp(buttonPx / 2f, padPx + (index + 0.5f) * itemPx, p)

        fun indexAt(fromBottom: Float) = ((fromBottom - padPx) / itemPx - 0.5f).fastCoerceIn(0f, maxIndex)

        val gesture = remember { GestureState() }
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
            latestSelect(index)
            latestExpand(false)
        }

        @Composable
        fun BoxScope.ItemsLayer(mirror: Boolean) {
            items.forEachIndexed { index, item ->
                val pinned = index == selectedIndex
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
                            val s = if (mirror) lerp(1f, 1.2f, drag.pressProgress) else 1f
                            scaleX = s; scaleY = s
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(item.icon),
                        null,
                        tint = colors.label,
                        modifier = Modifier
                            .graphicsLayer {
                                val q = open.value.fastCoerceIn(0f, 1f)
                                translationY = -7.dp.toPx() * q
                                val s = lerp(26f / 21f, 1f, q)
                                scaleX = s; scaleY = s
                            }
                            .size(21.dp),
                    )
                    Text(
                        item.label,
                        color = colors.label,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        style = TextStyle(
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        modifier = Modifier.graphicsLayer {
                            val q = open.value.fastCoerceIn(0f, 1f)
                            alpha = ((q - 0.4f) / 0.6f).fastCoerceIn(0f, 1f)
                            translationY = 13.dp.toPx() * q
                        },
                    )
                }
            }
        }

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
                    contentDescription = items.getOrNull(selectedIndex)?.label ?: ""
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
                            if (!change.pressed) { released = true; break }
                            val fromBottom = size.height - change.position.y
                            if (!dragging && abs(fromBottom - startFromBottom) > touchSlop) dragging = true
                            if (dragging) moveBubble(indexAt(fromBottom))
                        }
                        if (released && dragging) {
                            commit(gesture.target.fastRoundToInt().fastCoerceIn(0, count - 1))
                        } else {

                            drag.release()
                        }
                    }
                },
        ) {

            Box(
                Modifier
                    .matchParentSize()
                    .drawBackdrop(
                        backdrop = rememberFrostedBackdrop(backdrop),
                        shape = { Capsule() },
                        effects = {
                            val p = open.value.fastCoerceIn(0f, 1f)
                            vibrancy()
                            blur(lerp(2f, 8f * S, p).dp.toPx())
                            lens(lerp(12f, 24f * S, p).dp.toPx(), lerp(24f, 24f * S, p).dp.toPx())
                        },
                        layerBlock = {

                            val s = lerp(1f, 1f + 4.dp.toPx() / size.width, drag.pressProgress)
                            scaleX = s; scaleY = s
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        },
                        highlight = { Highlight.Default.copy(alpha = lerp(buttonRim, rimAlpha, open.value.fastCoerceIn(0f, 1f))) },
                        shadow = { Shadow(alpha = 0.35f) },
                        onDrawSurface = { if (legacy) drawFrostedTint(colors.background, level = level) else drawRect(tabTint) },
                    ),
            ) { ItemsLayer(mirror = false) }

            if (!legacy) Box(
                Modifier
                    .matchParentSize()
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(itemsBackdrop)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { Capsule() },
                        effects = {
                            val p = open.value.fastCoerceIn(0f, 1f)
                            vibrancy()
                            blur(lerp(2f, 8f * S, p).dp.toPx())
                            lens(
                                lerp(12f, 24f * S, p).dp.toPx() * drag.pressProgress,
                                lerp(24f, 24f * S, p).dp.toPx() * drag.pressProgress,
                            )
                        },
                        highlight = { Highlight.Default.copy(alpha = drag.pressProgress * rimAlpha) },
                        onDrawSurface = { drawRect(tabTint) },
                    ),
            ) { ItemsLayer(mirror = true) }

            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val bw = (constraints.maxWidth - padPx * 2).fastRoundToInt()
                        val bh = itemPx.fastRoundToInt()
                        val placeable = measurable.measure(Constraints.fixed(bw, bh))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val cy = constraints.maxHeight - centerFromBottom(drag.value, open.value)
                            placeable.place(padPx.fastRoundToInt(), (cy - bh / 2f).fastRoundToInt())
                        }
                    }
                    .graphicsLayer { alpha = bubble.value }
                    .drawBackdrop(
                        backdrop = if (legacy) com.kyant.backdrop.backdrops.emptyBackdrop() else rememberCombinedBackdrop(backdrop, itemsBackdrop),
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
                            scaleY /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                            scaleX *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                        },
                        onDrawSurface = {
                            val progress = drag.pressProgress
                            drawRect(if (colors.isDark) Color.White.copy(0.1f) else Color.Black.copy(0.1f), alpha = 1f - progress)
                            drawRect(Color.Black.copy(alpha = 0.03f * progress))
                            if (legacy) drawRect(colors.accent.copy(alpha = 0.09f + progress * 0.09f))
                        },
                    ),
            )
        }
    }
}

private class GestureState {
    var lastTick = -1
    var target = 0f
}
