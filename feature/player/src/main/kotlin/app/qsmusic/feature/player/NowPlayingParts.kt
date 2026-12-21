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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import app.qsmusic.core.model.supportsLetterWave
import app.qsmusic.core.model.letterLift
import app.qsmusic.core.model.letterLight
import app.qsmusic.core.model.letterTimings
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
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.qsmusic.core.model.RepeatMode as PlayRepeat
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricsParser
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.PlaybackState
import app.qsmusic.core.designsystem.component.sizedCover
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun Cover(track: Track, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Color(0xFF2C2C2E))) {
        track.coverUrl?.let {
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
    val latestValue by rememberUpdatedState(value)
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

/** A row in the lyrics: a sung line, or the "three dots" of an intro / long interlude. */
private data class LyricItem(val atMs: Long, val line: LyricLine?, val untilMs: Long)

private fun lyricItems(l: Lyrics): List<LyricItem> {
    val out = mutableListOf<LyricItem>()
    val first = l.lines.firstOrNull()?.startMs ?: 0
    if (first > 4_000) out += LyricItem(0, null, first)
    l.lines.forEachIndexed { i, line ->
        val next = l.lines.getOrNull(i + 1)?.startMs
        out += LyricItem(line.startMs, line, next ?: (line.startMs + 6_000))
        if (next != null && next - line.endMs.coerceAtLeast(line.startMs) > 10_000 && next - line.startMs > 14_000) {
            out += LyricItem(line.startMs + 6_000, null, next)
        }
    }
    return out
}

/**
 * Apple Music lyrics: big, bold, left-aligned. The current line is bright; others dim and blur
 * with distance. A line change gives the current line a small springy nudge. While the user
 * scrolls, blur turns off; 3 s after they stop it snaps back. Tap a line to seek.
 */
@Composable
internal fun AppleLyrics(
    lineGap: Int = 11,
    scrubbing: Boolean = false,
    letterLyrics: Boolean = false,
    lyrics: Lyrics?,
    positionProvider: () -> Long,
    readings: Map<String, String> = emptyMap(),
    showTranslation: Boolean,
    bottomInset: Dp,
    onRetry: () -> Unit,
    onSeek: (Long) -> Unit,
    alignment: LyricAlignment = LyricAlignment.Start,
) {
    val display = app.qsmusic.core.designsystem.theme.LocalDisplay.current
    if (lyrics == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(UiText.FindingLyrics(), color = Color.White.copy(alpha = 0.78f), fontSize = 17.sp)
        }
        return
    }
    if (lyrics.lines.isEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(UiText.LyricsNotFound(), color = Color.White.copy(alpha = 0.78f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                UiText.SearchAgain(),
                color = Color.White,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 8.dp).clip(CircleShape).clickable(onClick = onRetry).padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
        return
    }
    val items = remember(lyrics) { lyricItems(lyrics) }
    val (lineAlignments, showSpeakerFlags) = remember(lyrics, alignment, items) {
        val duet = lyrics.duetSpeakers
        val aligns = ArrayList<LyricAlignment>(items.size)
        val showFlags = BooleanArray(items.size)
        var lastDuet = LyricAlignment.Start
        var lastShownSpeaker: String? = null
        items.forEachIndexed { idx, it ->
            val sp = it.line?.speaker
            if (it.line == null) {
                lastShownSpeaker = null
            } else if (sp != null && sp != lastShownSpeaker) {
                showFlags[idx] = true
                lastShownSpeaker = sp
            }
            val al = if (duet != null) {
                when {
                    sp == null -> lastDuet
                    LyricsParser.isEnsembleSpeaker(sp) -> LyricAlignment.Center
                    sp.equals(duet.first, ignoreCase = true) -> LyricAlignment.Start.also { lastDuet = it }
                    sp.equals(duet.second, ignoreCase = true) -> LyricAlignment.End.also { lastDuet = it }
                    else -> lastDuet
                }
            } else {
                alignment
            }
            aligns.add(al)
        }
        aligns to showFlags
    }
    val starts = remember(items) { LongArray(items.size) { items[it].atMs } }
    val current by remember(starts, positionProvider) {
        derivedStateOf { starts.lyricIndexAt(positionProvider()) }
    }
    val list = rememberLazyListState()
    var browsing by remember(lyrics) { mutableStateOf(false) }
    val motion = rememberMotionEnabled() && !scrubbing
    val travel = remember(lyrics) { Animatable(0f) }
    val dragging by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging, scrubbing) {
        if (scrubbing) browsing = false
        else if (dragging) browsing = true
        else if (browsing) { delay(3_000); browsing = false }
    }
    val free = !scrubbing && (dragging || browsing)
    val softFocus = android.os.Build.VERSION.SDK_INT >= 31
    var settling by remember(lyrics) { mutableStateOf(false) }
    if (softFocus) LaunchedEffect(lyrics, scrubbing) {
        if (scrubbing) settling = true
        else if (settling) {
            delay(300)
            settling = false
        }
    }
    val clearFocus = scrubbing || settling
    val pixelsPerDp = LocalDensity.current.density
    LaunchedEffect(lyrics, current, free, motion, scrubbing) {
        if (scrubbing && current < 0 && items.isNotEmpty()) {
            travel.snapTo(0f)
            list.scrollToItem(0)
        } else if (current >= 0 && !free) {
            if (!motion) {
                travel.snapTo(0f); list.scrollToItem(current)
            } else coroutineScope {
                launch {
                    travel.animateTo(1f, tween(150, easing = CubicBezierEasing(.16f, 1f, .3f, 1f)))
                    travel.animateTo(0f, spring(dampingRatio = .64f, stiffness = 150f))
                }
                val target = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current }
                if (target == null) list.animateScrollToItem(current)
                else list.animateScrollBy(target.offset.toFloat(), spring(dampingRatio = .88f, stiffness = 110f))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .fadeEdges(bottomInset),
            contentPadding = PaddingValues(top = maxHeight * 0.06f, bottom = maxHeight * 0.94f + bottomInset),
        ) {
            itemsIndexed(items) { i, item ->
                val d = if (current < 0) 0 else abs(i - current)
                val on = i == current
                val alpha by animateFloatAsState(
                    when {
                        on -> 1f
                        free -> 0.55f
                        !softFocus -> (if (i < current) 0.34f else 0.42f) - min(d, 5) * 0.04f
                        i < current -> 0.28f
                        else -> 0.34f
                    },
                    tween(380),
                    label = "lyAlpha",
                )
                val blur = animateFloatAsState(
                    if (!softFocus || clearFocus || free || on) 0f else min(d, 5) * 1.2f,
                    tween(if (clearFocus) 120 else 420), label = "lyBlur",
                )
                val focusEffect by remember(blur, pixelsPerDp) {
                    derivedStateOf {
                        val radius = blur.value * pixelsPerDp
                        if (radius > .1f) BlurEffect(radius, radius, TileMode.Decal) else null
                    }
                }
                val scale by animateFloatAsState(if (on || !motion) 1f else 0.97f, spring(dampingRatio = 0.7f, stiffness = 240f), label = "lyScale")
                val lineLift by animateFloatAsState(
                    if (on && motion) -3f else 0f,
                    spring(dampingRatio = 0.76f, stiffness = 260f),
                    label = "lyLift",
                )
                // Shared travel keeps adjacent rows ordered even when the last row enters mid-scroll.
                val lag = if (free || !motion || current < 0) 0f else
                    (i - current).coerceIn(0, 6) * 2f * travel.value.coerceIn(0f, 1f)
                val lineAlign = lineAlignments[i]
                val colAlign = when (lineAlign) {
                    LyricAlignment.Start -> Alignment.Start
                    LyricAlignment.Center -> Alignment.CenterHorizontally
                    LyricAlignment.End -> Alignment.End
                }
                val textAlign = when (lineAlign) {
                    LyricAlignment.Start -> TextAlign.Start
                    LyricAlignment.Center -> TextAlign.Center
                    LyricAlignment.End -> TextAlign.End
                }
                val boxAlign = when (lineAlign) {
                    LyricAlignment.Start -> Alignment.CenterStart
                    LyricAlignment.Center -> Alignment.Center
                    LyricAlignment.End -> Alignment.CenterEnd
                }
                val pivotX = when (lineAlign) {
                    LyricAlignment.Start -> 0f
                    LyricAlignment.Center -> 0.5f
                    LyricAlignment.End -> 1f
                }
                val dir = when (lineAlign) {
                    LyricAlignment.Start -> 1f
                    LyricAlignment.Center -> 0f
                    LyricAlignment.End -> -1f
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSeek(item.atMs) }
                        .padding(horizontal = 28.dp, vertical = lineGap.dp)
                        .graphicsLayer {
                            val energy = if (motion && !free) travel.value * (1f - d.coerceAtMost(5) * .12f) else 0f
                            this.alpha = alpha
                            scaleX = scale * (1f + .006f * energy)
                            scaleY = scale * (1f + .022f * energy)
                            // The leading edge leads by a fraction of a degree; the trailing settles behind it.
                            val tilt = if (display.tilt == 0) 0f else {
                                val info = list.layoutInfo
                                val row = info.visibleItemsInfo.firstOrNull { it.index == i }
                                val y = if (row == null) 0f else
                                    (row.offset + row.size / 2f - info.viewportStartOffset) /
                                        (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
                                display.angle(y)
                            }
                            rotationZ = .32f * energy * dir + tilt
                            translationX = -2.dp.toPx() * energy * dir
                            translationY = (lag + lineLift).dp.toPx()
                            transformOrigin = TransformOrigin(if (display.tilt == 0) pivotX else display.lyricPivot, .5f)
                            renderEffect = focusEffect
                        },
                    contentAlignment = boxAlign,
                ) {
                    val line = item.line
                    if (line != null) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = colAlign) {
                            if (showSpeakerFlags[i] && !line.speaker.isNullOrBlank()) {
                                Text(
                                    line.speaker!!,
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 3.dp),
                                )
                            }
                            if (line.words.isNotEmpty() && (on || i == current - 1)) {
                                WordSyncedLine(line, positionProvider, letterLyrics, active = on, motion = motion, alignment = lineAlign)
                            } else {
                                Text(
                                    AnnotatedString(line.text),
                                    color = Color.White,
                                    fontSize = 29.sp,
                                    lineHeight = 36.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            readings[line.text]?.let { reading ->
                                Text(reading, color = Color.White.copy(alpha = 0.82f), fontSize = 16.sp,
                                    lineHeight = 21.sp, fontWeight = FontWeight.Medium, textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
                            }
                            val translation = line.translation
                            if (showTranslation && translation != null) {
                                Text(
                                    translation,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 18.sp,
                                    lineHeight = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = textAlign,
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            }
                        }
                    } else {
                        LiveBreathingDots(item.atMs, item.untilMs, positionProvider, on, pivotX)
                    }
                }
            }
        }
    }
}

private val WordLyricStyle = TextStyle(
    color = Color.White,
    fontSize = 29.sp,
    lineHeight = 36.sp,
    fontWeight = FontWeight.Bold,
)

@Composable
private fun LiveBreathingDots(
    atMs: Long,
    untilMs: Long,
    positionProvider: () -> Long,
    active: Boolean,
    pivotX: Float,
) {
    val fraction = if (active && untilMs > atMs) {
        ((positionProvider() - atMs).toFloat() / (untilMs - atMs)).coerceIn(0f, 1f)
    } else 0f
    BreathingDots(fraction, active, pivotX)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordSyncedLine(
    line: LyricLine,
    positionProvider: () -> Long,
    letterLyrics: Boolean,
    active: Boolean,
    motion: Boolean,
    alignment: LyricAlignment = LyricAlignment.Start,
) {
    val horizontalArrangement = when (alignment) {
        LyricAlignment.Start -> Arrangement.Start
        LyricAlignment.Center -> Arrangement.Center
        LyricAlignment.End -> Arrangement.End
    }
    val release by animateFloatAsState(
        if (active) 1f else 0f, tween(if (motion) 120 else 0), label = "lineRelease",
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        line.words.forEach { original ->
            val pieces = remember(original, letterLyrics) {
                if (letterLyrics && supportsLetterWave(original)) letterTimings(original) else null
            }
            if (pieces != null) {
                Row {
                    pieces.forEachIndexed { index, piece ->
                        val fraction = index.toFloat() / pieces.lastIndex.coerceAtLeast(1)
                        Text(piece.text, style = WordLyricStyle, modifier = Modifier.graphicsLayer {
                            val elapsed = if (active) positionProvider() - original.startMs else original.durationMs
                            val light = if (motion) letterLight(elapsed, original.durationMs, index, pieces.size)
                                else if (elapsed >= piece.startMs - original.startMs) 1f else 0f
                            alpha = 0.34f + 0.66f * light
                            translationY = if (motion) -2.8.dp.toPx() * release *
                                letterLift(elapsed, original.durationMs, fraction) else 0f
                        })
                    }
                }
            } else {
                val raw by remember(original, active, positionProvider) {
                    derivedStateOf {
                        if (!active) 1f else {
                            val elapsed = positionProvider() - original.startMs
                            when {
                                elapsed < 0 -> 0f
                                elapsed >= original.durationMs -> 1f
                                else -> elapsed.toFloat() / original.durationMs
                            }
                        }
                    }
                }
                val eased = if (motion) raw * raw * (3f - 2f * raw) else if (raw > 0f) 1f else 0f
                val lift by animateFloatAsState(
                    targetValue = if (active) eased else 0f,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 280f),
                    label = "wordLift",
                )
                Text(original.text, style = WordLyricStyle, modifier = Modifier.graphicsLayer {
                    alpha = if (active) 0.34f + 0.66f * eased else 1f
                    translationY = -2.8.dp.toPx() * lift
                })
            }
        }
    }
}

/** Fades lyrics out at the top and above the controls (DstIn in an offscreen layer). */
private fun Modifier.fadeEdges(bottomInset: Dp): Modifier = this.drawWithContent {
    drawContent()
    val end = (1f - bottomInset.toPx() / size.height).coerceIn(0.3f, 1f)
    drawRect(
        Brush.verticalGradient(
            0f to Color.Transparent, 0.07f to Color.Black, (end - 0.14f) to Color.Black,
            end to Color.Transparent, 1f to Color.Transparent,
        ),
        blendMode = BlendMode.DstIn,
    )
}

/** Intro / interlude dots: light up one by one and breathe with the beat. */
@Composable
private fun BreathingDots(fraction: Float, on: Boolean, pivotX: Float = 0f) {
    val motion = rememberMotionEnabled()
    val t = if (motion) {
        val frame by rememberInfiniteTransition(label = "dots").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "dotsT",
        )
        frame
    } else 0f
    val breathe = if (on) 1f + 0.08f * t else 1f
    Row(
        Modifier.height(36.dp).graphicsLayer { scaleX = breathe; scaleY = breathe; transformOrigin = TransformOrigin(pivotX, 0.5f) },
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (k in 0..2) {
            val lit = ((fraction * 3f) - k).coerceIn(0f, 1f)
            Box(
                Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f + 0.72f * (if (on) lit else 0f))),
            )
        }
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
            val modeMenu = app.qsmusic.core.designsystem.component.rememberMorphAnchor()
            val modeIcon = when {
                p.shuffle -> R.drawable.ic_shuffle
                p.repeatMode == PlayRepeat.One -> R.drawable.ic_repeat_one
                else -> R.drawable.ic_repeat
            }
            val platformOn = p.context?.kind == app.qsmusic.core.model.PlayContextKind.PlatformQueue
            val heartOn = p.context?.kind == app.qsmusic.core.model.PlayContextKind.HeartMode
            val normal = !heartOn && !platformOn
            QueuePill(modeIcon, UiText.PlaybackOrder(), normal, Modifier.weight(1f).then(modeMenu.modifier)) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                modeMenu.open(listOf(
                    app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.InOrder(), checked = normal && !p.shuffle && p.repeatMode == PlayRepeat.Off) { player.normalMode(false, PlayRepeat.Off) },
                    app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.Shuffle(), checked = normal && p.shuffle) { player.normalMode(true, PlayRepeat.Off) },
                    app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.RepeatAll(), checked = normal && !p.shuffle && p.repeatMode == PlayRepeat.All) { player.normalMode(false, PlayRepeat.All) },
                    app.qsmusic.core.designsystem.component.MorphMenuItem(UiText.RepeatOne(), checked = normal && p.repeatMode == PlayRepeat.One) { player.normalMode(false, PlayRepeat.One) }
                ), bare = true) { Icon(painterResource(modeIcon), null, tint = Color.White) }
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
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = tint)
    }
}
