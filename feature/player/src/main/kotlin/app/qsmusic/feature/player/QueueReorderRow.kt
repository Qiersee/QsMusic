package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.LocalMorphMenu
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.computeMoveTarget
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.component.reorderCapabilities
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.Track
import app.qsmusic.feature.player.R as PlayerR
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Composable
internal fun AppleQueueTrackRow(
    track: Track,
    index: Int,
    queueSize: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    canEditQueue: Boolean,
    lifted: Boolean,
    translationY: Float,
    rowHeight: Dp,
    rowPx: Float,
    originalSpacing: Boolean,
    titleLine: TextUnit,
    artistLine: TextUnit,
    currentRowFocus: FocusRequester,
    listState: LazyListState,
    pendingFocusTag: String?,
    onClearPendingFocus: () -> Unit,
    onRequestFocusTag: (String) -> Unit,
    onPlay: () -> Unit,
    onMoveImmediate: (from: Int, to: Int) -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val tintRow = app.qsmusic.core.designsystem.component.LocalHighlightTrackRow.current
    val titleColor = if (isCurrent && !tintRow) app.qsmusic.core.designsystem.theme.qsColorsForSurface(true).action else Color.White
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val morphMenu = LocalMorphMenu.current
    val scope = rememberCoroutineScope()
    val caps = reorderCapabilities(index, queueSize)
    val moveUpLabel = stringResource(PlayerR.string.queue_move_up)
    val moveDownLabel = stringResource(PlayerR.string.queue_move_down)
    val posLabel = stringResource(PlayerR.string.queue_position_of, index + 1, queueSize)
    val curStateLabel = when {
        !isCurrent -> posLabel
        isPlaying -> stringResource(PlayerR.string.queue_current_playing) + ", " + posLabel
        else -> stringResource(PlayerR.string.queue_current_paused) + ", " + posLabel
    }
    val reorderForDesc = stringResource(PlayerR.string.queue_reorder_for, track.title)
    val rowFocus = remember(index) { FocusRequester() }
    var handleBounds by remember { mutableStateOf(Rect.Zero) }

    fun moveByDelta(delta: Int): Boolean {
        if (!canEditQueue) return false
        val to = computeMoveTarget(index, queueSize, delta) ?: return false
        onMoveImmediate(index, to)
        view.announceForAccessibility(context.getString(PlayerR.string.queue_moved_to, to + 1, queueSize))
        scope.launch {
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == to }) {
                listState.animateScrollToItem(to)
            }
        }
        onRequestFocusTag("row:$to")
        return true
    }

    LaunchedEffect(pendingFocusTag, queueSize) {
        if (pendingFocusTag == "row:$index") {
            onClearPendingFocus()
            runCatching { rowFocus.requestFocus() }
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .zIndex(if (lifted) 1f else 0f)
            .graphicsLayer {
                this.translationY = translationY
                val k = if (lifted) 1.03f else 1f
                scaleX = k; scaleY = k
            }
            .background(
                when {
                    lifted -> Color.White.copy(alpha = 0.18f)
                    isCurrent && tintRow -> Color.White.copy(alpha = 0.1f)
                    else -> Color.Transparent
                },
            )
            .qsFocusRing(RoundedCornerShape(10.dp), onDark = true)
            .focusRequester(rowFocus)
            .then(if (isCurrent) Modifier.focusRequester(currentRowFocus) else Modifier)
            .semantics(mergeDescendants = true) {
                stateDescription = curStateLabel
                if (canEditQueue && caps.hasAnyMove) {
                    customActions = buildList {
                        if (caps.canMoveEarlier) add(CustomAccessibilityAction(moveUpLabel) { moveByDelta(-1) })
                        if (caps.canMoveLater) add(CustomAccessibilityAction(moveDownLabel) { moveByDelta(+1) })
                    }
                }
            }
            .clickable(onClick = onPlay)
            .padding(start = 28.dp, end = if (originalSpacing) 28.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))) { Cover(track, 46.dp) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = titleColor, fontSize = 16.sp, lineHeight = titleLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artistText, color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp, lineHeight = artistLine, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (caps.hasAnyMove && canEditQueue) {
            val openReorderMenu = {
                val items = buildList {
                    if (caps.canMoveEarlier) add(MorphMenuItem(moveUpLabel, R.drawable.ic_arrow_up) { moveByDelta(-1) })
                    if (caps.canMoveLater) add(MorphMenuItem(moveDownLabel, R.drawable.ic_chevron_down) { moveByDelta(+1) })
                }
                if (items.isNotEmpty()) {
                    morphMenu.open(
                        key = "queue-reorder-$index-${track.key}",
                        anchor = handleBounds,
                        items = items,
                        width = 180.dp,
                        bare = true,
                        keyContent = {},
                    )
                }
            }
            Box(
                Modifier
                    .size(if (originalSpacing) 44.dp else 48.dp)
                    .requiredSize(48.dp)
                    .clip(CircleShape)
                    .onGloballyPositioned { handleBounds = it.boundsInRoot() }
                    .qsFocusRing(CircleShape, onDark = true)
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyUp) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionUp, Key.DirectionLeft -> moveByDelta(-1)
                            Key.DirectionDown, Key.DirectionRight -> moveByDelta(+1)
                            Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter -> {
                                openReorderMenu()
                                true
                            }
                            else -> false
                        }
                    }
                    .pointerInput(track.key, index, queueSize, rowPx) {
                        val step = with(density) { rowHeight.toPx() }
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                onDragStart()
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragCancel() },
                        ) { change, amount ->
                            change.consume()
                            onDragDelta(amount.y.coerceIn(-index * step, (queueSize - 1 - index) * step))
                        }
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = openReorderMenu,
                    )
                    .semantics {
                        contentDescription = reorderForDesc
                        stateDescription = posLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_drag), null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.45f))
            }
        }
    }
}
