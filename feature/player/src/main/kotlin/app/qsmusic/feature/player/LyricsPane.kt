package app.qsmusic.feature.player

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.R
import app.qsmusic.core.data.lyrics.LyricsEmptyReason
import app.qsmusic.core.data.lyrics.LyricsPaneState
import app.qsmusic.core.designsystem.component.RecoveryActionSpec
import app.qsmusic.core.designsystem.component.RecoveryFullState
import app.qsmusic.core.designsystem.component.RecoveryInlineBanner
import app.qsmusic.core.designsystem.component.localizedFailureTitle
import app.qsmusic.core.designsystem.theme.LocalDisplay
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.UiText
import app.qsmusic.feature.player.R as PlayerR
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
internal fun AppleLyrics(
    lineGap: Int,
    scrubbing: Boolean,
    letterLyrics: Boolean,
    effects: Boolean,
    motionAllowed: Boolean,
    sweep: Boolean,
    rebound: Boolean,
    powerSaving: Boolean,
    lyrics: Lyrics?,
    positionProvider: () -> Long,
    readings: Map<String, String>,
    showTranslation: Boolean,
    bottomInset: Dp,
    onRetry: () -> Unit,
    onSeek: (Long) -> Unit,
    alignment: LyricAlignment,
    interactive: Boolean = true,
    paneState: LyricsPaneState? = null,
    onManualMatch: (() -> Unit)? = null,
) {
    val activeLyrics = paneState?.lyrics ?: lyrics
    val isLoading = (paneState?.loading == true && activeLyrics?.lines.isNullOrEmpty()) ||
        (paneState == null && activeLyrics == null)
    if (isLoading) {
        Box(Modifier.fillMaxSize().padding(bottom = bottomInset), contentAlignment = Alignment.Center) {
            Text(UiText.FindingLyrics(), color = Color.White.copy(alpha = 0.78f), fontSize = 17.sp)
        }
        return
    }
    if (activeLyrics == null || activeLyrics.lines.isEmpty()) {
        val reason = paneState?.emptyReason
        val manualLabel = stringResource(PlayerR.string.lyrics_match_manually)
        val retryAction = RecoveryActionSpec(label = UiText.SearchAgain(), onClick = onRetry, primary = true)
        val manualSecondary = onManualMatch?.let { RecoveryActionSpec(label = manualLabel, onClick = it, primary = false) }
        val manualPrimary = onManualMatch?.let { RecoveryActionSpec(label = manualLabel, onClick = it, primary = true) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = bottomInset)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center,
        ) {
            when (reason) {
                LyricsEmptyReason.Failed -> RecoveryFullState(
                    title = localizedFailureTitle(paneState.failureDetail?.kind ?: FailureKind.Unknown),
                    primaryAction = retryAction,
                    secondaryAction = manualSecondary,
                    diagnostics = listOfNotNull(paneState.failureDetail),
                    onDark = true,
                    showBrokenWave = true,
                )
                LyricsEmptyReason.Instrumental -> RecoveryFullState(
                    title = stringResource(PlayerR.string.lyrics_instrumental_title),
                    primaryAction = manualPrimary,
                    onDark = true,
                    showBrokenWave = false,
                )
                LyricsEmptyReason.SourceDisabled -> RecoveryFullState(
                    title = stringResource(PlayerR.string.lyrics_disabled_title),
                    primaryAction = manualPrimary,
                    onDark = true,
                    showBrokenWave = false,
                )
                LyricsEmptyReason.NotFound, null -> RecoveryFullState(
                    title = UiText.LyricsNotFound(),
                    primaryAction = retryAction,
                    secondaryAction = manualSecondary,
                    onDark = true,
                    showBrokenWave = false,
                )
            }
        }
        return
    }
    if (activeLyrics.untimed) {
        val align = when (alignment) {
            LyricAlignment.Start -> TextAlign.Start
            LyricAlignment.Center -> TextAlign.Center
            LyricAlignment.End -> TextAlign.End
        }
        key(activeLyrics) {
            LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = interactive,
                contentPadding = PaddingValues(start = 26.dp, end = 26.dp, top = 24.dp, bottom = bottomInset + 32.dp),
                verticalArrangement = Arrangement.spacedBy(lineGap.coerceAtLeast(6).dp)) {
                itemsIndexed(activeLyrics.lines) { _, line ->
                    Text(line.text, scope = "lyrics", color = Color.White, fontSize = 23.sp,
                        textAlign = align, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        return
    }
    val timeline = remember(activeLyrics, alignment) { VocalTimeline(activeLyrics, alignment) }
    val rows = timeline.rows
    // Only the active glyph painters need the precise per-frame clock. Share one edge
    // lookup across the list, including overlapping harmonies and interludes.
    val interval by remember(timeline, positionProvider) {
        derivedStateOf(structuralEqualityPolicy()) { timeline.intervalAt(positionProvider()) }
    }
    val current = timeline.anchorIn(interval)
    val preferred = timeline.highlightIn(interval)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceAtLeast(0))
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember(timeline) { mutableStateOf(false) }
    val scrolling by remember(list) { derivedStateOf { list.isScrollInProgress } }
    LaunchedEffect(dragging, scrubbing, scrolling) {
        if (scrubbing) browsing = false
        else if (dragging) browsing = true
        else if (browsing && !scrolling) {
            delay(3000)
            browsing = false
        }
    }
    val free = !scrubbing && (dragging || browsing)
    val motion = motionAllowed && !scrubbing
    val density = LocalDensity.current
    val travel = remember(timeline) { Animatable(600f) }
    var wave by remember(timeline) { mutableStateOf<LyricWave?>(null) }
    val focus = remember(timeline) { FocusHistory() }
    val depth = rememberDepth(powerSaving)
    var settling by remember { mutableStateOf(false) }
    val elastic = rebound && motion && !powerSaving && !settling
    LaunchedEffect(scrubbing) {
        if (scrubbing) settling = true
        else if (settling) {
            delay(300)
            settling = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val horizontal = maxOf((maxWidth * .078f).coerceIn(18.dp, 28.dp), (maxWidth - 840.dp) / 2)
        val viewport = (maxHeight - bottomInset).coerceAtLeast(1.dp)
        val crowding = with(LocalDensity.current) {
            smoothUnit((204.sp.toPx() - viewport.toPx()) / 72.sp.toPx())
        }
        val breathingRoom = smoothUnit((viewport.value - 205f) / 260f)
        val anchor = when {
            !interactive -> viewport * .34f
            effects -> (viewport * (.066f + .109f * breathingRoom)).coerceAtMost(110.dp)
            else -> viewport * .06f
        }
        val compression = if (timeline.stacked.getOrNull(current) == true) crowding else 0f
        val space = with(LocalDensity.current) {
            val heading = if (rows.getOrNull(current)?.label != null) 19.sp.toPx() * (1 - compression) else 0f
            ((viewport * .88f - anchor - lineGap.dp * (1 - .94f * compression)).toPx() - heading).roundToInt()
        }
        val wraps = remember(timeline, maxWidth) { mutableStateMapOf<Int, VocalWrap>() }
        val within by remember(wraps, current, positionProvider, space) {
            derivedStateOf { wraps[current]?.offset(positionProvider(), space) ?: 0 }
        }
        LaunchedEffect(timeline, current, within, free, motion, scrubbing, effects) {
            wave = null
            val previous = focus.row
            focus.row = current
            val target = current.coerceAtLeast(0)
            if (free || rows.isEmpty()) {
                travel.snapTo(600f)
                return@LaunchedEffect
            }
            val gap = rows.getOrNull(target + 1)?.atMs?.minus(rows[target].atMs) ?: 2500L
            val visible = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            val shift = (visible?.offset ?: 0) + within
            if (scrubbing && motionAllowed && !powerSaving && previous != null &&
                current >= 0 && abs(current - previous) in 1..3 && visible != null && shift != 0) {
                // Follow nearby cues without queuing a long scroll behind the seek thumb.
                list.animateScrollBy(shift.toFloat(), tween(105))
            } else if (!motion || previous == null || current < 0 || abs(current - previous) > 5) {
                travel.snapTo(600f)
                list.scrollToItem(target, within)
            } else coroutineScope {
                val fast = gap in 1..950
                if (elastic && visible != null && previous in 0 until current && shift > 0 &&
                    rows[target].line != null && gap >= 185
                ) {
                    val curve = LyricWave.fromScroll(
                        rows[target].atMs - rows[previous].atMs, gap, shift / density.density, shift.toFloat(),
                    )
                    travel.snapTo(0f)
                    wave = curve
                    try {
                        // Advance the list and glyphs from the same frame, including dropped frames.
                        list.scroll {
                            var moved = 0f
                            travel.animateTo(600f, tween(curve.durationMs, easing = LinearEasing)) {
                                val delta = (shift * curve.scroll(value / 600f)).roundToInt() - moved
                                if (delta != 0f) moved += scrollBy(delta)
                            }
                        }
                    } finally {
                        wave = null
                    }
                    return@coroutineScope
                }
                if (visible != null && shift != 0 && previous != current) launch {
                    travel.snapTo(0f)
                    travel.animateTo(600f, tween(if (fast) 350 else 600, easing = LinearEasing))
                } else travel.snapTo(600f)
                if (visible == null) list.animateScrollToItem(target, within)
                else if (shift != 0) {
                    val spring = when {
                        !effects -> spring<Float>(dampingRatio = .88f, stiffness = 110f)
                        previous == current -> spring<Float>(dampingRatio = 1f, stiffness = 205f)
                        fast -> spring<Float>(dampingRatio = .97f, stiffness = 295f)
                        gap > 2800L -> spring<Float>(dampingRatio = .86f, stiffness = 89f)
                        else -> spring<Float>(dampingRatio = .90f, stiffness = 148f)
                    }
                    list.animateScrollBy(shift.toFloat(), spring)
                }
            }
        }
        LazyColumn(
            state = list,
            userScrollEnabled = interactive,
            modifier = Modifier.fillMaxWidth().height(viewport)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .fadeEdges(),
            contentPadding = PaddingValues(top = anchor, bottom = (viewport - anchor).coerceAtLeast(0.dp)),
        ) {
            itemsIndexed(rows) { i, cue ->
                val active = i == preferred || timeline.singingIn(i, interval)
                val distance = if (current < 0) 0 else abs(i - current)
                val after = i > current
                val alpha by animateFloatAsState(
                    when {
                        active -> if (cue.backing) .89f else 1f
                        free -> .58f
                        depth == null -> (if (after) .45f else .36f) - min(distance, 5) * .04f
                        after -> .36f
                        else -> .29f
                    },
                    tween(if (!motion) 0 else if (effects && !active && !after) 510 else if (active) 190 else 340),
                    label = "lyricOpacity",
                )
                val clear = scrubbing || settling || free
                val blur by animateFloatAsState(
                    if (depth == null || clear || active) 0f else min(distance, 5) * 1.2f,
                    tween(when {
                        !motionAllowed -> 0
                        clear -> 115
                        active -> 145
                        else -> 420
                    }), label = "lyricDepth",
                )
                val presence by animateFloatAsState(
                    if (active) 1f else 0f,
                    tween(if (!motion) 0 else if (active) 220 else if (effects) 435 else 230),
                    label = "lyricPresence",
                )
                val pivot = when (cue.align) {
                    LyricAlignment.Start -> 0f
                    LyricAlignment.Center -> .5f
                    LyricAlignment.End -> 1f
                }
                val display = LocalDisplay.current
                val squeeze = if (timeline.stacked[i]) crowding else 0f
                val vertical = (lineGap * (if (cue.backing) .42f else 1f) * (1f - squeeze * .94f)).dp
                // Keep bleed padding constant across rows when elastic wave is enabled so
                // layer bounds and transformOrigin never jump when distance changes.
                val bleedPx = if (elastic) with(density) { 23.sp.roundToPx() } else 0
                val bleedDp = with(density) { bleedPx.toDp() }
                val isDuet = activeLyrics.duetSpeakers != null && cue.align != LyricAlignment.Center
                val indent = if (cue.backing) 12.dp else 0.dp
                val spare = if (isDuet) (maxWidth * .10f).coerceAtMost(48.dp) else 0.dp
                Box(
                    Modifier.fillMaxWidth()
                        .then(if (interactive) Modifier.clickable { onSeek(cue.atMs) } else Modifier)
                        .padding(horizontal = horizontal, vertical = vertical)
                        .vocalLeading(squeeze, cue.backing)
                        .layout { measurable, constraints ->
                            val child = measurable.measure(constraints)
                            layout(child.width, (child.height - bleedPx * 2).coerceAtLeast(0)) { child.place(0, -bleedPx) }
                        }
                        .graphicsLayer {
                            val phase = if (free || !motion || current < 0) 600f else travel.value
                            val energy = if (phase >= 600f) 0f else
                                smoothUnit(phase / 150) * (1f - smoothUnit((phase - 120f) / 460f)) *
                                    (1f - distance.coerceAtMost(5) * .12f)
                            val pulling = wave != null && distance <= 1
                            val lag = if (pulling) 0f else if (effects) rippleLag(phase, i - current)
                                else (i - current).coerceIn(0, 6) * 2f * energy
                            this.alpha = alpha
                            // Keep the horizontal glyph grid fixed when focus changes.
                            scaleX = 1f
                            scaleY = if (pulling) 1f else 1f + .014f * energy
                            val tilt = if (display.tilt == 0) 0f else display.angle(list.relativeCenter(i))
                            rotationZ = tilt
                            translationX = 0f
                            translationY = (lag - if (motion) 2.5f * presence else 0f).dp.toPx()
                            transformOrigin = TransformOrigin(if (display.tilt == 0) pivot else display.lyricPivot, .5f)
                            renderEffect = depth?.effect(blur)
                        }.padding(vertical = bleedDp).padding(
                            start = if (pivot == 1f) spare else indent,
                            end = if (pivot == 0f) spare else indent,
                        ),
                    contentAlignment = when (cue.align) {
                        LyricAlignment.Start -> Alignment.CenterStart
                        LyricAlignment.Center -> Alignment.Center
                        LyricAlignment.End -> Alignment.CenterEnd
                    },
                ) {
                    val line = cue.line
                    if (line == null) {
                        Interlude(cue, positionProvider, active, i < current, motion, effects, powerSaving)
                    } else {
                        val align = when (cue.align) {
                            LyricAlignment.Start -> TextAlign.Start
                            LyricAlignment.Center -> TextAlign.Center
                            LyricAlignment.End -> TextAlign.End
                        }
                        val bounds = remember(cue) { WaveBounds() }
                        val weight = if (timeline.stacked[i]) .5f else when (i - current) {
                            0 -> 1f
                            -1 -> .84f
                            else -> .66f
                        }
                        val rolling = elastic && !free && distance <= 1
                        val waveModifier = Modifier.lyricWave(rolling, bounds, weight, { wave }, { travel.value / 600f })
                        val secondary = if (!rolling) Modifier else Modifier.graphicsLayer {
                            val curve = wave
                            val t = travel.value / 600f
                            scaleY = if (curve == null) 1f else
                                1f + weight * curve.strain(t, .55f)
                        }
                        Column(Modifier.fillMaxWidth()) {
                            cue.label?.takeIf { squeeze < .999f }?.let { speaker ->
                                val labelSpace = with(LocalDensity.current) { 16.sp.toDp() + 3.dp }
                                Text(speaker, color = Color.White.copy(alpha = .64f * (1f - squeeze)),
                                    fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold,
                                    textAlign = align, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().height(labelSpace * (1f - squeeze)))
                            }
                            val onWrap = remember(wraps, i) {
                                { geometry: VocalWrap? ->
                                    if (geometry == null) wraps.remove(i) else wraps[i] = geometry
                                    Unit
                                }
                            }
                            VocalText(cue, active, positionProvider, { presence }, letterLyrics, sweep && motionAllowed,
                                effects, motion, powerSaving, bounds, waveModifier, onWrap)
                            readings[line.text]?.let { reading ->
                                Text(reading, color = Color.White.copy(alpha = .82f), fontSize = 16.sp,
                                    lineHeight = 21.sp, fontWeight = FontWeight.Medium, textAlign = align,
                                    modifier = Modifier.fillMaxWidth().then(secondary).padding(top = 3.dp))
                            }
                            if (showTranslation) line.translation?.let { translation ->
                                Text(translation, color = Color.White.copy(alpha = .72f),
                                    fontSize = if (cue.backing) 15.sp else 18.sp,
                                    lineHeight = if (cue.backing) 20.sp else 24.sp,
                                    fontWeight = FontWeight.SemiBold, textAlign = align,
                                    modifier = Modifier.fillMaxWidth().then(secondary).padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
        }
        paneState?.refreshError?.let { refreshDetail ->
            RecoveryInlineBanner(
                title = stringResource(PlayerR.string.lyrics_refresh_failed),
                action = RecoveryActionSpec(label = UiText.SearchAgain(), onClick = onRetry, primary = true),
                diagnostics = listOf(refreshDetail),
                onDark = true,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(horizontal = horizontal, vertical = 8.dp),
            )
        }
    }
}

/** Use a little of the font's internal leading when several voices share a short display. */
private fun Modifier.vocalLeading(amount: Float, backing: Boolean): Modifier {
    if (amount <= 0f) return this
    return layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        val em = (if (backing) 21.sp else 29.sp).toPx()
        val spare = (child.height - em * 1.07f).coerceAtLeast(0f)
        val inset = (amount * min(em * .105f, spare * .5f)).roundToInt()
        layout(child.width, child.height - inset * 2) { child.place(0, -inset) }
    }
}

private class FocusHistory(var row: Int? = null)

private fun LazyListState.relativeCenter(index: Int): Float {
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return 0f
    return (row.offset + row.size / 2f - info.viewportStartOffset) /
        (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
}

private class LyricDepth(private val density: Float) {
    private val effects = arrayOfNulls<RenderEffect>(31)

    fun effect(dp: Float): RenderEffect? {
        val step = (dp * 5).roundToInt().coerceIn(effects.indices)
        if (step == 0) return null
        val radius = step * .2f * density
        return effects[step] ?: BlurEffect(radius, radius, TileMode.Decal).also { effects[step] = it }
    }
}

@Composable
private fun rememberDepth(powerSaving: Boolean): LyricDepth? {
    val density = LocalDensity.current.density
    return remember(density, powerSaving) {
        if (Build.VERSION.SDK_INT >= 31 && !powerSaving) LyricDepth(density) else null
    }
}

private fun Modifier.fadeEdges() = drawWithCache {
    val mask = Brush.verticalGradient(
        0f to Color.Transparent, .06f to Color.Black, .88f to Color.Black, 1f to Color.Transparent,
    )
    // DstIn with alpha=1 is a no-op. Keep the original shader coordinates but only
    // touch the two fading strips. Round outwards to avoid seams on fractional edges.
    val top = kotlin.math.ceil(size.height * .06f)
    val bottom = kotlin.math.floor(size.height * .88f).coerceAtLeast(top)
    onDrawWithContent {
        drawContent()
        clipRect(bottom = top) { drawRect(mask, blendMode = BlendMode.DstIn) }
        clipRect(top = bottom) { drawRect(mask, blendMode = BlendMode.DstIn) }
    }
}

@Composable
private fun Interlude(
    cue: VocalCue, position: () -> Long, active: Boolean, passed: Boolean, motion: Boolean,
    effects: Boolean, powerSaving: Boolean,
) {
    val label = stringResource(R.string.lyric_interlude)
    Canvas(Modifier.size(54.dp, 36.dp).semantics { contentDescription = label }) {
        val duration = (cue.endMs - cue.atMs).coerceAtLeast(1)
        val elapsed = when {
            active -> (position() - cue.atMs).coerceIn(0, duration)
            passed -> duration
            else -> 0L
        }
        val progress = elapsed.toFloat() / duration
        val enhanced = motion && effects && !powerSaving
        val entry = if (enhanced) smoothUnit(elapsed / 430f) else 0f
        val exit = if (enhanced) smoothUnit(1f - (duration - elapsed) / 510f) else 0f
        for (i in 0..2) {
            val lit = smoothUnit(progress * 3 - i)
            val pulse = if (enhanced && active) interludePulse(progress, elapsed / 1000f, i) else .5f
            val wave = (pulse - .5f) * entry * (1 - exit)
            val x = center.x + (i - 1) * 19.dp.toPx() * (1f - .24f * exit)
            val y = center.y - (wave * 3.8f + exit * 2).dp.toPx()
            val point = Offset(x, y)
            val radius = 5.4.dp.toPx() * (1f + .26f * wave) * (1f - .52f * exit)
            if (active && enhanced) {
                drawCircle(Color.White, radius * 1.68f, point,
                    alpha = .075f * lit * pulse * entry * (1f - exit))
            }
            drawCircle(Color.White, radius, point, alpha = (.32f + .68f * lit) * (1f - .89f * exit))
        }
    }
}
