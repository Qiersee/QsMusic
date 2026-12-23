package app.qsmusic.feature.player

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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.qsmusic.core.model.RepeatMode as PlayRepeat
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.designsystem.component.sizedCover
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun Cover(track: Track, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Color(0xFF2C2C2E))) {
        track.coverUrl?.let {
            // 这张封面所在的盒子会从迷你条的 42dp 飞到全尺寸。Coil 默认按第一次布局时的尺寸解码，
            // 卡片合着的时候只解出约 150px 的图，展开后被放大，所以显得模糊。这里明确按大封面的像素解码。
            val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(64)
            val context = LocalContext.current
            AsyncImage(
                model = remember(it, px) { ImageRequest.Builder(context).data(sizedCover(it, px)).size(px).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Small glass circle button next to the title. */
@Composable
internal fun GlassCircle(icon: Int, label: String, size: Dp, inner: Modifier = Modifier, onClick: () -> Unit) {
    val glassInteraction = remember { MutableInteractionSource() }
    val pressedNow by glassInteraction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressedNow) 0.86f else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "glassCirclePress")
    Box(
        // 不要系统按压底色，改成图标轻微缩放；宽 28dp × 高 48dp 并靠右对齐，视觉右缘严格落在 28dp 边距内与左侧一致。
        Modifier
            .size(width = 28.dp, height = 48.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = glassInteraction, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            // 只留图标，不要圆形底。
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
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.8f else 1f, spring(dampingRatio = 0.55f, stiffness = 600f), label = "press")
    val dim by animateFloatAsState(if (loading) 0.5f else 1f, tween(220), label = "loadingDim")
    Box(
        Modifier
            .size(iconSize * 1.9f)
            .clickable(interaction, null, onClick = onClick)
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
    // 没有歌词时歌词键标灰（点了没有界面反应，后台重新找）。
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
            .semantics { contentDescription = label },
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

/**
 * Apple-style slider: a thin 6dp bar that thickens to 12dp while held. Dragging is relative
 * (not jump-to-finger) and only commits on release.
 */
@Composable
internal fun AppleScrubber(
    value: Float,
    onCommit: (Float) -> Unit,
    enabled: Boolean = true,
    preview: androidx.compose.runtime.MutableState<Float?>? = null,
    below: @Composable (Float, Boolean) -> Unit = { _, _ -> },
) {
    var dragValue by remember(preview) { mutableStateOf<Float?>(null) }
    var active by remember(preview) { mutableStateOf(false) }
    // 手势里要读最新的 value（之前 pointerInput 只按 enabled 重建，拖动从很久以前的位置起算，松手就闪到别处）。
    val latestValue by rememberUpdatedState(value)
    // 松手后先停在松手的位置，等播放器真的跳过去（或 1.5 秒）再跟回实时进度，不会先闪回旧位置。
    var pending by remember(preview) { mutableStateOf<Float?>(null) }
    pending?.let { pv -> if (dragValue == null && abs(value - pv) < 0.015f) SideEffect { pending = null } }
    LaunchedEffect(pending) { if (pending != null) { kotlinx.coroutines.delay(1500); pending = null } }
    val thick by animateFloatAsState(if (active) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "thick")
    val shown = (dragValue ?: pending ?: value).coerceIn(0f, 1f)
    if (preview != null) SideEffect { preview.value = dragValue ?: pending }
    val haptic = LocalHapticFeedback.current
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .graphicsLayer { scaleX = 1f + 0.03f * thick }
                .pointerInput(enabled, preview) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        active = true
                        var v = (dragValue ?: pending ?: latestValue).coerceIn(0f, 1f)
                        var moved = false
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!c.pressed) break
                            val dx = c.position.x - c.previousPosition.x
                            if (abs(dx) > 0f) {
                                moved = true
                                v = (v + dx / size.width).coerceIn(0f, 1f)
                                dragValue = v
                                c.consume()
                            }
                        }
                        if (moved) {
                            pending = v
                            onCommit(v)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        active = false
                        dragValue = null
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val bar = (6f + 6f * thick).dp.toPx()
                val y = size.height / 2
                val r = CornerRadius(bar / 2, bar / 2)
                drawRoundRect(Color.White.copy(alpha = 0.22f + 0.06f * thick), Offset(0f, y - bar / 2), Size(size.width, bar), r)
                drawRoundRect(Color.White.copy(alpha = 0.62f + 0.36f * thick), Offset(0f, y - bar / 2), Size(size.width * shown, bar), r)
            }
        }
        below(shown, active)
    }
}

/** System media volume; follows the hardware volume keys. */
@Composable
internal fun VolumeScrubber(enabled: Boolean) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_volume_down), null, Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.78f))
        Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            AppleScrubber(volume, { v ->
                volume = v
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0)
            }, enabled)
        }
        Icon(painterResource(R.drawable.ic_volume_up), null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.78f))
    }
}

/** Up next: shuffle / repeat toggles, then the queue; long-press the handle to reorder. */
@Composable
internal fun AppleQueue(p: PlaybackState, player: PlayerViewModel) {
    val queue = p.queue
    val queueList = rememberLazyListState(initialFirstVisibleItemIndex = p.index.coerceAtLeast(0))
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeight = 64.dp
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
            // 单键直接点击循环切换 4 种独立播放方式（顺序播放 → 列表循环 → 单曲循环 → 随机播放）。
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
            val modeLabel = when (modeIndex) {
                3 -> UiText.Shuffle()
                2 -> UiText.RepeatOne()
                1 -> UiText.RepeatAll()
                else -> UiText.InOrder()
            }
            QueuePill(modeIcon, modeLabel, normal, Modifier.weight(1f)) {
                val next = if (!normal) modeIndex else (modeIndex + 1) % 4
                when (next) {
                    0 -> player.normalMode(false, PlayRepeat.Off)
                    1 -> player.normalMode(false, PlayRepeat.All)
                    2 -> player.normalMode(false, PlayRepeat.One)
                    else -> player.normalMode(true, PlayRepeat.Off)
                }
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            QueuePill(R.drawable.ic_heart, UiText.HeartMix(), heartOn, Modifier.weight(1f)) {
                player.toggleHeartMode(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            QueuePill(R.drawable.ic_queue, UiText.ServiceMix(), platformOn, Modifier.weight(1f)) {
                player.platformQueue()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = 22.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(UiText.Queue(), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(UiText.SongCount(queue.size), color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
            }
            if (queue.size > 1) {
                Text(
                    UiText.Clear(),
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { (queue.lastIndex downTo 0).filter { it != p.index }.forEach(player::removeAt) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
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
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) dragDy else shift
                            val k = if (lifted) 1.03f else 1f
                            scaleX = k; scaleY = k
                        }
                        .background(when {
                            lifted -> Color.White.copy(alpha = 0.18f)
                            i == p.index -> Color.White.copy(alpha = 0.1f)
                            else -> Color.Transparent
                        })
                        .clickable { player.playAt(queueIndex) }
                        .padding(horizontal = 28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))) { Cover(s, 46.dp) }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(s.title, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artistText, color = Color.White.copy(alpha = 0.55f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier
                            .size(44.dp)
                            .pointerInput(s.key, i, queue, rowPx) {
                                val step = with(density) { rowHeight.toPx() }
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { draggingIndex = i; dragDy = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                    onDragEnd = {
                                        val to = (i + (dragDy / step).roundToInt()).coerceIn(queue.indices)
                                        if (to != i) player.move(i, to)
                                        draggingIndex = -1; dragDy = 0f
                                    },
                                    onDragCancel = { draggingIndex = -1; dragDy = 0f },
                                ) { change, amount -> change.consume(); dragDy = (dragDy + amount.y).coerceIn(-i * step, (queue.lastIndex - i) * step) }
                            }
                            .semantics { contentDescription = UiText.HoldAndDragToReorder() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_drag), null, Modifier.size(20.dp), tint = Color.White.copy(alpha = 0.45f))
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePill(icon: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Color.White.copy(alpha = 0.88f) else Color.White.copy(alpha = 0.14f), tween(220), label = "pillBg")
    val tint by animateColorAsState(if (on) Color.Black.copy(alpha = 0.85f) else Color.White, tween(220), label = "pillTint")
    val scale by animateFloatAsState(if (on) 1f else 0.98f, spring(dampingRatio = 0.72f, stiffness = 420f), label = "pillScale")
    Box(
        modifier
            .height(38.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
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
