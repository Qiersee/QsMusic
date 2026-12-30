package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.component.qsTick
import app.qsmusic.core.designsystem.component.qsTap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.selected
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.player.QueueClearOutcome
import app.qsmusic.core.data.player.QueueClearSnapshot
import app.qsmusic.core.designsystem.component.rememberMorphAnchor
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.model.RepeatMode as PlayRepeat
import app.qsmusic.core.designsystem.R
import app.qsmusic.feature.player.R as PlayerR
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.designsystem.component.sizedCover
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** The same disc fills missing, loading and failed artwork. No decoration over real covers. */
private object RecordPlaceholder : Painter() {
    override val intrinsicSize = Size.Unspecified

    override fun DrawScope.onDraw() {
        val r = size.minDimension * .394f
        val ink = Color(0xFFDED7D2)
        drawRect(Brush.linearGradient(listOf(Color(0xFF38363C), Color(0xFF1D1C22))))
        drawCircle(Color.Black.copy(alpha = .18f), r)
        drawCircle(ink.copy(alpha = .24f), r, style = Stroke(r * .009f))
        drawCircle(ink.copy(alpha = .14f), r * .976f, center + Offset(.003f * r, .002f * r), style = Stroke(r * .004f))
        repeat(14) { index ->
            val groove = r * (.38f + index * .041f)
            drawCircle(ink.copy(alpha = .075f), groove, style = Stroke(r * .003f))
            repeat(2) { side ->
                drawArc(ink.copy(alpha = .13f), -64f + 180f * side + index % 3, 24f + index % 4, false,
                    center - Offset(groove, groove), Size(2f * groove, 2f * groove), style = Stroke(.006f * r))
            }
        }
        drawCircle(Color(0xFF914451), r * .31f)
        drawCircle(ink.copy(alpha = .40f), r * .272f, style = Stroke(.005f * r))
        drawCircle(Color(0xFF27242B), r * .047f)
        drawCircle(ink.copy(alpha = .50f), r * .047f, style = Stroke(.008f * r))
    }
}

@Composable
internal fun Cover(track: Track, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Color(0xFF2C2C2E))) {
        track.coverUrl?.takeIf { it.isNotBlank() }?.let {
            val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(64)
            val context = LocalContext.current
            AsyncImage(
                placeholder = RecordPlaceholder,
                error = RecordPlaceholder,
                model = remember(it, px) { ImageRequest.Builder(context).data(sizedCover(it, px)).size(px).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } ?: androidx.compose.foundation.Image(RecordPlaceholder, null, Modifier.fillMaxSize())
    }
}

/** Small glass circle button next to the title. */
@Composable
internal fun GlassCircle(icon: Int, label: String, size: Dp, inner: Modifier = Modifier, onClick: () -> Unit) {
    val glassInteraction = remember { MutableInteractionSource() }
    val pressedNow by glassInteraction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressedNow) 0.86f else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "glassCirclePress")
    Box(
        Modifier
            .size(width = 28.dp, height = 48.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = glassInteraction, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            inner.size(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(size * 0.56f), tint = Color.White)
        }
    }
}

/** Previous / play / next: play ↔ pause cross-scales. */
@Composable
internal fun TransportButton(
    icon: Int,
    label: String,
    iconSize: Dp,
    swap: Boolean? = null,
    loading: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.8f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    val dim by animateFloatAsState(if (loading) 0.5f else 1f, tween(220), label = "loadingDim")
    Box(
        Modifier
            .size(iconSize * 1.9f)
            .graphicsLayer { alpha = if (enabled) 1f else .32f }
            .clickable(interaction, null, enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (swap == null) {
            Icon(painterResource(icon), null, Modifier.size(iconSize).graphicsLayer { scaleX = press; scaleY = press }, tint = Color.White)
        } else {
            AnimatedContent(
                swap,
                transitionSpec = {
                    (scaleIn(initialScale = 0.4f, animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f)) + fadeIn(tween(120))) togetherWith
                        (scaleOut(targetScale = 0.4f, animationSpec = tween(140)) + fadeOut(tween(100)))
                },
                label = "playPause",
            ) { playing ->
                Icon(
                    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                    null,
                    Modifier.size(iconSize).graphicsLayer { scaleX = press; scaleY = press; alpha = dim },
                    tint = Color.White,
                )
            }
        }
    }
}

/** The three small icons at the bottom; a translucent circle marks the selected one. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ToggleGlyph(
    icon: Int,
    label: String,
    selected: Boolean,
    inner: Modifier = Modifier,
    dimmed: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val bg by animateFloatAsState(if (selected) 1f else 0f, spring(stiffness = 500f), label = "glyph")
    val dim by animateFloatAsState(if (dimmed) 0.34f else 1f, tween(280), label = "glyphDim")
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier
            .size(44.dp)
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        action()
                    }
                },
            )
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            inner
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.22f * bg)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(22.dp).graphicsLayer { alpha = dim }, tint = Color.White.copy(alpha = if (selected) 1f else 0.78f))
        }
    }
}

@Composable
internal fun AppleScrubber(
    originalSpacing: Boolean,
    value: Float,
    onCommit: (Float) -> Unit,
    enabled: Boolean = true,
    preview: androidx.compose.runtime.MutableState<Float?>? = null,
    trackKey: String? = null,
    sliderModifier: Modifier = Modifier,
    systemVolume: Boolean = false,
    below: @Composable (Float, Boolean) -> Unit = { _, _ -> },
) {
    var dragValue by remember(preview) { mutableStateOf<Float?>(null) }
    var active by remember(preview) { mutableStateOf(false) }
    val latestValue by rememberUpdatedState(value)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestTrackKey by rememberUpdatedState(trackKey)
    val latestCommit by rememberUpdatedState(onCommit)
    var pending by remember(preview) { mutableStateOf<Float?>(null) }
    LaunchedEffect(trackKey) {
        active = false
        dragValue = null
        pending = null
        if (preview != null) preview.value = null
    }
    pending?.let { pv -> if (dragValue == null && abs(value - pv) < 0.015f) SideEffect { pending = null } }
    LaunchedEffect(pending) { if (pending != null) { kotlinx.coroutines.delay(1500); pending = null } }
    val thick by animateFloatAsState(if (active) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "thick")
    val displayValue = if (systemVolume && !app.qsmusic.core.designsystem.component.rememberReducedMotion()) {
        val eased by animateFloatAsState(
            dragValue ?: value,
            if (dragValue != null) androidx.compose.animation.core.snap()
            else androidx.compose.animation.core.tween(230, easing = androidx.compose.animation.core.CubicBezierEasing(.2f, .75f, .25f, 1f)),
            label = "systemVolume",
        )
        eased
    } else value
    val shown = (dragValue ?: pending ?: displayValue).coerceIn(0f, 1f)
    if (preview != null) SideEffect { preview.value = dragValue ?: pending }
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                // Center the existing input surface in the original 28 dp slot.
                .height(if (originalSpacing) 28.dp else 34.dp)
                .requiredHeight(34.dp)
                .then(sliderModifier)
                .pointerInput(enabled, preview) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val startKey = latestTrackKey
                        active = true
                        var v = (dragValue ?: pending ?: latestValue).coerceIn(0f, 1f)
                        var moved = false
                        var releasedCleanly = false
                        var canceled = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id }
                            if (c == null) {
                                canceled = true
                                break
                            }
                            if (!c.pressed) {
                                if (c.isConsumed) canceled = true else releasedCleanly = true
                                break
                            }
                            if (latestTrackKey != startKey || !latestEnabled) {
                                canceled = true
                                break
                            }
                            val dx = c.position.x - c.previousPosition.x
                            if (abs(dx) > 0f) {
                                moved = true
                                v = (v + dx / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragValue = v
                                c.consume()
                            }
                        }
                        if (moved && releasedCleanly && !canceled && latestEnabled && latestTrackKey == startKey) {
                            // Only the playback clock needs to wait for asynchronous seek acknowledgement.
                            if (!systemVolume) pending = v
                            latestCommit(v)
                            haptic.qsTick()
                        }
                        active = false
                        dragValue = null
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            app.qsmusic.core.designsystem.component.LevelTrack(shown, thick,
                Color.White.copy(alpha = .62f + .36f * thick), Color.White.copy(alpha = .22f + .06f * thick))
        }
        below(shown, active)
    }
}

/** System media volume; follows the hardware volume keys. */
@Composable
internal fun VolumeScrubber(enabled: Boolean, originalSpacing: Boolean) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val minStep = remember { audio.getStreamMinVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(0) }
    val maxStep = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(minStep + 1) }
    val isFixed = remember { audio.isVolumeFixed }
    val totalSteps = (maxStep - minStep).coerceAtLeast(1)
    var currentStep by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minStep, maxStep)) }
    val volumeFraction = ((currentStep - minStep).toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                currentStep = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minStep, maxStep)
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    val sliderEnabled = enabled && !isFixed
    val volumeLabel = stringResource(PlayerR.string.slider_media_volume)
    val volumeStateText = stringResource(PlayerR.string.slider_volume_step, currentStep - minStep, totalSteps)
    val fixedVolumeHint = stringResource(PlayerR.string.slider_volume_fixed)
    fun commitStep(step: Int) {
        if (isFixed || audio.isVolumeFixed) return
        val clamped = step.coerceIn(minStep, maxStep)
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0) }
        currentStep = audio.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(minStep, maxStep)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_volume_down), null, Modifier.size(16.dp), tint = Color.White.copy(alpha = if (sliderEnabled) 0.78f else 0.35f))
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            AppleScrubber(
                originalSpacing = originalSpacing,
                value = volumeFraction,
                systemVolume = true,
                onCommit = { v ->
                    val step = minStep + (v.coerceIn(0f, 1f) * totalSteps).roundToInt()
                    commitStep(step)
                },
                enabled = sliderEnabled,
                sliderModifier = app.qsmusic.core.designsystem.component.AdjustableSlider.modifier(
                    label = volumeLabel,
                    value = currentStep.toFloat(),
                    valueRange = minStep.toFloat()..maxStep.toFloat(),
                    steps = (totalSteps - 1).coerceAtLeast(0),
                    stepSize = 1f,
                    stateText = volumeStateText,
                    enabled = sliderEnabled,
                    disabledReason = if (isFixed) fixedVolumeHint else null,
                    onSetValue = { target -> commitStep(target.roundToInt()) },
                    shape = RoundedCornerShape(10.dp),
                    onDark = true,
                ),
            )
        }
        Icon(painterResource(R.drawable.ic_volume_up), null, Modifier.size(20.dp), tint = Color.White.copy(alpha = if (sliderEnabled) 0.78f else 0.35f))
    }
}

/** Up next: shuffle / repeat toggles, then the queue; long-press the handle to reorder. */
@Composable
internal fun AppleQueue(p: PlaybackState, player: PlayerViewModel, compact: Boolean, originalSpacing: Boolean) {
    val queue = p.queue
    val queueVersion by player.queueVersion.collectAsStateWithLifecycle()
    val canEditQueue by player.canEditQueue.collectAsStateWithLifecycle()
    val resources = androidx.compose.ui.platform.LocalResources.current
    var pendingClear by remember { mutableStateOf<QueueClearSnapshot?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var focusTargetAfterClear by remember { mutableStateOf<String?>(null) }
    val clearAnchor = rememberMorphAnchor()
    val confirmClear = stringResource(R.string.confirm_queue_clear)
    val latestCanClear by rememberUpdatedState(canEditQueue)
    DisposableEffect(clearAnchor) { onDispose { clearAnchor.invalidate() } }
    LaunchedEffect(clearAnchor.isShowing) {
        if (!clearAnchor.isShowing && pendingClear != null && !clearing) {
            pendingClear = null
            focusTargetAfterClear = "clear"
        }
    }
    fun confirm(activeClear: QueueClearSnapshot) {
        if (clearing || !latestCanClear || pendingClear !== activeClear) return
        clearing = true
        player.clearOtherTracks(activeClear) { outcome ->
            clearing = false
            pendingClear = null
            when (outcome) {
                is QueueClearOutcome.Cleared -> {
                    player.showMessage(
                        resources.getQuantityString(
                            PlayerR.plurals.queue_clear_done,
                            outcome.removedCount,
                            outcome.removedCount,
                        ),
                    )
                    focusTargetAfterClear = "current"
                }
                QueueClearOutcome.Stale -> {
                    player.showMessage(resources.getString(PlayerR.string.queue_clear_changed))
                    focusTargetAfterClear = "clear"
                }
                QueueClearOutcome.Unavailable -> {
                    player.showMessage(resources.getString(PlayerR.string.queue_clear_unavailable))
                    focusTargetAfterClear = "clear"
                }
                is QueueClearOutcome.Failed -> {
                    player.showMessage(resources.getString(PlayerR.string.queue_clear_failed))
                    focusTargetAfterClear = "clear"
                }
                QueueClearOutcome.AlreadyInFlight,
                QueueClearOutcome.NothingToClear -> Unit
            }
        }
    }
    val clearBtnFocus = remember { FocusRequester() }
    val currentRowFocus = remember { FocusRequester() }

    val queueList = rememberLazyListState(initialFirstVisibleItemIndex = p.index.coerceAtLeast(0))
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current

    LaunchedEffect(pendingClear, queueVersion, queue, p.index, canEditQueue, clearing) {
        val snap = pendingClear ?: return@LaunchedEffect
        if (clearing) return@LaunchedEffect
        if (!canEditQueue) {
            clearAnchor.invalidate()
            pendingClear = null
            player.showMessage(resources.getString(PlayerR.string.queue_clear_unavailable))
            focusTargetAfterClear = "clear"
            return@LaunchedEffect
        }
        val liveKeys = queue.map { it.key }
        if (!snap.isStillValid(liveKeys, p.index, queueVersion)) {
            clearAnchor.invalidate()
            pendingClear = null
            player.showMessage(resources.getString(PlayerR.string.queue_clear_changed))
            focusTargetAfterClear = "clear"
        }
    }
    LaunchedEffect(focusTargetAfterClear, queue.size, p.index) {
        when (focusTargetAfterClear) {
            "current" -> {
                focusTargetAfterClear = null
                runCatching { currentRowFocus.requestFocus() }
            }
            "clear" -> {
                focusTargetAfterClear = null
                if (queue.size > 1 && p.index in queue.indices) {
                    runCatching { clearBtnFocus.requestFocus() }
                }
            }
        }
    }
    val titleLine = 20.sp
    val artistLine = 18.sp
    val rowHeight = with(density) { maxOf(64.dp, titleLine.toDp() + artistLine.toDp() + 8.dp) }
    var draggingIndex by remember(queue) { mutableIntStateOf(-1) }
    var dragDy by remember(queue) { mutableFloatStateOf(0f) }
    val rowPx = with(density) { rowHeight.toPx() }
    val destination by remember(queue, rowPx) {
        androidx.compose.runtime.derivedStateOf {
            if (draggingIndex < 0 || queue.isEmpty()) -1
            else (draggingIndex + (dragDy / rowPx).roundToInt()).coerceIn(queue.indices)
        }
    }
    LaunchedEffect(p.index) {
        if (p.index in queue.indices && draggingIndex < 0 &&
            queueList.layoutInfo.visibleItemsInfo.none { it.index == p.index }) {
            queueList.scrollToItem(p.index)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val platformOn = p.context?.kind == app.qsmusic.core.model.PlayContextKind.PlatformQueue
            val heartOn = p.context?.kind == app.qsmusic.core.model.PlayContextKind.HeartMode
            val normal = !heartOn && !platformOn
            val modeIndex = when {
                p.shuffle -> 3
                p.repeatMode == PlayRepeat.One -> 2
                p.repeatMode == PlayRepeat.All -> 1
                else -> 0
            }
            val modeIcon = when (modeIndex) {
                3 -> R.drawable.ic_shuffle
                2 -> R.drawable.ic_repeat_one
                1 -> R.drawable.ic_repeat
                else -> R.drawable.ic_in_order
            }
            fun modeName(index: Int) = when (index) {
                3 -> UiText.Shuffle()
                2 -> UiText.RepeatOne()
                1 -> UiText.RepeatAll()
                else -> UiText.InOrder()
            }
            val next = if (!normal) modeIndex else (modeIndex + 1) % 4
            QueuePill(modeIcon, modeName(modeIndex), normal, Modifier.weight(1f),
                action = UiText.ModeSwitch(modeName(next))) {
                when (next) {
                    0 -> player.normalMode(false, PlayRepeat.Off)
                    1 -> player.normalMode(false, PlayRepeat.All)
                    2 -> player.normalMode(false, PlayRepeat.One)
                    else -> player.normalMode(true, PlayRepeat.Off)
                }
                haptic.qsTap()
            }
            QueuePill(R.drawable.ic_heart, UiText.HeartMix(), heartOn, Modifier.weight(1f)) {
                player.toggleHeartMode(); haptic.qsTap()
            }
            QueuePill(R.drawable.ic_queue, UiText.ServiceMix(), platformOn, Modifier.weight(1f)) {
                player.platformQueue()
                haptic.qsTap()
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = if (compact) 2.dp else 22.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (!compact) Text(UiText.Queue(), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(UiText.SongCount(queue.size), color = Color.White.copy(alpha = if (compact) .82f else .55f), fontSize = 13.sp)
            }
            val otherCount = (queue.size - 1).coerceAtLeast(0)
            if (otherCount >= 1 && p.index in queue.indices) {
                val fullClearLabel = pluralStringResource(PlayerR.plurals.queue_clear_others, otherCount, otherCount)
                val unavailableLabel = stringResource(PlayerR.string.queue_clear_unavailable)
                val clearActionEnabled = canEditQueue && !clearing
                Box(
                    modifier = Modifier
                        .then(if (originalSpacing) Modifier.height(34.dp).requiredHeight(48.dp) else Modifier.heightIn(min = 48.dp))
                        .clip(CircleShape)
                        .qsFocusRing(CircleShape, onDark = true)
                        .then(clearAnchor.modifier)
                        .focusRequester(clearBtnFocus)
                        .semantics {
                            contentDescription = fullClearLabel
                            if (!clearActionEnabled) {
                                disabled()
                                stateDescription = unavailableLabel
                            }
                        }
                        .clickable(
                            enabled = clearActionEnabled,
                            role = Role.Button,
                        ) {
                            val snap = player.createQueueClearSnapshot()
                            if (snap == null) {
                                player.showMessage(unavailableLabel)
                            } else {
                                pendingClear = snap
                                clearAnchor.open(listOf(MorphMenuItem(confirmClear, destructive = true) {
                                    confirm(snap)
                                }), width = 174.dp, bare = true) {
                                    Text(UiText.Clear(), color = Color.White, fontSize = 15.sp)
                                }
                            }
                        }
                        .padding(horizontal = if (originalSpacing) 10.dp else 12.dp, vertical = if (originalSpacing) 6.dp else 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = UiText.Clear(),
                        color = Color.White.copy(alpha = if (clearActionEnabled) 0.8f else 0.35f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (queue.isEmpty()) {
            Text(UiText.QueueIsEmpty(), color = Color.White.copy(alpha = 0.5f), fontSize = 15.sp, modifier = Modifier.padding(horizontal = 28.dp, vertical = 24.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), state = queueList, contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(queue, key = { i, s -> "$i-${s.key}" }) { i, s ->
                val queueIndex = i
                val lifted = draggingIndex == i
                val shift by animateFloatAsState(
                    when {
                        draggingIndex < 0 -> 0f
                        i > draggingIndex && i <= destination -> -rowPx
                        i < draggingIndex && i >= destination -> rowPx
                        else -> 0f
                    }, spring(dampingRatio = .9f, stiffness = 540f), label = "queueShift"
                )
                AppleQueueTrackRow(
                    track = s,
                    index = queueIndex,
                    queueSize = queue.size,
                    isCurrent = i == p.index,
                    isPlaying = p.isPlaying,
                    canEditQueue = canEditQueue,
                    lifted = lifted,
                    translationY = if (lifted) dragDy else shift,
                    rowHeight = rowHeight,
                    rowPx = rowPx,
                    originalSpacing = originalSpacing,
                    titleLine = if (originalSpacing) TextUnit.Unspecified else titleLine,
                    artistLine = if (originalSpacing) TextUnit.Unspecified else artistLine,
                    currentRowFocus = currentRowFocus,
                    listState = queueList,
                    pendingFocusTag = focusTargetAfterClear,
                    onClearPendingFocus = { focusTargetAfterClear = null },
                    onRequestFocusTag = { tag -> focusTargetAfterClear = tag },
                    onPlay = { player.playAt(queueIndex) },
                    onMoveImmediate = { from, to -> player.move(from, to) },
                    onDragStart = { draggingIndex = queueIndex; dragDy = 0f },
                    onDragDelta = { dy -> dragDy = (dragDy + dy).coerceIn(-queueIndex * rowPx, (queue.lastIndex - queueIndex) * rowPx) },
                    onDragEnd = {
                        val to = (queueIndex + (dragDy / rowPx).roundToInt()).coerceIn(queue.indices)
                        if (to != queueIndex) player.move(queueIndex, to)
                        draggingIndex = -1; dragDy = 0f
                    },
                    onDragCancel = { draggingIndex = -1; dragDy = 0f },
                )
            }
        }
    }
}

@Composable
private fun QueuePill(icon: Int, label: String, on: Boolean, modifier: Modifier,
    action: String = if (on) UiText.ModeExit(label) else UiText.ModeSwitch(label), onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.14f), tween(220), label = "pillBg")
    val tint by animateColorAsState(if (on) Color.Black.copy(alpha = 0.85f) else Color.White, tween(220), label = "pillTint")
    val scale by animateFloatAsState(if (on) 1f else 0.98f, spring(dampingRatio = 0.72f, stiffness = 420f), label = "pillScale")
    Box(
        modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .semantics(mergeDescendants = true) { contentDescription = label; selected = on }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = action, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.animation.AnimatedContent(
            icon,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(tween(150)) + androidx.compose.animation.scaleIn(tween(150), initialScale = 0.78f))
                    .togetherWith(androidx.compose.animation.fadeOut(tween(110)) + androidx.compose.animation.scaleOut(tween(110), targetScale = 0.78f))
            },
            label = "pillIcon",
        ) { res ->
            Icon(painterResource(res), null, Modifier.size(20.dp), tint = tint)
        }
    }
}
