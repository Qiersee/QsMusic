package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.component.qsCommit
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.liquid.InteractiveHighlight
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.model.MiniAction
import app.qsmusic.core.model.MiniControls
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.tanh

/** Liquid-glass surface: blurs and refracts whatever is drawn into [backdrop] behind it. */
@Composable
fun Modifier.liquidGlass(backdrop: Backdrop, cornerRadius: Int = 50, liquid: Boolean = false): Modifier {
    val level = LocalGlassLevel.current
    val tint = Qs.colors.glassTint.glassTone(level)
    if (android.os.Build.VERSION.SDK_INT < 31) {
        val shape = RoundedCornerShape(cornerRadius)
        val colors = Qs.colors
        val base = androidx.compose.ui.graphics.lerp(colors.background, tint.copy(alpha = 1f), 0.38f)
        return shadow(5.dp, shape, clip = false)
            .clip(shape)
            .border(
                0.75.dp,
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.44f), colors.label.copy(alpha = 0.08f), Color.White.copy(alpha = 0.21f)),
                ),
                shape,
            )
            .drawBackdrop(
                backdrop = rememberFrostedBackdrop(backdrop, liquid),
                shape = { shape },
                effects = {},
                onDrawSurface = { drawFrostedTint(base, liquid, level) },
            )
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { RoundedCornerShape(cornerRadius) },
        effects = {
            vibrancy()
            blur((if (liquid) 3.dp else 10.dp).toPx())
            lens(refractionHeight = 14.dp.toPx(), refractionAmount = (if (liquid) 42.dp else 28.dp).toPx())
        },
        onDrawSurface = { drawRect(if (liquid) tint.copy(alpha = tint.alpha * 0.64f) else tint) },
    )
}

/** One entry of the bottom tab bar ([app.qsmusic.core.designsystem.component.liquid.LiquidBottomTabs]). */
data class GlassTab(val label: String, val icon: Int, val contentDescription: String = label)

val MiniPlayerHeight = 52.dp

@Composable
fun GlassMiniPlayer(
    controls: MiniControls = MiniControls(),
    liquid: Boolean = false,
    backdrop: Backdrop,
    state: PlaybackState,
    onOpen: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onPrevious: () -> Unit = {},
    onCapsuleBounds: (Rect) -> Unit = {},
    onArtBounds: (Rect) -> Unit = {},
    bodyFocusRequester: FocusRequester? = null,
    onRetryFailure: ((app.qsmusic.core.model.PlaybackFailure) -> Unit)? = null,
    height: androidx.compose.ui.unit.Dp = MiniPlayerHeight,
    showSubtitle: Boolean = true,
    powerSaving: Boolean = false,
) {
    val track = state.track ?: return
    val transportMotion = !powerSaving && !rememberReducedMotion()
    val colors = Qs.colors
    val level = LocalGlassLevel.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val highlight = remember(scope) { InteractiveHighlight(scope) }

    val latestOpen by rememberUpdatedState(onOpen)
    val latestNext by rememberUpdatedState(onNext)
    val latestPrev by rememberUpdatedState(onPrevious)
    val latestHasNext by rememberUpdatedState(state.hasNext)
    val latestHasPrev by rememberUpdatedState(state.hasPrevious)
    val visibleActions = remember(controls) { controls.order.filter { it !in controls.hidden } }
    var capsuleLeftInRoot by remember { mutableFloatStateOf(0f) }
    var actionsLeftInBar by remember { mutableFloatStateOf(Float.POSITIVE_INFINITY) }
    var actionsRightInBar by remember { mutableFloatStateOf(Float.NEGATIVE_INFINITY) }
    val latestActionsLeft by rememberUpdatedState(actionsLeftInBar)
    val latestActionsRight by rememberUpdatedState(actionsRightInBar)
    val openPlayerLabel = stringResource(R.string.mini_player_open)
    val activeFailure = state.failure?.takeIf {
        it.scope == app.qsmusic.core.model.PlaybackFailureScope.CurrentTrack && it.trackKey == track.key
    }
    val failedSubtitle = stringResource(R.string.mini_player_failed_open)
    val failedStateLabel = stringResource(R.string.mini_player_failed_state)
    val retryPlaybackLabel = stringResource(R.string.mini_player_retry_action)
    val playingStateLabel = when {
        activeFailure != null -> failedStateLabel
        state.transportPlaying -> stringResource(R.string.mini_player_playing)
        else -> stringResource(R.string.mini_player_paused)
    }
    val noPrevDesc = stringResource(R.string.mini_player_no_previous)
    val noNextDesc = stringResource(R.string.mini_player_no_next)

    val deformX = remember { Animatable(0f) }
    val deformY = remember { Animatable(0f) }
    val deformScale = remember { Animatable(1f) }
    val swipeX = remember { Animatable(0f) }
    var titleWidth by remember { mutableIntStateOf(1) }
    var committing by remember { androidx.compose.runtime.mutableStateOf(false) }
    val latestKey by rememberUpdatedState(track.key)
    androidx.compose.runtime.LaunchedEffect(state.index, track.key) {
        swipeX.snapTo(0f)
        committing = false
    }

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height.coerceAtLeast(MiniPlayerHeight))
            .graphicsLayer {
                translationX = deformX.value
                translationY = deformY.value
                val sx = deformScale.value * (1f + abs(deformX.value) * 0.002f).coerceAtMost(1.035f)
                val sy = deformScale.value * (1f + abs(deformY.value) * 0.002f).coerceAtMost(1.035f)
                scaleX = sx
                scaleY = sy
            }
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInRoot()
                capsuleLeftInRoot = bounds.left
                onCapsuleBounds(bounds)
            }
            .then(capsuleChromeSurface(backdrop = backdrop, liquid = liquid))
            .clip(RoundedCornerShape(50))
            .then(highlight.modifier)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val onButtons = isMiniPlayerActionTouch(
                        touchX = down.position.x,
                        actionsLeftInBar = latestActionsLeft,
                        actionsRightInBar = latestActionsRight,
                    )
                    highlight.start(down.position)
                    if (onButtons) {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            highlight.move(change.position)
                        }
                        highlight.end()
                        return@awaitEachGesture
                    }

                    var mode = 0
                    val originKey = latestKey
                    var totalDx = 0f
                    var totalDy = 0f
                    val holdJob = scope.launch {
                        delay(800L)
                        if (mode == 0) {
                            mode = 2
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            deformScale.animateTo(1.025f, spring(dampingRatio = 0.65f, stiffness = 420f))
                        }
                    }
                    val slop = viewConfiguration.touchSlop
                    val maxDeform = 8.dp.toPx()
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (mode != 0) change.consume()
                            break
                        }
                        val dx = change.position.x - change.previousPosition.x
                        val dy = change.position.y - change.previousPosition.y
                        totalDx += dx
                        totalDy += dy
                        highlight.move(change.position)
                        if (mode == 0 && (abs(totalDx) > slop || abs(totalDy) > slop)) {
                            holdJob.cancel()
                            if (abs(totalDx) > abs(totalDy) * 1.2f) {
                                mode = 1
                            } else {
                                break
                            }
                        }
                        when (mode) {
                            1 -> {
                                change.consume()
                                if (!committing && originKey == latestKey) {
                                    val limit = titleWidth.toFloat()
                                    val distance = if (totalDx > 0 && latestHasPrev || totalDx < 0 && latestHasNext)
                                        totalDx.coerceIn(-limit, limit) else tanh(totalDx / 120f) * limit * .16f
                                    scope.launch { swipeX.snapTo(distance) }
                                }
                            }
                            2 -> {
                                change.consume()
                                val nx = tanh(totalDx / 75f) * maxDeform
                                val ny = tanh(totalDy / 75f) * maxDeform
                                scope.launch { deformX.snapTo(nx); deformY.snapTo(ny) }
                            }
                        }
                    }
                    holdJob.cancel()
                    highlight.end()
                    when (mode) {
                        0 -> latestOpen()
                        1 -> {
                            val threshold = minOf(54.dp.toPx(), titleWidth * .36f)
                            val direction = when {
                                totalDx < -threshold && latestHasNext -> -1
                                totalDx > threshold && latestHasPrev -> 1
                                else -> 0
                            }
                            if (!committing && originKey == latestKey) scope.launch {
                                if (direction == 0) {
                                    swipeX.animateTo(0f, spring(dampingRatio = .85f, stiffness = 500f))
                                } else {
                                    committing = true
                                    try {
                                        haptic.qsCommit()
                                        swipeX.animateTo(direction * titleWidth.toFloat(), tween(150))
                                        if (originKey == latestKey) {
                                            if (direction < 0) latestNext() else latestPrev()
                                            delay(450)
                                            swipeX.animateTo(0f, tween(130))
                                        }
                                    } finally { committing = false }
                                }
                            }
                        }
                        2 -> {
                            scope.launch { deformX.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 320f)) }
                            scope.launch { deformY.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 320f)) }
                            scope.launch { deformScale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 340f)) }
                        }
                    }
                }
            },
    ) {
        val inlinePlan = planMiniPlayerInlineContent(
            capsuleWidthDp = maxWidth.value,
            fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale,
            actionCount = visibleActions.size,
            requestedShowSubtitle = showSubtitle,
            hasFailure = activeFailure != null,
        )
        val renderedActions = if (inlinePlan.singlePrimaryActionOnly) {
            visibleActions.filter { it == MiniAction.PlayPause }.ifEmpty { visibleActions.take(1) }
        } else {
            visibleActions
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = if (inlinePlan.showArtwork) 14.dp else 12.dp, end = 6.dp)
                .align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val bodyDesc = if (track.artistText.isBlank()) track.title else "${track.title}, ${track.artistText}"
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .qsFocusRing(RoundedCornerShape(50))
                    .then(if (bodyFocusRequester != null) Modifier.focusRequester(bodyFocusRequester) else Modifier)
                    .onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyUp &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar || event.key == Key.DirectionCenter)
                        ) {
                            latestOpen()
                            true
                        } else false
                    }
                    .focusable()
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = bodyDesc
                        stateDescription = playingStateLabel
                        onClick(label = openPlayerLabel) {
                            latestOpen()
                            true
                        }
                    }
                    .clipToBounds()
                    .onGloballyPositioned { titleWidth = it.size.width.coerceAtLeast(1) },
                contentAlignment = Alignment.CenterStart,
            ) {
                @Composable
                fun Title(t: app.qsmusic.core.model.Track, active: Boolean) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (inlinePlan.showArtwork) {
                            Artwork(
                                t.coverUrl,
                                34.dp,
                                corner = 7.dp,
                                modifier = if (!active) Modifier else Modifier.onGloballyPositioned { onArtBounds(it.boundsInRoot()) },
                            )
                            Spacer(Modifier.width(11.dp))
                        } else if (active) {
                            Box(
                                Modifier
                                    .size(1.dp)
                                    .onGloballyPositioned { onArtBounds(it.boundsInRoot()) },
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)) {
                            Text(
                                t.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 18.sp),
                                color = colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val showFailedLine = active && activeFailure != null
                            if (showFailedLine || inlinePlan.showSubtitle) {
                                Text(
                                    if (showFailedLine) failedSubtitle else t.artistText,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 15.sp),
                                    color = if (showFailedLine) colors.action else colors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                val offset = swipeX.value
                val neighbor = when {
                    offset > 0f && state.hasPrevious -> state.queue.getOrNull(state.previousIndex)
                    offset < 0f && state.hasNext -> state.queue.getOrNull(state.nextIndex)
                    else -> null
                }
                if (neighbor != null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clearAndSetSemantics {}
                            .focusProperties { canFocus = false }
                            .graphicsLayer {
                                translationX = offset + (if (offset > 0f) -size.width else size.width)
                            },
                    ) { Title(neighbor, false) }
                }
                Box(Modifier.fillMaxWidth().graphicsLayer { translationX = offset }) {
                    Title(track, true)
                }
            }
            if (renderedActions.isNotEmpty()) {
                val actionWidth = if (renderedActions.size >= 3) 44.dp else 48.dp
                Row(
                    modifier = Modifier.onGloballyPositioned { coords ->
                        val bounds = coords.boundsInRoot()
                        actionsLeftInBar = bounds.left - capsuleLeftInRoot
                        actionsRightInBar = bounds.right - capsuleLeftInRoot
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    renderedActions.forEach { action ->
                        androidx.compose.runtime.key(action) {
                            when (action) {
                                MiniAction.Previous -> MotionIconButton(
                                    R.drawable.ic_previous, UiText.PreviousSong(),
                                    if (state.hasPrevious) colors.label else colors.tertiaryLabel,
                                    onPrevious,
                                    Modifier
                                        .width(actionWidth)
                                        .height(48.dp)
                                        .qsFocusRing(CircleShape)
                                        .semantics {
                                            if (!state.hasPrevious) {
                                                disabled()
                                                stateDescription = noPrevDesc
                                            }
                                        },
                                    iconSize = 22.dp,
                                    transportMotion = transportMotion,
                                    enabled = state.hasPrevious,
                                )
                                MiniAction.PlayPause -> MotionIconButton(
                                    if (state.transportPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                                    when {
                                        activeFailure != null && activeFailure.action == app.qsmusic.core.model.PlaybackRecoveryAction.ReloadCurrent -> retryPlaybackLabel
                                        activeFailure != null -> openPlayerLabel
                                        state.transportPlaying -> UiText.Pause()
                                        else -> UiText.Play()
                                    },
                                    if (activeFailure != null) colors.accent else colors.label,
                                    {
                                        if (activeFailure != null) {
                                            if (activeFailure.action == app.qsmusic.core.model.PlaybackRecoveryAction.ReloadCurrent && onRetryFailure != null) {
                                                onRetryFailure(activeFailure)
                                            } else {
                                                latestOpen()
                                            }
                                        } else {
                                            onPlayPause()
                                        }
                                    },
                                    Modifier
                                        .width(actionWidth)
                                        .height(48.dp)
                                        .qsFocusRing(CircleShape)
                                        .semantics { stateDescription = playingStateLabel },
                                    iconSize = 22.dp,
                                    transportMotion = transportMotion,
                                )
                                MiniAction.Next -> MotionIconButton(
                                    R.drawable.ic_next, UiText.NextSong(),
                                    if (state.hasNext) colors.label else colors.tertiaryLabel,
                                    onNext,
                                    Modifier
                                        .width(actionWidth)
                                        .height(48.dp)
                                        .qsFocusRing(CircleShape)
                                        .semantics {
                                            if (!state.hasNext) {
                                                disabled()
                                                stateDescription = noNextDesc
                                            }
                                        },
                                    iconSize = 22.dp,
                                    transportMotion = transportMotion,
                                    enabled = state.hasNext,
                                )
                            }
                        }
                    }
                }
            } else {
                actionsLeftInBar = Float.POSITIVE_INFINITY
                actionsRightInBar = Float.NEGATIVE_INFINITY
            }
        }
    }
}

internal fun isMiniPlayerActionTouch(
    touchX: Float,
    actionsLeftInBar: Float,
    actionsRightInBar: Float,
): Boolean = actionsLeftInBar.isFinite() && actionsRightInBar.isFinite() &&
    actionsRightInBar > actionsLeftInBar &&
    touchX >= actionsLeftInBar && touchX <= actionsRightInBar

@Composable
fun capsuleChromeSurface(
    backdrop: Backdrop,
    liquid: Boolean,
    pressProgress: androidx.compose.runtime.State<Float>? = null,
    layerBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {},
): Modifier {
    val colors = Qs.colors
    val level = LocalGlassLevel.current
    return when {
        !liquid -> Modifier.liquidGlass(backdrop)
        android.os.Build.VERSION.SDK_INT >= 31 -> navigationCapsuleSurface(pressProgress, layerBlock)
        else -> Modifier.drawBackdrop(
            backdrop = rememberFrostedBackdrop(backdrop, liquid = true),
            shape = { com.kyant.shapes.Capsule() },
            effects = {
                val scale = app.qsmusic.core.designsystem.component.liquid.LiquidTabScale
                vibrancy()
                blur((8f * scale).dp.toPx())
                lens((12f * scale).dp.toPx(), (24f * scale).dp.toPx())
            },
            onDrawSurface = { drawFrostedTint(colors.background, liquid = true, level = level) },
        )
    }
}

@Composable
private fun navigationCapsuleSurface(
    pressProgress: androidx.compose.runtime.State<Float>? = null,
    layerBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {},
): Modifier {
    val context = rememberGlassMaterialContext()
    val appearance = LocalGlassAppearance.current
    val shadows = rememberNavigationInnerShadows(appearance.usesBackdrop, renderScale = 0.5f)
    val backdrop = LocalGlassBackdrop.current
    val press = pressProgress ?: remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val level = LocalGlassLevel.current
    return remember(context, appearance, shadows, backdrop, press, layerBlock, level) {
        Modifier.navigationGlassBackground(
            backdrop = backdrop, shape = { com.kyant.shapes.Capsule() },
            containerColor = context.colors.container, navigationMaterial = appearance.usesBackdrop,
            innerShadows = shadows, isDark = context.isDark, materialContext = context,
            pressProgressState = press, layerBlock = layerBlock, appearance = appearance,
            containerAlphaMultiplier = glassContainerMultiplier(level),
            materialPaintAlpha = glassPaintAlpha(level),
        ).tintNavigationGlass(level, context.isDark)
    }
}
