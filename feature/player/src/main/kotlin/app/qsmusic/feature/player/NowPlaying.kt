package app.qsmusic.feature.player

import app.qsmusic.core.model.UiText

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.widthIn
import app.qsmusic.core.data.artwork.MotionArtworkRepository
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.downloadMenuItem
import app.qsmusic.core.designsystem.component.pickDuration
import app.qsmusic.core.designsystem.component.rememberMorphAnchor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.Track
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import app.qsmusic.core.designsystem.theme.Qs
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt


/** Opens and closes the now-playing card. Created at the app root. */
@Stable
class NowPlayingController internal constructor(private val scope: CoroutineScope) {
    internal val progress = Animatable(0f)
    var shown by mutableStateOf(false)
        private set

    var miniCapsule by mutableStateOf<Rect?>(null)
    var miniArt by mutableStateOf<Rect?>(null)

    internal var drag by mutableFloatStateOf(0f)
    internal var dragging by mutableStateOf(false)
    internal var closeFrom by mutableStateOf<Rect?>(null)
    internal var origin by mutableStateOf<Rect?>(null)
    internal var originArt by mutableStateOf<Rect?>(null)
    private var transition: Job? = null

    val coversApp: Boolean get() = shown && !dragging && progress.value >= 0.999f

    fun open() {
        transition?.cancel()
        if (!shown) { origin = miniCapsule; originArt = miniArt }
        shown = true; closeFrom = null; drag = 0f

        transition = scope.launch {
            withFrameNanos { }
            progress.animateTo(1f, spring(dampingRatio = 0.88f, stiffness = 190f))
        }
    }

    fun closeThen(action: () -> Unit) {
        close()
        scope.launch { delay(260); action() }
    }

    fun close(from: Rect? = null) {
        transition?.cancel()
        closeFrom = from; dragging = false; drag = 0f
        transition = scope.launch {
            progress.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 210f))
            shown = false; closeFrom = null
        }
    }
}

@Composable
fun rememberNowPlayingController(): NowPlayingController {
    val scope = rememberCoroutineScope()
    return remember { NowPlayingController(scope) }
}

@Composable
fun NowPlayingHost(
    controller: NowPlayingController,
    onOpenArtist: (Artist) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val preload: PlayerViewModel = hiltViewModel()
    val preloadState = preload.state.collectAsStateWithLifecycle()
    val preloadCover by remember { derivedStateOf { preloadState.value.track?.coverUrl } }
    PreloadAlbumBackdrop(preloadCover)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val p = controller.progress.value.coerceIn(0f, 1f)
        val behind = if (controller.dragging) (1f - controller.drag / height * 1.4f).coerceIn(0f, 1f) * p else p
        val covered = controller.shown && p >= 0.999f && !controller.dragging && controller.closeFrom == null
        Box(
            Modifier
                .fillMaxSize()
                .then(if (controller.shown) Modifier.clearAndSetSemantics { } else Modifier)
                .graphicsLayer {
                    alpha = if (covered) 0f else 1f
                    val k = 1f - 0.07f * behind
                    scaleX = k; scaleY = k
                    translationY = 8.dp.toPx() * behind
                    shape = RoundedCornerShape((40f * min(1f, behind * 4f)).dp)
                    clip = behind > 0.001f
                    renderEffect = if (behind > .001f) {
                        val r = (10.dp.toPx() * behind).coerceAtLeast(.01f)
                        BlurEffect(r, r)
                    } else null
                },
        ) {
            CompositionLocalProvider(LocalMusicMotionActive provides (p < .999f)) { content() }
            if (behind > 0.001f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f * behind)))
        }
        if (controller.shown) NowPlayingSheet(controller, onOpenArtist, onOpenAlbum)
    }
}

private enum class Mode { Art, Lyrics, Queue }

private fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(
    a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
    a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t,
)

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

@Composable
private fun NowPlayingSheet(
    controller: NowPlayingController,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (String) -> Unit,
    player: PlayerViewModel = hiltViewModel(),
) {
    val p by player.state.collectAsStateWithLifecycle()
    val likedIds by player.liked.collectAsStateWithLifecycle()
    val sessionQuality by player.sessionQuality.collectAsStateWithLifecycle()
    val sleepTimer by player.sleepTimer.collectAsStateWithLifecycle()
    val moreAnchor = rememberMorphAnchor()
    val starAnchor = rememberMorphAnchor()
    val qualityAnchor = rememberMorphAnchor()
    val toolsAnchor = rememberMorphAnchor()
    val trackActions = app.qsmusic.core.designsystem.component.LocalTrackActions.current
    val sheetHost = app.qsmusic.core.designsystem.component.LocalSheet.current
    val cacheProgress by player.cacheProgress.collectAsStateWithLifecycle()
    val cacheVersion by player.cacheVersion.collectAsStateWithLifecycle()
    val lyricSourceAnchor = rememberMorphAnchor()
    val context = LocalContext.current
    val message by player.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); player.consumeMessage() }
    }
    val settings by player.settings.collectAsStateWithLifecycle()
    val lyricProviders by player.lyricProviders.collectAsStateWithLifecycle()
    var enriched by remember(p.track) { mutableStateOf<Track?>(null) }
    LaunchedEffect(p.track) { p.track?.let { enriched = player.catalogTrack(it) } }
    val track = enriched ?: p.track
    val currentLyricProvider = track?.let { lyricProviders[it.key] }?.takeIf { provider ->
        provider.source?.let { settings.isFeatureEnabled(it, app.qsmusic.core.model.PlatformFeature.Lyrics) } != false
    } ?: app.qsmusic.core.data.lyrics.LyricsRepository.LyricProvider.Auto
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(if (settings.showLyricsByDefault) Mode.Lyrics else Mode.Art) }
    var lyrics by remember(track?.key) { mutableStateOf<Lyrics?>(null) }
    var lyricsAttempt by remember(track?.key) { mutableIntStateOf(0) }
    LaunchedEffect(track?.key, lyricsAttempt, currentLyricProvider, settings.platformFeatures) {
        val t = track ?: return@LaunchedEffect
        lyrics = null
        val result = player.lyricsFor(t)
        if (isActive) lyrics = result
    }

    val noLyrics = lyrics?.lines?.isEmpty() == true
    var openLyricsWhenFound by remember(track?.key) { mutableStateOf(false) }
    LaunchedEffect(lyrics) {
        val l = lyrics ?: return@LaunchedEffect
        if (l.lines.isNotEmpty() && openLyricsWhenFound) { openLyricsWhenFound = false; mode = Mode.Lyrics }
        if (l.lines.isEmpty() && mode == Mode.Lyrics && currentLyricProvider == app.qsmusic.core.data.lyrics.LyricsRepository.LyricProvider.Auto) {
            mode = Mode.Art
        }
    }
    var motionTarget by remember { mutableStateOf<MotionArtworkRepository.MotionArt?>(null) }
    var motion by remember { mutableStateOf<MotionArtworkRepository.MotionArt?>(null) }
    var motionReady by remember { mutableStateOf(false) }
    val motionFade = remember { Animatable(0f) }
    LaunchedEffect(track?.album, track?.artists?.firstOrNull()?.name, settings.animatedArtwork) {
        val t = track
        motionTarget = if (t != null && settings.animatedArtwork) player.motionArtFor(t) else null
    }
    LaunchedEffect(motionTarget) {
        if (motionTarget == motion) return@LaunchedEffect
        if (motionFade.value > 0f) motionFade.animateTo(0f, tween(320, easing = FastOutSlowInEasing))
        motionReady = false
        motion = motionTarget
    }
    LaunchedEffect(motionReady, motion) {
        if (motionReady && motion != null) motionFade.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
    }
    val motionShown = motionFade.value

    val latest by rememberUpdatedState(p)
    var position by remember { mutableLongStateOf(p.positionNow()) }
    LaunchedEffect(Unit) { while (isActive) withFrameNanos { position = latest.positionNow() } }
    val lyricOffsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val lyricOffsetMs = track?.let { lyricOffsets[it.key] } ?: 0L
    val lyricPosition = (position + lyricOffsetMs).coerceAtLeast(0L)

    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (isActive) { delay(500); now = System.currentTimeMillis() } }
    BackHandler(enabled = mode != Mode.Art) { mode = Mode.Art }
    var goMenu by remember { mutableStateOf(false) }
    BackHandler(enabled = goMenu) { goMenu = false }
    val windowSize = LocalWindowInfo.current.containerSize
    PredictiveBackHandler(enabled = mode == Mode.Art && !goMenu) { events ->
        val h = windowSize.height.toFloat()
        try {
            events.collect { e -> controller.dragging = true; controller.drag = e.progress * h * 0.3f }
            controller.close(dragRect(Rect(0f, 0f, windowSize.width.toFloat(), h), controller.drag))
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            scope.launch {
                val a = Animatable(controller.drag)
                a.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 400f)) { controller.drag = value }
                controller.dragging = false
            }
            throw e
        }
    }

    val m by animateFloatAsState(if (mode == Mode.Art) 0f else 1f, spring(dampingRatio = 0.86f, stiffness = 260f), label = "mode")
    val inlineLines = lyrics?.lines?.takeIf { l -> l.isNotEmpty() && !l.all { it.text.isBlank() || "纯音乐" in it.text } }
    val inlineOn = settings.inlineLyric && inlineLines != null
    val inlineSlot by animateFloatAsState(if (inlineOn) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 300f), label = "inlineSlot")
    val inlineText = inlineLines?.let { l -> lyrics?.indexAt(lyricPosition)?.takeIf { it in l.indices }?.let { l[it].text } }.orEmpty()
    val pausedShrink by animateFloatAsState(if (p.isPlaying || p.loading) 1f else 0.84f, spring(dampingRatio = 0.62f, stiffness = 220f), label = "shrink")
    val controlsShown = mode != Mode.Lyrics || !p.isPlaying || now - lastTouch < 5000
    val controlsAlpha by animateFloatAsState(if (controlsShown) 1f else 0f, tween(if (controlsShown) 220 else 600), label = "controls")

    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()

    val dismissDrag = Modifier.pointerInput(mode) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (controller.progress.value < 0.98f) return@awaitEachGesture
            val headerLimit = statusTop + (62.dp + 76.dp).toPx()
            if (mode != Mode.Art && down.position.y > headerLimit) return@awaitEachGesture
            val tracker = VelocityTracker()
            var total = Offset.Zero
            var engaged = false
            while (true) {
                val event = awaitPointerEvent()
                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(c.uptimeMillis, c.position)
                if (!c.pressed) break
                total += c.position - c.previousPosition
                if (!engaged && abs(total.x) > viewConfiguration.touchSlop && abs(total.x) > abs(total.y)) break
                if (!engaged && total.y > viewConfiguration.touchSlop && abs(total.y) > abs(total.x) * 1.4f) {
                    engaged = true; controller.dragging = true
                }
                if (c.isConsumed && !engaged && total.getDistance() > viewConfiguration.touchSlop) break
                if (engaged) {
                    controller.drag = (controller.drag + (c.position - c.previousPosition).y).coerceAtLeast(0f)
                    c.consume()
                }
            }
            if (engaged) {
                val v = tracker.calculateVelocity().y
                val full = Rect(0f, 0f, size.width.toFloat(), size.height.toFloat())
                if (controller.drag > size.height * 0.16f || v > 1400f) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    controller.close(dragRect(full, controller.drag))
                } else scope.launch {
                    val a = Animatable(controller.drag)
                    a.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 400f)) { controller.drag = value }
                    controller.dragging = false
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().then(dismissDrag)) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val pad = with(density) { 28.dp.toPx() }
        val prog = controller.progress.value.coerceIn(0f, 1f)
        val full = Rect(0f, 0f, w, h)
        val start = controller.closeFrom ?: if (controller.dragging) dragRect(full, controller.drag) else full
        val mini = controller.origin ?: Rect(16f, h * .86f, w - 16f, h * .86f + with(density) { 52.dp.toPx() })
        val sheet = lerpRect(mini, start, prog)
        val sheetRadius = when {
            controller.dragging -> with(density) { 40.dp.toPx() }
            prog >= 0.999f -> 0f
            else -> lerpF(mini.height / 2f, with(density) { 40.dp.toPx() }, prog)
        }
        val miniTint = Qs.colors.glassTint
        val motionInCover = motion?.inCover == true
        val motionA = if (motionInCover) 0f else motionShown * (1f - m) * smooth01((prog - 0.8f) / 0.2f)
        val coverMotionA = if (motionInCover) motionShown * smooth01((prog - 0.8f) / 0.2f) else 0f
        val contentAlpha = ((prog - 0.55f) / 0.45f).coerceIn(0f, 1f)
        var controlsHeight by remember { mutableIntStateOf(0) }
        var titleHeight by remember { mutableIntStateOf(with(density) { 56.dp.toPx().roundToInt() }) }

        // Artwork: big (shrinks when paused) ↔ small top-left (lyrics / queue), morphed from the mini player.
        val artTopMin = statusTop + with(density) { 60.dp.toPx() }
        val reservedControls = controlsHeight.takeIf { it > 0 }?.toFloat() ?: with(density) { 290.dp.toPx() }
        val titleGap = with(density) { 26.dp.toPx() }
        val slot = with(density) { (InlineLyricHeight * inlineSlot + 14.dp).toPx() }
        val stackBottom = h - reservedControls - slot
        val bigSize = min(w - pad * 2, stackBottom - titleHeight - titleGap - artTopMin)
            .coerceAtLeast(with(density) { 64.dp.toPx() })
        val artTop = max(artTopMin, stackBottom - titleHeight - titleGap - bigSize)
        val bigLeft = (w - bigSize) / 2
        val bigRect = Rect(bigLeft, artTop, bigLeft + bigSize, artTop + bigSize)
        val shrunk = Rect(
            bigRect.center.x - bigSize * pausedShrink / 2, bigRect.center.y - bigSize * pausedShrink / 2,
            bigRect.center.x + bigSize * pausedShrink / 2, bigRect.center.y + bigSize * pausedShrink / 2,
        )
        val smallSize = with(density) { 62.dp.toPx() }
        val smallTop = statusTop + with(density) { 68.dp.toPx() }
        val smallRect = Rect(pad, smallTop, pad + smallSize, smallTop + smallSize)
        val cardScale = if (controller.dragging || controller.closeFrom != null) (sheet.width / w).coerceIn(0.3f, 1f) else 1f
        val artInSheet = lerpRect(shrunk, smallRect, m).let { r ->
            Rect(sheet.left + r.left * cardScale, sheet.top + r.top * cardScale, sheet.left + r.right * cardScale, sheet.top + r.bottom * cardScale)
        }
        val artFrom = controller.originArt
            ?: Rect(mini.left + mini.height * .15f, mini.top + mini.height * .15f, mini.left + mini.height * .85f, mini.bottom - mini.height * .15f)
        val art = lerpRect(artFrom, artInSheet, prog)
        val artRadius = lerpF(with(density) { 7.dp.toPx() }, with(density) { lerpF(12f, 8f, m).dp.toPx() }, prog)

        val menuBackdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize().layerBackdrop(menuBackdrop)) {

        Box(
            Modifier
                .offset { IntOffset(sheet.left.roundToInt(), sheet.top.roundToInt()) }
                .size(with(density) { sheet.width.toDp() }, with(density) { sheet.height.toDp() })
                .graphicsLayer { alpha = smooth01(prog / 0.32f) }
                .clip(RoundedCornerShape(with(density) { sheetRadius.toDp() }))
                .background(Color(0xFF1C1C1E))
                .pointerInput(Unit) {

                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        lastTouch = System.currentTimeMillis()
                    }
                },
        ) {
            AlbumBackdrop(
                track?.coverUrl,
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .graphicsLayer {
                        val k = (sheet.width / w).coerceIn(0.3f, 1f)
                        scaleX = k; scaleY = k
                        transformOrigin = TransformOrigin(0f, 0f)
                    },
            )
            Box(Modifier.fillMaxSize().background(miniTint.copy(alpha = miniTint.alpha * (1f - smooth01(prog / 0.45f)))))
            val mo = motion
            if (mo != null && !mo.inCover && prog > 0.01f) {
                val url = mo.tallUrl ?: mo.squareUrl
                val baseH = if (url == mo.tallUrl) w * 4f / 3f else w
                val subjectTop = if (url == mo.tallUrl) 0.155f else 0f
                val subjectBottom = if (url == mo.tallUrl) 0.67f else 1f
                val titleTopArt = bigRect.bottom + titleGap
                val bandTop = artTopMin + with(density) { 6.dp.toPx() }
                val bandBottom = titleTopArt - with(density) { 24.dp.toPx() }
                val zoom = ((bandBottom - bandTop) / ((subjectBottom - subjectTop) * baseH)).coerceIn(1f, 1.3f)
                val vidH = baseH * zoom
                val vidW = w * zoom
                val subjectH = (subjectBottom - subjectTop) * vidH
                val vidTop = (bandTop + ((bandBottom - bandTop) - subjectH).coerceAtLeast(0f) / 2f - subjectTop * vidH)
                    .coerceAtMost(bandBottom - subjectBottom * vidH)
                val base = mo.bgColor?.let { Color(it) } ?: Color.Black
                Box(
                    Modifier
                        .wrapContentSize(Alignment.TopStart, unbounded = true)
                        .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                        .graphicsLayer {
                            val k = (sheet.width / w).coerceIn(0.3f, 1f)
                            scaleX = k; scaleY = k
                            transformOrigin = TransformOrigin(0f, 0f)
                            alpha = motionA
                            clip = true
                        },
                ) {
                    Box(Modifier.fillMaxSize().background(base))
                    if (url != null) key(url) {
                        MotionArtworkVideo(
                            url,
                            active = p.isPlaying && m < 0.5f && prog > 0.98f,
                            onFirstFrame = { motionReady = true },
                            modifier = Modifier
                                .offset { IntOffset(((w - vidW) / 2f).roundToInt(), vidTop.roundToInt()) }
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(with(density) { vidW.toDp() }, with(density) { vidH.toDp() }),
                        )
                    }
                    Box(
                        Modifier
                            .offset { IntOffset(0, vidTop.roundToInt() - 1) }
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(Brush.verticalGradient(listOf(base, base.copy(alpha = 0f)))),
                    )
                    Box(
                        Modifier
                            .offset { IntOffset(0, (vidTop + vidH * 0.45f).roundToInt()) }
                            .fillMaxWidth()
                            .height(with(density) { (vidH * 0.5f).toDp() })
                            .background(Brush.verticalGradient(listOf(Color.Transparent, base.copy(alpha = 0.7f), base))),
                    )
                    Box(
                        Modifier
                            .offset { IntOffset(0, (vidTop + vidH * 0.95f).roundToInt() - 2) }
                            .fillMaxSize()
                            .background(base),
                    )
                    val bright = base.luminance() > 0.55f
                    if (bright) {
                        val fadeTop = titleTopArt - with(density) { 110.dp.toPx() }
                        Box(
                            Modifier
                                .offset { IntOffset(0, fadeTop.roundToInt()) }
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = 0f),
                                        0.2f to Color.Black.copy(alpha = 0.26f),
                                        0.5f to Color.Black.copy(alpha = 0.36f),
                                        1f to Color.Black.copy(alpha = 0.42f),
                                    ),
                                ),
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(with(density) { (statusTop + 90.dp.toPx()).toDp() })
                            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (bright) 0.4f else 0.32f), Color.Transparent))),
                    )
                }
            }

            Box(
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .graphicsLayer {
                        alpha = contentAlpha
                        if (controller.dragging || controller.closeFrom != null) {
                            val k = (sheet.width / w).coerceIn(0.3f, 1f)
                            scaleX = k; scaleY = k
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        val blur = 14.dp.toPx() * (1f - prog)
                        renderEffect = if (blur > .1f) BlurEffect(blur, blur) else null
                    },
            ) {

                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = with(density) { statusTop.toDp() } + 8.dp)
                        .size(width = 38.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.38f))
                        .clickable { controller.close() },
                )
                val borrowedLyricSource = lyrics?.takeIf { it.lines.isNotEmpty() }?.source?.takeIf { it != track?.source }
                var shownLyricSource by remember { mutableStateOf(borrowedLyricSource) }
                if (borrowedLyricSource != null) shownLyricSource = borrowedLyricSource
                val lyricSourceSplit by animateFloatAsState(
                    if (mode == Mode.Lyrics && borrowedLyricSource != null) 1f else 0f,
                    spring(dampingRatio = 0.86f, stiffness = 260f),
                    label = "lyricSourceSplit",
                )
                PlayingFrom(
                    p.context,
                    track?.source,
                    compactProgress = m,
                    lyricSource = shownLyricSource,
                    lyricSourceSplit = lyricSourceSplit,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(top = with(density) { statusTop.toDp() } + 18.dp, start = 28.dp, end = 28.dp),
                )

                // Title: below the big artwork, or beside the small one.
                val titleY = lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m)
                val titleX = lerpF(pad, smallRect.right + with(density) { 14.dp.toPx() }, m)
                Row(
                    Modifier
                        .offset { IntOffset(titleX.roundToInt(), titleY.roundToInt()) }
                        .width(with(density) { (w - titleX - pad).toDp() })
                        .onSizeChanged { titleHeight = it.height },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    var titleBoxW by remember { mutableIntStateOf(0) }
                    var titleTextW by remember(track?.key) { mutableIntStateOf(0) }
                    var artistTextW by remember(track?.key) { mutableIntStateOf(0) }
                    val titleScroll = remember(track?.key) { Animatable(0f) }
                    val artistScroll = remember(track?.key) { Animatable(0f) }
                    val marqueeGap = 48.dp
                    val marqueeGapPx = with(density) { marqueeGap.toPx() }
                    val marqueeVelPx = with(density) { 40.dp.toPx() }
                    val titleOverflows = titleBoxW > 0 && titleTextW > titleBoxW
                    val artistOverflows = titleBoxW > 0 && artistTextW > titleBoxW
                    LaunchedEffect(track?.key, titleBoxW, titleTextW, artistTextW) {
                        titleScroll.snapTo(0f)
                        artistScroll.snapTo(0f)
                        if (!titleOverflows && !artistOverflows) return@LaunchedEffect
                        val titleDist = if (titleOverflows) titleTextW + marqueeGapPx else 0f
                        val artistDist = if (artistOverflows) artistTextW + marqueeGapPx else 0f
                        val titleMs = ((titleDist / marqueeVelPx) * 1000f).roundToInt().coerceAtLeast(1)
                        val artistMs = ((artistDist / marqueeVelPx) * 1000f).roundToInt().coerceAtLeast(1)
                        while (isActive) {
                            delay(3_000L)
                            kotlinx.coroutines.coroutineScope {
                                if (titleOverflows) {
                                    launch {
                                        titleScroll.animateTo(titleDist, tween(titleMs, easing = androidx.compose.animation.core.LinearEasing))
                                        titleScroll.snapTo(0f)
                                    }
                                }
                                if (artistOverflows) {
                                    launch {
                                        artistScroll.animateTo(artistDist, tween(artistMs, easing = androidx.compose.animation.core.LinearEasing))
                                        artistScroll.snapTo(0f)
                                    }
                                }
                            }
                        }
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(end = 6.dp)
                            .onSizeChanged { titleBoxW = it.width }
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = track != null) { goMenu = true },
                    ) {
                        SyncedMarqueeText(
                            text = track?.title ?: UiText.NotPlaying(),
                            color = Color.White,
                            fontSize = lerpF(21f, 17f, m).sp,
                            fontWeight = FontWeight.SemiBold,
                            scrollPx = { titleScroll.value },
                            overflows = titleOverflows,
                            gap = marqueeGap,
                            onMeasureWidth = { titleTextW = it },
                        )
                        SyncedMarqueeText(
                            text = track?.artistText.orEmpty(),
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = lerpF(20f, 16f, m).sp,
                            fontWeight = FontWeight.Normal,
                            scrollPx = { artistScroll.value },
                            overflows = artistOverflows,
                            gap = marqueeGap,
                            onMeasureWidth = { artistTextW = it },
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    track?.let { t ->
                        StarButton(
                            liked = t.key in likedIds,
                            modifier = starAnchor.modifier,
                            onLongClick = {
                                player.prepareLikeTargets(t)
                                starAnchor.open(
                                    player.likeSources.map { src ->
                                        MorphMenuItem(src.label, keepOpen = true, trailing = { LikeStar(player, src) }) { player.toggleLikeOn(src) }
                                    },
                                    width = 220.dp,
                                    bare = true,
                                ) {
                                    androidx.compose.material3.Icon(
                                        androidx.compose.ui.res.painterResource(if (t.key in likedIds) R.drawable.ic_star else R.drawable.ic_star_outline),
                                        null, Modifier.size(23.dp), tint = Color.White,
                                    )
                                }
                            },
                        ) { player.toggleLike(t) }
                    }
                    GlassCircle(R.drawable.ic_more, UiText.More(), 32.dp, inner = moreAnchor.modifier) {
                        val t = track ?: return@GlassCircle
                        moreAnchor.open(
                            buildList {
                                val own = player.ownPlaylists(t.source)
                                if (own.isNotEmpty()) add(MorphMenuItem(UiText.AddToPlaylist(), R.drawable.ic_plus, children = own.take(10).map { pl -> MorphMenuItem(pl.name) { player.addToPlaylist(pl, t) } }))
                                player.removablePlaylist(t)?.let { pl -> add(MorphMenuItem(UiText.RemoveFromPlaylist(), R.drawable.ic_trash, destructive = true) { player.removeFromPlaylist(pl, t) }) }
                                add(MorphMenuItem(UiText.PlayNext(), R.drawable.ic_play_next) { player.playNext(t) })
                                add(MorphMenuItem(UiText.AddToQueue(), R.drawable.ic_queue) { player.enqueue(t) })
                                t.albumId?.let { id -> add(MorphMenuItem(UiText.GoToAlbum(), R.drawable.ic_album) { controller.closeThen { onOpenAlbum(id) } }) }
                                val validArtists = t.artists.filter { it.id.isNotBlank() }
                                when {
                                    validArtists.size == 1 -> add(MorphMenuItem(UiText.GoToArtist(), R.drawable.ic_mic) { controller.closeThen { onOpenArtist(validArtists[0]) } })
                                    validArtists.size > 1 -> add(
                                        MorphMenuItem(
                                            UiText.GoToArtist(),
                                            R.drawable.ic_mic,
                                            children = validArtists.map { a -> MorphMenuItem(a.name) { controller.closeThen { onOpenArtist(a) } } },
                                        ),
                                    )
                                }
                                trackActions?.let { a -> if (a.canDownload(t)) add(MorphMenuItem(UiText.Download(), R.drawable.ic_download) { a.download(listOf(t)) }) }
                                if (t.coverUrl != null) add(MorphMenuItem(UiText.DownloadAlbumCover(), R.drawable.ic_download_cover) { player.saveCover(t) })
                                add(MorphMenuItem(UiText.Share(), R.drawable.ic_share) {
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, player.shareText(t))
                                    context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                })
                            },
                            width = 240.dp,
                            bare = true,
                        ) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_more), null, Modifier.size(18.dp), tint = Color.White) }
                    }
                }

                if (inlineSlot > 0.01f) {
                    InlineLyric(
                        text = inlineText,
                        modifier = Modifier
                            .offset { IntOffset(pad.roundToInt(), (bigRect.bottom + titleGap + titleHeight + 14.dp.toPx()).roundToInt()) }
                            .width(with(density) { (w - pad * 2).toDp() })
                            .height(InlineLyricHeight)
                            .graphicsLayer { alpha = inlineSlot * (1f - m * 2f).coerceIn(0f, 1f) }
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                                enabled = m < 0.5f && inlineText.isNotBlank(),
                            ) { mode = Mode.Lyrics; lastTouch = System.currentTimeMillis() },
                    )
                }

                // Middle: lyrics or queue (empty in artwork mode).
                var activePane by remember { mutableStateOf(if (mode == Mode.Queue) Mode.Queue else Mode.Lyrics) }
                if (mode != Mode.Art) activePane = mode
                val listTop = smallRect.bottom + with(density) { 20.dp.toPx() }
                if (m > 0.01f) {
                    Box(
                        Modifier
                            .offset { IntOffset(0, listTop.roundToInt()) }
                            .fillMaxWidth()
                            .height(with(density) { (h - listTop - (if (activePane == Mode.Lyrics) 0f else controlsHeight.toFloat())).coerceAtLeast(0f).toDp() })
                            .graphicsLayer { alpha = ((m - 0.3f) / 0.7f).coerceIn(0f, 1f) },
                    ) {
                        AnimatedContent(activePane, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) }, label = "pane") { pane ->
                            when (pane) {
                                Mode.Lyrics -> AppleLyrics(
                                    lyrics = lyrics,
                                    positionMs = lyricPosition,
                                    showTranslation = settings.showTranslation,
                                    bottomInset = with(density) { controlsHeight.toDp() } * controlsAlpha,
                                    alignment = settings.lyricAlignment,
                                    onRetry = { lyricsAttempt++ },
                                    onSeek = { player.seekTo((it - lyricOffsetMs).coerceAtLeast(0L)); lastTouch = System.currentTimeMillis() },
                                )
                                Mode.Queue -> AppleQueue(p, player)
                                Mode.Art -> Box(Modifier)
                            }
                        }
                    }
                }

                // Bottom controls: progress + quality badge, transport, volume, lyrics / tools / queue.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { controlsHeight = it.height }
                        .graphicsLayer { alpha = controlsAlpha; translationY = (1f - controlsAlpha) * 40.dp.toPx() }
                        .then(
                            if (controlsShown) {
                                Modifier.pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = true)
                                        lastTouch = System.currentTimeMillis()
                                        down.consume()
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            event.changes.forEach { it.consume() }
                                            if (event.changes.none { it.pressed }) break
                                        }
                                    }
                                }
                            } else Modifier,
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 28.dp)
                        .padding(bottom = 10.dp),
                ) {
                    val duration = p.durationMs
                    val currentQuality = player.effectiveQuality(settings, sessionQuality)
                    val qualityLabel = when (track?.source) {
                        app.qsmusic.core.model.Source.Spotify, app.qsmusic.core.model.Source.AppleMusic -> "256k AAC"
                        app.qsmusic.core.model.Source.YouTube -> "Opus"
                        else -> currentQuality.badge
                    }
                    AppleScrubber(
                        value = if (duration > 0) position.toFloat() / duration else 0f,
                        onCommit = { f -> player.seekTo((f * duration).toLong()); lastTouch = System.currentTimeMillis() },
                        enabled = controlsShown,
                    ) { f, active ->
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                            val pos = (f * duration).toLong()
                            val tint = Color.White.copy(alpha = if (active) 0.95f else 0.72f)
                            Text(
                                formatTime(pos),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tint,
                                modifier = Modifier.align(Alignment.CenterStart),
                            )
                            Box(
                                qualityAnchor.modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                                    .clickable(interactionSource = null, indication = null) {
                                        lastTouch = System.currentTimeMillis()
                                        qualityAnchor.open(
                                            app.qsmusic.core.model.AudioQuality.entries.map { q ->
                                                MorphMenuItem(q.label, checked = q == currentQuality) { player.switchQuality(q) }
                                            },
                                            width = 170.dp,
                                            bare = true,
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(50))
                                                    .background(Color.White.copy(alpha = 0.14f))
                                                    .border(0.5.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(qualityLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.88f))
                                            }
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(qualityLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.88f))
                            }
                            Text(
                                "−" + formatTime((duration - pos).coerceAtLeast(0)),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tint,
                                modifier = Modifier.align(Alignment.CenterEnd),
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TransportButton(R.drawable.ic_previous, UiText.PreviousSong(), 36.dp) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); player.previous()
                        }
                        TransportButton(
                            if (p.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                            if (p.isPlaying) UiText.Pause() else UiText.Play(),
                            46.dp,
                            swap = p.isPlaying,
                            loading = p.loading,
                        ) { player.togglePlayPause() }
                        TransportButton(R.drawable.ic_next, UiText.NextSong(), 36.dp) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); player.next()
                        }
                    }
                    VolumeScrubber(enabled = controlsShown)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 18.dp, start = 26.dp, end = 26.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val lyricsSelected = mode == Mode.Lyrics
                        val lyricsDimmed = noLyrics && !lyricsSelected
                        ToggleGlyph(
                            icon = R.drawable.ic_lyrics,
                            label = UiText.Lyrics(),
                            selected = lyricsSelected,
                            inner = lyricSourceAnchor.modifier,
                            dimmed = lyricsDimmed,
                            onLongClick = {
                                val t = track ?: return@ToggleGlyph
                                lastTouch = System.currentTimeMillis()
                                val providers = player.availableLyricProviders()
                                lyricSourceAnchor.open(
                                    providers.map { prov ->
                                        MorphMenuItem(prov.label, checked = prov == currentLyricProvider) {
                                            player.setLyricProvider(t.key, prov)
                                        }
                                    },
                                    width = 190.dp,
                                    bare = true,
                                ) {
                                    Box(
                                        Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = if (lyricsSelected) 0.22f else 0f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        androidx.compose.material3.Icon(
                                            androidx.compose.ui.res.painterResource(R.drawable.ic_lyrics),
                                            null,
                                            Modifier.size(22.dp).graphicsLayer { alpha = if (lyricsDimmed) 0.34f else 1f },
                                            tint = Color.White.copy(alpha = if (lyricsSelected) 1f else 0.78f),
                                        )
                                    }
                                }
                            },
                        ) {
                            lastTouch = System.currentTimeMillis()
                            if (noLyrics && mode != Mode.Lyrics) {
                                openLyricsWhenFound = true
                                lyricsAttempt++
                            } else {
                                mode = if (mode == Mode.Lyrics) Mode.Art else Mode.Lyrics
                            }
                        }
                        ToggleGlyph(R.drawable.ic_tools, UiText.Tools(), selected = false, inner = toolsAnchor.modifier) {
                            lastTouch = System.currentTimeMillis()
                            val t = track
                            val timerChoices = listOf(
                                null to UiText.Off(),
                                15 to UiText.Minutes(15),
                                30 to UiText.Minutes(30),
                                45 to UiText.Minutes(45),
                                60 to UiText.Minutes(60),
                                0 to UiText.EndOfSong(),
                            ).map { (mins, label) ->
                                val isChecked = sleepTimer == mins
                                MorphMenuItem(label, checked = isChecked) { player.setSleepTimer(mins) }
                            } + run {
                                val custom = sleepTimer?.takeIf { it !in listOf(0, 15, 30, 45, 60) }
                                MorphMenuItem(
                                    if (custom != null) UiText.CustomTimer() + " · " + formatTimerMinutes(custom) else UiText.CustomTimer() + "…",
                                    checked = custom != null,
                                ) {
                                    sheetHost.pickDuration(UiText.SleepTimer(), custom ?: 90) { player.setSleepTimer(it) }
                                }
                            }
                            toolsAnchor.open(
                                buildList {
                                    add(
                                        MorphMenuItem(
                                            if (sleepTimer != null) UiText.SleepTimer() + " · " + (if (sleepTimer == 0) UiText.EndOfSong() else formatTimerMinutes(sleepTimer!!)) else UiText.SleepTimer(),
                                            R.drawable.ic_history,
                                            children = timerChoices,
                                        ),
                                    )
                                    if (t != null) {
                                        add(
                                            MorphMenuItem(
                                                if (lyricOffsetMs != 0L) UiText.LyricsTiming() + " · " + formatLyricOffset(lyricOffsetMs) else UiText.LyricsTiming(),
                                                R.drawable.ic_lyrics,
                                                children = listOf(
                                                    MorphMenuItem(UiText.CurrentOffset(), keepOpen = true, trailing = { LyricOffsetBadge(player, t.key) }) {},
                                                    MorphMenuItem(UiText.EarlierS(String.format("%.1f", 0.1)), keepOpen = true) { player.adjustLyricOffset(t.key, 100L) },
                                                    MorphMenuItem(UiText.LaterS(String.format("%.1f", 0.1)), keepOpen = true) { player.adjustLyricOffset(t.key, -100L) },
                                                    MorphMenuItem(UiText.EarlierS(String.format("%.1f", 0.5)), keepOpen = true) { player.adjustLyricOffset(t.key, 500L) },
                                                    MorphMenuItem(UiText.LaterS(String.format("%.1f", 0.5)), keepOpen = true) { player.adjustLyricOffset(t.key, -500L) },
                                                    MorphMenuItem(UiText.ResetTiming(), keepOpen = true) { player.resetLyricOffset(t.key) },
                                                ),
                                            ),
                                        )
                                    }
                                    val pinnable = player.pinnableSources()
                                    if (pinnable.size > 1) {
                                        add(
                                            MorphMenuItem(
                                                UiText.PinSources(),
                                                R.drawable.ic_reorder,
                                                trailing = if (settings.pinnedSources.isNotEmpty()) {
                                                    {
                                                        androidx.compose.material3.Icon(
                                                            androidx.compose.ui.res.painterResource(R.drawable.ic_check),
                                                            null,
                                                            Modifier.size(16.dp),
                                                            tint = Qs.colors.label,
                                                        )
                                                    }
                                                } else null,
                                                children = listOf(
                                                    MorphMenuItem(UiText.UnpinAll(), keepOpen = true, trailing = { PinCheck(player, null) }) { player.clearPinnedSources() },
                                                ) + pinnable.map { src ->
                                                    MorphMenuItem(src.label, keepOpen = true, trailing = { PinCheck(player, src) }) { player.togglePinnedSource(src) }
                                                },
                                            ),
                                        )
                                    }
                                    if (t != null) {
                                        val otherSources = player.otherSourcesOf(t.source)
                                            .filter { settings.isFeatureEnabled(it, app.qsmusic.core.model.PlatformFeature.Playback) }
                                        if (otherSources.isNotEmpty()) {
                                            add(
                                                MorphMenuItem(
                                                    UiText.SwitchSource(),
                                                    R.drawable.ic_music_note,
                                                    children = otherSources.map { target ->
                                                        MorphMenuItem(target.label) { player.switchSource(t, target) }
                                                    },
                                                ),
                                            )
                                        }
                                        if (player.canCache(t)) {
                                            val progress = cacheProgress[t.key]
                                            val cached = cacheVersion.let { player.cachedQuality(t) }
                                            add(
                                                when {
                                                    progress != null -> MorphMenuItem(UiText.CachingProgress((progress * 100).toInt()), R.drawable.ic_cache) {}
                                                    cached != null -> MorphMenuItem(UiText.Cached() + " · " + cached.label, R.drawable.ic_cache, children = listOf(
                                                        MorphMenuItem(UiText.RemoveFromCache(), R.drawable.ic_trash, destructive = true) { player.removeFromCache(t) },
                                                    ))
                                                    else -> MorphMenuItem(UiText.CacheThisSong(), R.drawable.ic_cache) { player.cacheNow(t) }
                                                },
                                            )
                                        }
                                        trackActions?.downloadMenuItem(t)?.let(::add)
                                        if (t.coverUrl != null) add(MorphMenuItem(UiText.DownloadAlbumCover(), R.drawable.ic_download_cover) { player.saveCover(t) })
                                        add(MorphMenuItem(UiText.ShareSong(), R.drawable.ic_share) {
                                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, player.shareText(t))
                                            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        })
                                        add(MorphMenuItem(UiText.ShareLyrics(), R.drawable.ic_lyrics) {
                                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, player.shareLyricsText(t, lyrics))
                                            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        })
                                    }
                                },
                                width = 264.dp,
                                bare = true,
                            ) {
                                Box(
                                    Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    androidx.compose.material3.Icon(
                                        androidx.compose.ui.res.painterResource(R.drawable.ic_tools),
                                        null,
                                        Modifier.size(22.dp),
                                        tint = Color.White.copy(alpha = 0.78f),
                                    )
                                }
                            }
                        }
                        ToggleGlyph(R.drawable.ic_queue, UiText.Queue(), mode == Mode.Queue) {
                            mode = if (mode == Mode.Queue) Mode.Art else Mode.Queue
                        }
                    }
                }
            }
        }

        if (track != null) {
            Box(
                Modifier
                    .offset { IntOffset(art.left.roundToInt(), art.top.roundToInt()) }
                    .graphicsLayer { alpha = 1f - motionA }
                    .size(with(density) { art.width.toDp() }, with(density) { art.height.toDp() })
                    .shadow(
                        with(density) { lerpF(2f, 26f, prog * (1f - m) * (if (pausedShrink < 0.95f) 0.45f else 1f)).toDp() },
                        RoundedCornerShape(with(density) { artRadius.toDp() }),
                        clip = false,
                    )
                    .clip(RoundedCornerShape(with(density) { artRadius.toDp() }))
                    .clickable { if (mode != Mode.Art) mode = Mode.Art },
            ) {
                Cover(track, with(density) { bigSize.toDp() })
                val cm = motion
                if (cm != null && cm.inCover) cm.squareUrl?.let { u ->
                    key(u) {
                        MotionArtworkVideo(
                            u,
                            active = p.isPlaying && m < 0.5f && prog > 0.98f,
                            onFirstFrame = { motionReady = true },
                            modifier = Modifier
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(with(density) { bigSize.toDp() })
                                .graphicsLayer {
                                    val k = if (bigSize > 0f) art.width / bigSize else 1f
                                    scaleX = k; scaleY = k
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    alpha = coverMotionA
                                },
                        )
                    }
                }
            }
        }

        }

        if (track != null) {
            val menuBottom = sheet.top + lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m) + with(density) { 14.dp.toPx() }
            val menuTop = sheet.top + lerpF(bigRect.bottom + titleGap + titleHeight, smallRect.bottom, m) + with(density) { 10.dp.toPx() }
            GoToMenu(
                visible = goMenu && prog > 0.98f,
                backdrop = menuBackdrop,
                track = track,
                bottomPx = menuBottom,
                topPx = menuTop,
                onDismiss = { goMenu = false },
                onAlbum = { id -> goMenu = false; controller.closeThen { onOpenAlbum(id) } },
                onArtist = { a -> goMenu = false; controller.closeThen { onOpenArtist(a) } },
            )
        }
    }
}

@Composable
private fun SourcePill(track: Track) {
    PlatformLogo(track.source, Modifier.padding(end = 10.dp), size = 22.dp, color = Color.White.copy(alpha = 0.9f))
}

internal fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

@Composable
private fun GoToMenu(
    visible: Boolean,
    backdrop: Backdrop,
    track: Track,
    bottomPx: Float,
    topPx: Float,
    onDismiss: () -> Unit,
    onAlbum: (String) -> Unit,
    onArtist: (Artist) -> Unit,
) {
    val anim = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            shown = true
            anim.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 420f))
        } else if (shown) {
            anim.animateTo(0f, spring(dampingRatio = 1f, stiffness = 700f))
            shown = false
        }
    }
    if (!shown) return
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val density = LocalDensity.current
    var menuHeight by remember { mutableIntStateOf(0) }
    val minTop = with(density) { 56.dp.toPx() }
    val above = bottomPx - menuHeight >= minTop
    val albumId = track.albumId
    val artists = remember(track.key) { track.artists.filter { it.id.isNotBlank() } }
    var pickingArtist by remember(visible, track.key) { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .offset { IntOffset(with(density) { 18.dp.roundToPx() }, (if (above) bottomPx - menuHeight else topPx).roundToInt()) }
                .width(250.dp)
                .onSizeChanged { menuHeight = it.height }
                .graphicsLayer {
                    val v = anim.value
                    alpha = v.coerceIn(0f, 1f)
                    val s = 0.55f + 0.45f * v
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(0.15f, if (above) 1f else 0f)
                }
                .shadow(24.dp, RoundedCornerShape(26.dp), clip = false, ambientColor = Color.Black.copy(alpha = 0.3f), spotColor = Color.Black.copy(alpha = 0.3f))
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { RoundedCornerShape(26.dp) },
                    effects = {
                        vibrancy()
                        blur(24.dp.toPx())
                    },
                    onDrawSurface = {
                        drawRect(Color.White.copy(alpha = 0.16f))
                        drawRect(Color.Black.copy(alpha = 0.12f))
                    },
                )
                .clip(RoundedCornerShape(26.dp))
                .border(0.6.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(26.dp))
                .padding(vertical = 8.dp),
        ) {
            AnimatedContent(
                targetState = pickingArtist,
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(tween(220)) { it / 3 * dir } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(180)) { -it / 3 * dir } + fadeOut(tween(140)))
                },
                label = "goToArtistSub",
            ) { choosing ->
                Column {
                    if (!choosing) {
                        if (albumId != null) GoToRow(R.drawable.ic_album, UiText.GoToAlbum(), track.album) { onAlbum(albumId) }
                        if (artists.isNotEmpty()) {
                            GoToRow(
                                icon = R.drawable.ic_mic,
                                title = UiText.GoToArtist(),
                                subtitle = track.artistText,
                                showChevron = artists.size > 1,
                            ) {
                                if (artists.size == 1) onArtist(artists[0]) else pickingArtist = true
                            }
                        }
                        if (albumId == null && artists.isEmpty()) {
                            GoToRow(R.drawable.ic_info, UiText.PageUnavailable(), track.source.label) { onDismiss() }
                        }
                    } else {
                        GoToRow(R.drawable.ic_back, UiText.ChooseArtist(), track.title) { pickingArtist = false }
                        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                            artists.forEach { a ->
                                GoToArtistRow(a.name, track.source.label) { onArtist(a) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoToRow(icon: Int, title: String, subtitle: String, showChevron: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(icon), null,
            tint = Color.White, modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (showChevron) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(R.drawable.ic_chevron_right), null,
                tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun GoToArtistRow(name: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
    ) {
        Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(subtitle, color = Color.White.copy(alpha = 0.50f), fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

private val InlineLyricHeight = 44.dp

@Composable
private fun InlineLyric(text: String, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        contentAlignment = Alignment.CenterStart,
        transitionSpec = {
            (fadeIn(tween(420, delayMillis = 60)) + slideInVertically(tween(420)) { it / 4 }) togetherWith
                (fadeOut(tween(260)) + slideOutVertically(tween(320)) { -it / 4 }) using SizeTransform(clip = false)
        },
        label = "inlineLyric",
    ) { line ->
        val blur by transition.animateFloat(transitionSpec = { tween(380) }, label = "inlineBlur") { state ->
            if (state == EnterExitState.Visible) 0f else 12f
        }
        Text(
            line,
            color = Color.White.copy(alpha = 0.68f),
            fontSize = 15.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val r = blur.dp.toPx()
                    renderEffect = if (r > 0.1f) BlurEffect(r, r, TileMode.Decal) else null
                },
        )
    }
}

internal fun dragRect(full: Rect, drag: Float): Rect {
    val f = (drag / full.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val inset = full.width * 0.07f * f
    return Rect(full.left + inset, full.top + drag, full.right - inset, full.bottom + drag - full.height * 0.05f * f)
}

private fun smooth01(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}


@Composable
private fun LoadingStar() {
    val tint = app.qsmusic.core.designsystem.theme.Qs.colors.label
    val animation = androidx.compose.animation.core.rememberInfiniteTransition(label = "favoriteLookup")
    val phase = animation.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        animation = tween(1100, easing = androidx.compose.animation.core.LinearEasing)), label = "starStroke")
    androidx.compose.foundation.Canvas(Modifier.size(22.dp).semantics { contentDescription = UiText.CheckingFavorites() }) {
        val outline = androidx.compose.ui.graphics.Path()
        for (i in 0..9) {
            val angle = Math.PI * (i / 5.0 - .5)
            val radius = size.minDimension * (if (i % 2 == 0) .43f else .225f)
            val x = center.x + kotlin.math.cos(angle).toFloat() * radius
            val y = center.y + kotlin.math.sin(angle).toFloat() * radius
            if (i == 0) outline.moveTo(x,y) else outline.lineTo(x,y)
        }
        outline.close()
        val length = androidx.compose.ui.graphics.PathMeasure().apply { setPath(outline, true) }.length
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(1.7.dp.toPx(),
            cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        drawPath(outline, tint.copy(alpha = .23f), style = stroke)
        drawPath(outline, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke.width,
            cap = stroke.cap, join = stroke.join, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                floatArrayOf(length * .34f, length * .66f), (1f - phase.value) * length)))
    }
}

@Composable
private fun LikeStar(player: PlayerViewModel, source: app.qsmusic.core.model.Source) {
    val targets by player.likeTargets.collectAsState()
    val liked by player.liked.collectAsState()
    val t = targets[source]
    val reading by player.readingLikes.collectAsState()
    val known = source in targets && source !in reading
    val ready by animateFloatAsState(if (known) 1f else 0f, tween(260, easing = FastOutSlowInEasing), label = "likeStarReady")
    val on = known && t != null && t.key in liked
    val dim by animateFloatAsState(if (!known || t != null) 1f else 0.32f, tween(260), label = "likeStarDim")
    val fill by animateFloatAsState(if (on) 1f else 0f, tween(220, easing = FastOutSlowInEasing), label = "likeStarFill")
    val tint = app.qsmusic.core.designsystem.theme.Qs.colors.label
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
        if (ready < 1f) Box(Modifier.graphicsLayer { alpha = 1f - ready }) { LoadingStar() }
        if (ready > 0f) LikeStarGlyphs(tint, fill, Modifier.graphicsLayer { alpha = dim * ready })
    }
}

@Composable
private fun LikeStarGlyphs(tint: Color, fill: Float, modifier: Modifier) {
    Box(modifier.size(22.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(R.drawable.ic_star_outline), null,
            Modifier.size(20.dp).graphicsLayer { alpha = 1f - fill }, tint = tint,
        )
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(R.drawable.ic_star), null,
            Modifier.size(20.dp).graphicsLayer { alpha = fill; val s = 0.8f + 0.2f * fill; scaleX = s; scaleY = s }, tint = tint,
        )
    }
}

@Composable
private fun PinCheck(player: PlayerViewModel, source: app.qsmusic.core.model.Source?) {
    val settings by player.settings.collectAsStateWithLifecycle()
    val on = if (source == null) settings.pinnedSources.isEmpty() else source in settings.pinnedSources
    val a by animateFloatAsState(if (on) 1f else 0f, tween(200), label = "pinCheck")
    androidx.compose.material3.Icon(
        androidx.compose.ui.res.painterResource(R.drawable.ic_check), null,
        Modifier.size(18.dp).graphicsLayer { alpha = a; val s = 0.7f + 0.3f * a; scaleX = s; scaleY = s },
        tint = Qs.colors.label,
    )
}

@Composable
private fun LyricOffsetBadge(player: PlayerViewModel, trackKey: String) {
    val offsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val ms = offsets[trackKey] ?: 0L
    Text(
        formatLyricOffset(ms),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (ms != 0L) Qs.colors.accent else Qs.colors.secondaryLabel,
    )
}

private fun formatLyricOffset(ms: Long): String {
    val tenths = ms / 100L
    val sign = if (tenths > 0L) "+" else ""
    return String.format("%s%.1fs", sign, tenths / 10.0)
}

@Composable
private fun SyncedMarqueeText(
    text: String,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight,
    scrollPx: () -> Float,
    overflows: Boolean,
    gap: androidx.compose.ui.unit.Dp,
    onMeasureWidth: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrolling by rememberUpdatedState(scrollPx)
    val moved by remember { derivedStateOf { scrolling() > 1f } }
    Box(
        modifier
            .fillMaxWidth()
            .fadeHorizontalEdges(fadeLeft = overflows && moved, fadeRight = overflows)
            .clipToBounds(),
    ) {
        Row(
            Modifier
                .wrapContentWidth(unbounded = true, align = Alignment.Start)
                .graphicsLayer { translationX = -scrollPx() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text,
                color = color,
                fontSize = fontSize,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
                onTextLayout = { onMeasureWidth(it.size.width) },
            )
            if (overflows) {
                Spacer(Modifier.width(gap))
                Text(
                    text,
                    color = color,
                    fontSize = fontSize,
                    fontWeight = fontWeight,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun Modifier.fadeHorizontalEdges(
    fadeLeft: Boolean,
    fadeRight: Boolean,
    width: androidx.compose.ui.unit.Dp = 26.dp,
): Modifier {
    val leftStrength by animateFloatAsState(if (fadeLeft) 1f else 0f, tween(200), label = "leftFade")
    val rightStrength by animateFloatAsState(if (fadeRight) 1f else 0f, tween(240), label = "rightFade")
    if (leftStrength <= 0.01f && rightStrength <= 0.01f) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val w = size.width.coerceAtLeast(1f)
            val fadeW = width.toPx().coerceAtMost(w * 0.35f)
            val leftFrac = (fadeW / w).coerceIn(0.01f, 0.45f)
            val rightFrac = ((w - fadeW) / w).coerceIn(0.55f, 0.99f)
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 1f - leftStrength),
                    leftFrac to Color.Black,
                    rightFrac to Color.Black,
                    1f to Color.Black.copy(alpha = 1f - rightStrength),
                ),
                blendMode = BlendMode.DstIn,
            )
        }
}

internal fun formatTimerMinutes(m: Int): String = when {
    m < 60 -> UiText.Minutes(m)
    m % 60 == 0 -> UiText.Hours(m / 60)
    else -> UiText.Hours(m / 60) + " " + UiText.Minutes(m % 60)
}
