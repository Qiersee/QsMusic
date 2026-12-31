package app.qsmusic.feature.player

import app.qsmusic.core.model.supportsCache
import app.qsmusic.core.designsystem.component.qsCommit
import app.qsmusic.core.designsystem.theme.QsText as Text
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.State
import androidx.lifecycle.repeatOnLifecycle
import app.qsmusic.core.model.PlaybackState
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
import app.qsmusic.core.model.Source
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.PlayerAction
import app.qsmusic.core.model.PlayerBackground
import app.qsmusic.core.model.ArtworkShape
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
class NowPlayingController internal constructor(private val scope: CoroutineScope, restored: Boolean = false) {
    internal val progress = Animatable(if (restored) 1f else 0f)
    var shown by mutableStateOf(restored)
        private set

    /** Where the mini player capsule and its artwork are on screen: start and end of the morph. */
    var miniCapsule by mutableStateOf<Rect?>(null)
    var miniArt by mutableStateOf<Rect?>(null)

    internal var drag by mutableFloatStateOf(0f)
    internal var dragging by mutableStateOf(false)
    internal var closeFrom by mutableStateOf<Rect?>(null)
    internal var origin by mutableStateOf<Rect?>(null)
    internal var originArt by mutableStateOf<Rect?>(null)
    private var transition: Job? = null

    val coversApp: Boolean get() = shown && !dragging && closeFrom == null && progress.value >= 0.999f

    fun open() {
        transition?.cancel()
        if (!shown) { origin = miniCapsule; originArt = miniArt }
        shown = true; closeFrom = null; drag = 0f
        // Wait for the sheet's first frame, otherwise the opening frames get dropped.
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
    return androidx.compose.runtime.saveable.rememberSaveable(
        saver = androidx.compose.runtime.saveable.Saver<NowPlayingController, Boolean>(
            save = { it.shown }, restore = { NowPlayingController(scope, it) },
        ),
    ) { NowPlayingController(scope) }
}

/** App root: [content] is the whole app; it shrinks into a rounded card behind the open player. */
@Composable
fun NowPlayingHost(
    controller: NowPlayingController,
    onOpenArtist: (Artist) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenModels: () -> Unit = {},
    onSignInSource: ((app.qsmusic.core.model.Source) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val preload: PlayerViewModel = hiltViewModel()
    val preloadState = preload.state.collectAsStateWithLifecycle()
    val preloadCover by remember { derivedStateOf { preloadState.value.track?.coverUrl } }
    val albumScene = rememberAlbumScene(preloadCover)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val p = controller.progress.value.coerceIn(0f, 1f)
        val distance = controller.closeFrom?.top ?: if (controller.dragging) controller.drag else 0f
        val behind = (1f - distance / height * 1.4f).coerceIn(0f, 1f) * p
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
        if (controller.shown) NowPlayingSheet(controller, albumScene, onOpenArtist, onOpenAlbum, onOpenModels, onSignInSource)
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
    albumScene: ArtworkScene,
    onOpenArtist: (Artist) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenModels: () -> Unit,
    onSignInSource: ((app.qsmusic.core.model.Source) -> Unit)? = null,
    player: PlayerViewModel = hiltViewModel(),
) {
    val playback = player.state.collectAsStateWithLifecycle()
    val p by remember(playback) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            playback.value.copy(positionMs = 0L, sampledAt = 0L)
        }
    }
    val likedIds by player.liked.collectAsStateWithLifecycle()
    val audioDetails by app.qsmusic.core.data.player.PlaybackDetails.format.collectAsStateWithLifecycle()
    val sleepTimer by player.sleepTimer.collectAsStateWithLifecycle()
    val moreAnchor = rememberMorphAnchor()
    val starAnchor = rememberMorphAnchor()
    val toolsAnchor = rememberMorphAnchor()
    val trackActions = app.qsmusic.core.designsystem.component.LocalTrackActions.current
    val sheetHost = app.qsmusic.core.designsystem.component.LocalSheet.current
    val context = LocalContext.current
    val message by player.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { event ->
            app.qsmusic.core.model.PhoneNotices.show(event.text, event.kind)
            player.consumeMessage()
        }
    }
    val settings by player.settings.collectAsStateWithLifecycle()
    val hostView = androidx.compose.ui.platform.LocalView.current
    if (settings.keepScreenOn) {
        androidx.compose.runtime.DisposableEffect(hostView) {
            val original = hostView.keepScreenOn
            hostView.keepScreenOn = true
            onDispose { hostView.keepScreenOn = original }
        }
    }
    val style = settings.personalization.player
    val lyricProviders by player.lyricProviders.collectAsStateWithLifecycle()
    val alignmentVersion by player.alignment.version.collectAsStateWithLifecycle()
    val modelState by player.alignment.models.status.collectAsStateWithLifecycle()
    val customLyricsVersion by player.customLyricsVersion.collectAsStateWithLifecycle()
    var showToolsSheet by remember { mutableStateOf(false) }
    var toolsPage by remember { mutableStateOf(ToolPage.Main) }
    fun openTools(page: ToolPage) {
        toolsPage = page
        showToolsSheet = true
    }
    var enriched by remember(p.track) { mutableStateOf<Track?>(null) }
    LaunchedEffect(p.track) { p.track?.let { enriched = player.catalogTrack(it) } }
    val track = enriched ?: p.track
    val currentLyricProvider = track?.let { lyricProviders[it.key] } ?: app.qsmusic.core.data.lyrics.LyricsRepository.LyricProvider.Auto
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (settings.showLyricsByDefault) Mode.Lyrics else Mode.Art) }
    var lyricsPane by remember(track?.key, currentLyricProvider) {
        mutableStateOf(
            app.qsmusic.core.data.lyrics.LyricsPaneState(
                trackKey = track?.key,
                provider = currentLyricProvider,
                loading = track != null,
            )
        )
    }
    val lyrics = lyricsPane.lyrics
    val lyricAnchor = rememberMorphAnchor()
    val script = app.qsmusic.core.data.lyrics.lyricScript(
        androidx.compose.ui.platform.LocalConfiguration.current.locales[0], settings.lyricScriptTarget,
    )
    val converting = settings.convertLyricScript
    val displayLyrics = rememberLyricScript(lyrics, script.takeIf { converting }) {
        app.qsmusic.core.model.PhoneNotices.show(UiText.ActionFailed(), app.qsmusic.core.model.PhoneNotices.Kind.Error)
    }
    val translated = remember(lyrics) { lyrics?.hasTranslation() == true }
    val japanese = app.qsmusic.core.data.alignment.AlignmentModel.Japanese in modelState.installed
    val kanaAvailable = remember(lyrics, japanese) { lyrics.kanaAvailable(japanese) }
    androidx.compose.runtime.DisposableEffect(track?.key, currentLyricProvider, mode, translated, kanaAvailable, script, settings.showLyricOptions) {
        onDispose { lyricAnchor.invalidate() }
    }
    val showKana by player.alignment.showKana.collectAsStateWithLifecycle()
    val kanaEnabled = showKana && kanaAvailable
    var readings by remember(lyrics, kanaEnabled) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(lyrics, kanaEnabled) {
        if (kanaEnabled) lyrics?.let { readings = player.alignment.readings(it) }
    }
    var lyricsAttempt by remember(track?.key) { mutableIntStateOf(0) }
    LaunchedEffect(track?.key, track?.title, lyricsAttempt, currentLyricProvider, customLyricsVersion, alignmentVersion) {
        val t = track ?: return@LaunchedEffect
        val reqKey = t.key
        val reqProvider = currentLyricProvider
        lyricsPane = lyricsPane.copy(trackKey = reqKey, provider = reqProvider, loading = true, refreshError = null)
        val result = player.fetchLyricsWithResult(t)
        lyricsPane = app.qsmusic.core.data.lyrics.reduceLyricsResponse(lyricsPane, reqKey, reqProvider, result)
    }

    val noLyricLines = lyrics?.lines.isNullOrEmpty()
    val lyricsEmpty = lyricsPane.emptyReason != null && noLyricLines

    // 换歌时旧视频先淡出，再换成新视频，第一帧出来后再淡入；不瞬间切换、不闪黑。
    var motionTarget by remember { mutableStateOf<MotionArtworkRepository.MotionArt?>(null) }
    var motion by remember { mutableStateOf<MotionArtworkRepository.MotionArt?>(null) }
    var motionReady by remember { mutableStateOf(false) }
    val motionFade = remember { Animatable(0f) }
    val videoFadedIn by remember(motionFade) {
        derivedStateOf { motionFade.value == 1f }
    }
    LaunchedEffect(track?.album, track?.artists?.firstOrNull()?.name, settings.animatedArtwork) {
        val t = track
        motionTarget = if (t != null && settings.animatedArtwork) player.motionArtFor(t) else null
    }
    // One animation owner: a late first frame must not interrupt the previous cover's exit.
    LaunchedEffect(motionTarget, motionReady, motion) {
        if (motionTarget != motion) {
            if (motionReady && motionFade.value > 0f) motionFade.animateTo(0f, tween(320, easing = FastOutSlowInEasing))
            motionFade.snapTo(0f)
            motionReady = false
            motion = motionTarget
        } else if (motionReady && motion != null) {
            motionFade.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        } else {
            motionFade.snapTo(0f)
        }
    }

    val positionState = remember(player) { mutableLongStateOf(player.state.value.positionNow()) }
    val lyricMotion = rememberMotionEnabled()
    val followFrames = mode == Mode.Lyrics && lyricMotion && !settings.powerSaving && lyrics?.isWordSynced == true &&
        (settings.letterLyrics || settings.lyricSweep || settings.lyricEffects)
    val lyricClock = remember(track?.key) { LyricPlaybackClock() }
    val visualTime = remember(lyricClock) { mutableLongStateOf(player.state.value.positionNow()) }
    val seek = remember(lyricClock, player) {
        { target: Long ->
            lyricClock.seek(target, app.qsmusic.core.model.monotonicMs())
            visualTime.longValue = target
            positionState.longValue = target
            player.seekTo(target)
        }
    }
    PlaybackClock(playback, positionState, mode == Mode.Lyrics, followFrames, lyricClock, visualTime)
    val lyricOffsets by player.lyricOffsets.collectAsStateWithLifecycle()
    val deviceTiming by app.qsmusic.core.data.player.AudioOutputTiming.current.collectAsStateWithLifecycle()
    val lyricOffsetMs = (track?.let { lyricOffsets[it.key] } ?: 0L) + (deviceTiming?.offsetMs ?: 0L)
    val positionProvider = remember(positionState) { { positionState.longValue } }
    val preview = remember(track?.key) { mutableStateOf<Float?>(null) }
    val previewing by remember(preview) { derivedStateOf { preview.value != null } }
    val lyricPositionProvider = remember(visualTime, lyricOffsetMs, preview, p.durationMs) {
        {
            val time = preview.value?.let { (it * p.durationMs).toLong() } ?: visualTime.longValue
            (time + lyricOffsetMs).coerceAtLeast(0L)
        }
    }

    var goMenu by remember { mutableStateOf(false) }
    val overlayOpen = showToolsSheet || goMenu
    BackHandler(enabled = mode != Mode.Art && !overlayOpen) { mode = Mode.Art }
    BackHandler(enabled = goMenu) { goMenu = false }
    val windowSize = LocalWindowInfo.current.containerSize
    PredictiveBackHandler(enabled = mode == Mode.Art && !overlayOpen) { events ->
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

    val mRaw by animateFloatAsState(if (mode == Mode.Art) 0f else 1f, spring(dampingRatio = 0.94f, stiffness = 260f), label = "mode")
    val m = mRaw.coerceIn(0f, 1f)
    val inlineTimeline = remember(displayLyrics, settings.inlineLyric) {
        if (settings.inlineLyric) displayLyrics?.let(::InlineTimeline) else null
    }
    val inlineText = remember(inlineTimeline, lyricPositionProvider) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            inlineTimeline?.at(lyricPositionProvider()).orEmpty()
        }
    }
    // A new line changes the leaf text. Only an occupied/empty change affects the cover geometry.
    val inlineOn by remember(inlineText) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { inlineText.value.isNotBlank() }
    }
    val trackBlur = style.trackBlur && lyricMotion && !settings.powerSaving

    val swipe = remember(p.track?.key, p.index, mode) { PlayerSwipe(scope) }
    androidx.compose.runtime.DisposableEffect(swipe) { onDispose { swipe.cancel() } }
    val swipeOrigin = p
    val swipeGesture = if (overlayOpen || track == null || previewing || p.queue.size < 2) Modifier else
        swipe.gesture(p, lyricMotion && !settings.powerSaving) { dir ->
            val latest = player.state.value
            if (latest.index == swipeOrigin.index && latest.track?.key == swipeOrigin.track?.key &&
                latest.neighbor(dir)?.key == swipeOrigin.neighbor(dir)?.key && latest.neighbor(dir) != null) {
                haptic.qsCommit()
                if (dir < 0) player.next() else player.previous()
            }
        }
    fun stepTrack(dir: Int) {
        haptic.qsCommit()
        val expected = swipeOrigin.neighbor(dir)
        if (expected == null || !lyricMotion || settings.powerSaving) {
            if (dir < 0) player.next() else player.previous()
            return
        }
        swipe.step(dir, true) {
            val latest = player.state.value
            if (latest.index == swipeOrigin.index && latest.track?.key == swipeOrigin.track?.key &&
                latest.neighbor(dir)?.key == expected.key) {
                if (dir < 0) player.next() else player.previous()
            }
        }
    }
    val pausedShrink by animateFloatAsState(if (!style.shrink || p.transportPlaying) 1f else .76f, if (lyricMotion) spring(dampingRatio = .84f, stiffness = 235f) else androidx.compose.animation.core.snap(), label = "shrink")
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val split = window.width >= with(density) { 480.dp.roundToPx() } &&
        (window.width > window.height || settings.splitPlayer && window.width >= with(density) { 700.dp.roundToPx() })

    val inlineMotion = lyricMotion && !settings.powerSaving && !previewing &&
        !app.qsmusic.core.designsystem.component.rememberReducedMotion()
    val canScatter = inlineMotion && settings.inlineLyricDust && settings.inlineLyric && mode == Mode.Art && !split
    val dust = remember(track?.key, canScatter) { Animatable(if (inlineOn) 0f else 1f) }
    LaunchedEffect(inlineOn, dust) {
        if (inlineOn) dust.snapTo(0f)
        else if (canScatter && dust.value < 1f) dust.animateTo(1f,
            tween(InlineExitMs, easing = androidx.compose.animation.core.LinearEasing))
    }
    val scattering by remember(dust) { derivedStateOf { dust.value < 1f } }
    val inlineSlot by animateFloatAsState(
        if (inlineOn || (canScatter && scattering)) 1f else 0f,
        if (inlineMotion) tween(610, easing = androidx.compose.animation.core.CubicBezierEasing(.33f, 0f, .22f, 1f))
        else androidx.compose.animation.core.snap(), label = "inlineSlot",
    )

    // Split and enlarged layouts retain their own measurements.
    val originalSpacing = !split && density.fontScale <= 1f
    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    // Drag down to dismiss. In lyrics / queue mode only the header drags; when tools/lyrics sheets are open, let them handle gestures.
    var lastTouch by remember { mutableLongStateOf(0L) }
    var controlsHidden by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val lyricMenuOpen = lyricAnchor.isShowing
    val hideWhenPaused = style.hidePausedLyricControls && track != null && !p.isBuffering && p.failure == null
    // A track change and the temporary pause while buffering are not user interaction.
    val showChrome = mode != Mode.Lyrics || split || overlayOpen || previewing || lyricMenuOpen
    LaunchedEffect(showChrome, lastTouch) { if (showChrome || lastTouch != 0L) controlsHidden = false }
    LaunchedEffect(showChrome, lastTouch, p.isPlaying, hideWhenPaused, p.isBuffering, p.failure, track?.key) {
        if (showChrome) return@LaunchedEffect
        if (p.failure != null) {
            controlsHidden = false
        } else if (p.isPlaying || hideWhenPaused) {
            delay(5000L)
            controlsHidden = true
        } else if (!style.hidePausedLyricControls && !p.isBuffering) {
            // Give a transient stopped state during handoff time to resolve.
            delay(500L)
            controlsHidden = false
        }
    }
    val controlsAlpha by animateFloatAsState(if (controlsHidden) 0f else 1f,
        tween(if (controlsHidden) 460 else 180), label = "lyricsControls")

    val dismissDrag = Modifier.pointerInput(mode, overlayOpen) {
        if (overlayOpen) return@pointerInput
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
                    haptic.qsCommit()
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
        val pad = with(density) { (if (split && maxWidth < 600.dp) 16 else 28).dp.toPx() }
        val nav = if (split) WindowInsets.navigationBars.union(WindowInsets.displayCutout) else WindowInsets.navigationBars
        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
        val leftInset = if (split) nav.getLeft(density, direction).toFloat() else 0f
        val rightInset = if (split) nav.getRight(density, direction).toFloat() else 0f
        val leftWidth = if (split) leftInset + (w - leftInset - rightInset) * .49f else w
        val bottomInset = if (split) nav.getBottom(density).toFloat() else 0f
        val usableHeight = with(density) { (h - statusTop - bottomInset).toDp() }
        val compact = split && (maxHeight < 420.dp || usableHeight < 360.dp)
        val tight = compact && (maxHeight < 362.dp || usableHeight < 310.dp)
        val transportHeight = when {
            !split -> (maxHeight - 560.dp).coerceIn(62.dp, 88.dp)
            tight -> (usableHeight - 148.dp).coerceIn(52.dp, 88.dp)
            else -> 88.dp
        }
        val buttonSpacing = when {
            tight -> 2.dp
            compact -> 12.dp
            split -> 18.dp
            else -> (4.dp + (maxHeight - 600.dp) * .12f).coerceIn(4.dp, 18.dp)
        }
        val prog = controller.progress.value.coerceIn(0f, 1f)
        val full = Rect(0f, 0f, w, h)
        val start = controller.closeFrom ?: if (controller.dragging) dragRect(full, controller.drag) else full
        val mini = controller.origin ?: Rect(16f, h * .86f, w - 16f, h * .86f + with(density) { 52.dp.toPx() })
        val sheet = lerpRect(mini, start, prog)
        val sheetRadius = when {
            controller.dragging || controller.closeFrom != null && prog >= .999f -> with(density) { 40.dp.toPx() }
            prog >= 0.999f -> 0f
            else -> lerpF(mini.height / 2f, with(density) { 40.dp.toPx() }, prog)
        }
        val miniTint = if (android.os.Build.VERSION.SDK_INT < 31) Qs.colors.background.copy(alpha = 0.92f) else Qs.colors.glassTint
        val motionInCover = split || style.compactCover || motion?.inCover == true || style.shape != ArtworkShape.Rounded ||
            style.background == PlayerBackground.Black || style.background == PlayerBackground.Accent
        // Keep the decoded frame during quick page toggles, but never prepare a new hidden video.
        val hidden = !motionInCover && m >= 1f
        var retainVideo by remember(motion, motionInCover) { mutableStateOf(!hidden) }
        LaunchedEffect(hidden, motion, motionInCover) {
            // Allow a quick reversal, then give the decoder back to the system.
            if (hidden) delay(1000)
            retainVideo = !hidden
        }
        val videoFactor = smooth01((prog - 0.8f) / 0.2f)
        fun motionAlpha(): Float = if (motionInCover || !motionReady) 0f else motionFade.value * (1f - m) * videoFactor
        val videoBase = motion?.bgColor?.let { Color(it) } ?: Color.Black
        val coveredByVideo = videoCoversBackdrop(
            expanded = prog == 1f && !controller.dragging && controller.closeFrom == null &&
                mode == Mode.Art && motion != null && motion == motionTarget,
            inCover = motionInCover,
            ready = motionReady,
            fadedIn = videoFadedIn,
            pageOffset = m,
            baseAlpha = videoBase.alpha,
        )
        val contentAlpha = ((prog - 0.55f) / 0.45f).coerceIn(0f, 1f)
        var controlsHeight by remember(constraints, density, bottomInset) { mutableIntStateOf(0) }
        var titleHeight by remember(constraints, density) { mutableIntStateOf(with(density) { 56.sp.roundToPx() }) }
        var artTitleHeight by remember(constraints, density) { mutableIntStateOf(titleHeight) }

        // Artwork: big (shrinks when paused) ↔ small top-left (lyrics / queue), morphed from the mini player.
        val reservedControls = controlsHeight.takeIf { it > 0 }?.toFloat() ?: with(density) {
            if (compact) 196.dp.toPx() + bottomInset else 290.dp.toPx()
        }
        val columns = if (split) splitPlayerLayout(
            h, statusTop, bottomInset, reservedControls, maxOf(titleHeight, artTitleHeight).toFloat(),
            compact, density.density,
        ) else null
        val titleLeft = columns?.titleLeft == true
        val artTopMin = columns?.contentTop ?: (statusTop + with(density) { 60.dp.toPx() })
        val artBottom = (columns?.artworkBottom ?: h) - if (titleLeft) 0f else pad
        val titleGap = with(density) { 26.dp.toPx() }
        val slot = with(density) { (InlineLyricHeight * inlineSlot + 14.dp).toPx() }
        val stackBottom = h - reservedControls - slot
        val availableSize = (if (split) min(leftWidth - leftInset - 2 * pad, artBottom - artTopMin)
            else min(w - pad * 2, stackBottom - artTitleHeight - titleGap - artTopMin))
            .coerceAtLeast(if (split) 0f else with(density) { 64.dp.toPx() })
        val bigSize = if (style.compactCover) availableSize * .76f else availableSize
        val artTop = if (split) (artBottom + artTopMin - bigSize) / 2 else
            max(artTopMin, stackBottom - artTitleHeight - titleGap - bigSize)
        val bigLeft = (leftWidth + leftInset - bigSize) / 2
        val bigRect = Rect(bigLeft, artTop, bigLeft + bigSize, artTop + bigSize)
        val shrunk = Rect(
            bigRect.center.x - bigSize * pausedShrink / 2, bigRect.center.y - bigSize * pausedShrink / 2,
            bigRect.center.x + bigSize * pausedShrink / 2, bigRect.center.y + bigSize * pausedShrink / 2,
        )
        val smallSize = with(density) { 62.dp.toPx() }
        val borrowedLyricSource = lyrics?.takeIf { it.lines.isNotEmpty() }?.source?.takeIf { it != track?.source }
        val sourceVisible = style.showLyricsSource && mode == Mode.Lyrics && borrowedLyricSource != null
        val headerSpace by animateFloatAsState(
            if (style.showPlayingFrom || (!compact && sourceVisible)) 68f else 38f,
            if (lyricMotion && !settings.powerSaving) tween(280) else androidx.compose.animation.core.snap(),
            label = "playerHeaderSpace",
        )
        val smallTop = statusTop + with(density) { headerSpace.dp.toPx() }
        val smallRect = if (split) Rect(bigRect.center.x, bigRect.center.y, bigRect.center.x, bigRect.center.y)
            else Rect(pad, smallTop, pad + smallSize, smallTop + smallSize)
        val splitTitle = columns?.titleTop ?: 0f
        val cardScale = if (controller.dragging || controller.closeFrom != null) (sheet.width / w).coerceIn(0.3f, 1f) else 1f
        val artInSheet = lerpRect(shrunk, smallRect, m.coerceIn(0f, 1f)).let { r ->
            Rect(sheet.left + r.left * cardScale, sheet.top + r.top * cardScale, sheet.left + r.right * cardScale, sheet.top + r.bottom * cardScale)
        }
        val artFrom = controller.originArt
            ?: Rect(mini.left + mini.height * .15f, mini.top + mini.height * .15f, mini.left + mini.height * .85f, mini.bottom - mini.height * .15f)
        val art = lerpRect(artFrom, artInSheet, prog)
        val radius = when (style.shape) {
            ArtworkShape.Rounded -> with(density) { lerpF(12f, 8f, m).dp.toPx() }
            ArtworkShape.Square -> 0f
            ArtworkShape.Soft -> artInSheet.width * .14f
            ArtworkShape.Circle -> artInSheet.width * .5f
        }
        val artRadius = lerpF(with(density) { 7.dp.toPx() }, radius, prog)

        val menuBackdrop = rememberLayerBackdrop()
        var captureMenuBackdrop by remember { mutableStateOf(false) }
        LaunchedEffect(overlayOpen) {
            if (overlayOpen) {
                captureMenuBackdrop = true
            } else if (captureMenuBackdrop) {
                delay(450L)
                captureMenuBackdrop = false
            }
        }
        Box(
            Modifier.fillMaxSize()
                .then(app.qsmusic.core.designsystem.component.rememberPanelReturnFocus(overlayOpen))
                .then(if (overlayOpen) Modifier.clearAndSetSemantics { } else Modifier)
                .then(if (captureMenuBackdrop) Modifier.layerBackdrop(menuBackdrop) else Modifier),
        ) {
        // —— the card ——
        Box(
            Modifier
                .offset { IntOffset(sheet.left.roundToInt(), sheet.top.roundToInt()) }
                .size(with(density) { sheet.width.toDp() }, with(density) { sheet.height.toDp() })
                .graphicsLayer { alpha = smooth01(prog / 0.32f) }
                .clip(RoundedCornerShape(with(density) { sheetRadius.toDp() }))
                .background(Color(0xFF1C1C1E))
                .pointerInput(settings.hideControlsOnLyricScroll, split, smallRect.bottom, noLyricLines) {
                    awaitEachGesture {
                        val initial = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        val down = awaitFirstDown(requireUnconsumed = false, pass = initial)
                        val revealOnly = mode == Mode.Lyrics && (controlsHidden || controlsAlpha < .98f) &&
                            (down.position.y >= size.height - controlsHeight || (!noLyricLines && !split && down.position.y >= smallRect.bottom))
                        // The lyric viewport covers the old transport area too. Do not wake
                        // controls on DOWN: let the list own the drag and its fling entirely.
                        val waitForTap = revealOnly && settings.hideControlsOnLyricScroll && !split
                        if (!waitForTap) lastTouch = android.os.SystemClock.uptimeMillis()
                        if (revealOnly) {
                            val slop = viewConfiguration.touchSlop
                            var tap = true
                            do {
                                val event = awaitPointerEvent(initial)
                                val change = event.changes.singleOrNull()
                                if (change == null || change.id != down.id ||
                                    (change.position - down.position).getDistance() > slop) tap = false
                                if (!waitForTap || tap) {
                                    // The first tap reveals the controls without seeking to a lyric.
                                    event.changes.forEach { if (!it.pressed) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                            if (waitForTap && tap) lastTouch = android.os.SystemClock.uptimeMillis()
                        }
                    }
                },
        ) {
            // Only sample the background while the lyric button is visible. Never sample the button itself.
            val lyricButtonAlpha by animateFloatAsState(
                if (settings.showLyricOptions && mode == Mode.Lyrics && !controlsHidden) 1f else 0f,
                tween(if (!lyricMotion) 0 else if (mode == Mode.Lyrics && controlsHidden) 460 else 180),
                label = "lyricOptions",
            )
            val showLyricOptions = track != null && controlsHeight > 0 && lyricButtonAlpha > .01f
            val lyricBackdrop = rememberLayerBackdrop()
            Box(Modifier.fillMaxSize().then(if (showLyricOptions) Modifier.layerBackdrop(lyricBackdrop) else Modifier)) {
                // Keep the shared scene loaded but dispose its blur and audio-reactive draw loop
                // while every pixel is covered. It is recreated before the first translucent frame.
                if (!coveredByVideo) when (style.background) {
                    PlayerBackground.Black -> Box(Modifier.fillMaxSize().background(Color.Black))
                    PlayerBackground.Accent -> Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(Color.Black, Qs.colors.accent, .52f), Color.Black))
                    ))
                    else -> AlbumBackdrop(
                        albumScene,
                        isPlaying = p.isPlaying,
                        animated = style.background == PlayerBackground.Flow,
                        modifier = Modifier
                            .wrapContentSize(Alignment.TopStart, unbounded = true)
                            .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                            .graphicsLayer {
                                val k = (sheet.width / w).coerceIn(0.3f, 1f)
                                scaleX = k; scaleY = k
                                transformOrigin = TransformOrigin(0f, 0f)
                            },
                    )
                }
                Box(Modifier.fillMaxSize().background(miniTint.copy(alpha = miniTint.alpha * (1f - smooth01(prog / 0.45f)))))
                val mo = motion
                if (mo != null && !motionInCover && (!hidden || retainVideo) && prog > 0.01f) {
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
                    val base = videoBase
                    Box(
                        Modifier
                            .wrapContentSize(Alignment.TopStart, unbounded = true)
                            .requiredSize(with(density) { w.toDp() }, with(density) { h.toDp() })
                            .graphicsLayer {
                                val k = (sheet.width / w).coerceIn(0.3f, 1f)
                                scaleX = k; scaleY = k
                                transformOrigin = TransformOrigin(0f, 0f)
                                alpha = motionAlpha()
                                clip = true
                            },
                    ) {
                        Box(Modifier.fillMaxSize().background(base))
                        if (url != null) key(url, mo) {
                            MotionArtworkVideo(
                                url,
                                active = p.isPlaying && m < 0.5f && prog > 0.98f,
                                onReadyChanged = { motionReady = it },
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
            }
            // Lay out at the final size while the card is still growing, so nothing reflows.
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
                // Keep the grip below the notification shade drag area, without moving the cover.
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = with(density) { statusTop.toDp() } + 18.dp)
                        .size(width = 54.dp, height = 3.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.38f))
                        .clickable { controller.close() },
                )
                var shownLyricSource by remember { mutableStateOf(borrowedLyricSource) }
                if (borrowedLyricSource != null) shownLyricSource = borrowedLyricSource
                val lyricSourceSplit by animateFloatAsState(
                    if (sourceVisible) 1f else 0f,
                    spring(dampingRatio = 0.86f, stiffness = 260f),
                    label = "lyricSourceSplit",
                )
                if (!compact) PlayingFrom(
                    p.context.takeIf { style.showPlayingFrom },
                    track?.source,
                    compactProgress = m,
                    lyricSource = shownLyricSource,
                    lyricSourceSplit = lyricSourceSplit,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .trackTransition(track?.key, trackBlur)
                        .fillMaxWidth()
                        .padding(top = with(density) { statusTop.toDp() } + 23.dp, start = 28.dp, end = 28.dp),
                )

                // Title: below the big artwork, or beside the small one.
                val titleY = if (split) splitTitle else lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m)
                val titleX = when {
                    titleLeft -> leftInset + pad
                    split -> leftWidth + pad
                    else -> lerpF(pad, smallRect.right + with(density) { 14.dp.toPx() }, m)
                }
                val titleEnd = if (titleLeft) leftWidth else w - rightInset
                if (!titleLeft || m < .3f) Row(
                    Modifier
                        .offset { IntOffset(titleX.roundToInt(), titleY.roundToInt()) }
                        .then(if (titleLeft) Modifier.graphicsLayer { alpha = 1f - m / .3f } else Modifier)
                        .width(with(density) { (titleEnd - titleX - pad).coerceAtLeast(1f).toDp() })
                        .onSizeChanged {
                            titleHeight = it.height
                            if (m < 0.05f && it.height > 0) artTitleHeight = it.height
                        },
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
                    val modeSettled = m < 0.01f || m > 0.99f
                    LaunchedEffect(track?.key, modeSettled, titleBoxW, titleTextW, artistTextW) {
                        if (!modeSettled) return@LaunchedEffect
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
                    Box(Modifier.weight(1f).then(swipeGesture).clip(RoundedCornerShape(8.dp))) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationX = swipe.shift * size.width }
                            .padding(end = 6.dp)
                            .onSizeChanged { titleBoxW = it.width }
                            .trackTransition(track?.key, trackBlur)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = track != null) { goMenu = true },
                    ) {
                        SyncedMarqueeText(
                            text = track?.title ?: UiText.NotPlaying(),
                            color = Color.White,
                            fontSize = lerpF(21f, 17f, m).sp,
                            fontWeight = FontWeight.SemiBold,
                            scrollPx = titleScroll.value,
                            overflows = titleOverflows,
                            gap = marqueeGap,
                            onMeasureWidth = { titleTextW = it },
                        )
                        SyncedMarqueeText(
                            text = track?.artistText.orEmpty(),
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = lerpF(20f, 16f, m).sp,
                            fontWeight = FontWeight.Normal,
                            scrollPx = artistScroll.value,
                            overflows = artistOverflows,
                            gap = marqueeGap,
                            onMeasureWidth = { artistTextW = it },
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    val direction by remember(swipe) { derivedStateOf {
                        when { swipe.shift < 0 -> -1; swipe.shift > 0 -> 1; else -> 0 }
                    } }
                    p.neighbor(direction)?.let { other ->
                        Column(Modifier.matchParentSize().graphicsLayer {
                            translationX = (swipe.shift - direction) * size.width
                        }.padding(end = 6.dp).clearAndSetSemantics { }) {
                            Text(other.title, color = Color.White, fontSize = lerpF(21f, 17f, m).sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            Text(other.artistText, Modifier.padding(top = 2.dp), color = Color.White.copy(.8f),
                                fontSize = lerpF(20f, 16f, m).sp, maxLines = 1, softWrap = false)
                        }
                    }
                    }
                    track?.let { t ->
                        StarButton(
                            liked = player.isLiked(t, likedIds),
                            modifier = starAnchor.modifier,
                            onLongClick = {
                                player.prepareLikeTargets(t)
                                starAnchor.open(
                                    player.likeSources.sortedBy { it != t.source }.map { src ->
                                        MorphMenuItem(src.label, keepOpen = true, trailing = { LikeStar(player, src) }) { player.toggleLikeOn(src) }
                                    },
                                    width = 220.dp,
                                    bare = true,
                                ) {
                                    androidx.compose.material3.Icon(
                                        androidx.compose.ui.res.painterResource(if (player.isLiked(t, likedIds)) R.drawable.ic_star else R.drawable.ic_star_outline),
                                        null, Modifier.size(23.dp), tint = Color.White,
                                    )
                                }
                            },
                        ) { player.toggleLike(t) }
                    }
                    val historyLabel = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.queue_history)
                    val emptyHistory = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.queue_history_empty)
                    val restoreFailed = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.queue_history_unavailable)
                    val otherPlatforms = androidx.compose.ui.res.stringResource(R.string.playlist_other_platforms)
                    GlassCircle(
                        R.drawable.ic_more,
                        UiText.More(),
                        32.dp,
                        inner = moreAnchor.modifier,
                    ) {
                        val t = track ?: return@GlassCircle
                        moreAnchor.open(
                            buildList {
                                app.qsmusic.core.designsystem.component.playlistDestinationMenu(
                                    t.source, player.playlistDestinations(), otherPlatforms,
                                ) { playlist -> player.addToPlaylist(playlist, t) }?.let { add(it) }
                                player.removablePlaylist(t)?.let { pl -> add(MorphMenuItem(UiText.RemoveFromPlaylist(), R.drawable.ic_trash, destructive = true) { player.removeFromPlaylist(pl, t) }) }
                                add(MorphMenuItem(UiText.PlayNext(), R.drawable.ic_play_next) { player.playNext(t) })
                                add(MorphMenuItem(UiText.AddToQueue(), R.drawable.ic_queue) { player.enqueue(t) })
                                val version = player.queueVersion.value
                                val history = player.previousQueues
                                add(
                                    MorphMenuItem(
                                        historyLabel,
                                        R.drawable.ic_history,
                                        enabled = history.isNotEmpty(),
                                        value = emptyHistory.takeIf { history.isEmpty() },
                                        disabledReason = emptyHistory.takeIf { history.isEmpty() },
                                        children = history.map { entry ->
                                            val title = entry.name.ifBlank { entry.song }
                                            val detail = listOf(UiText.SongCount(entry.count), entry.song.takeUnless { it == title })
                                                .filterNotNull().joinToString(" · ")
                                            MorphMenuItem(title, value = detail) {
                                                player.restoreQueue(entry.id, version, restoreFailed)
                                            }
                                        },
                                    ),
                                )
                                trackActions?.let { a -> if (a.canDownload(t)) add(MorphMenuItem(UiText.Download(), R.drawable.ic_download) { a.download(listOf(t)) }) }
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

                if (showInlineLyric(split, inlineSlot, m)) {
                    LiveInlineLyric(
                        textProvider = { inlineText.value },
                        instant = !inlineMotion,
                        dust = dust,
                        scatter = canScatter && scattering,
                        enabled = m < 0.5f,
                        onOpenLyrics = { mode = Mode.Lyrics },
                        modifier = Modifier
                            .offset { IntOffset(pad.roundToInt(), (bigRect.bottom + titleGap + artTitleHeight + 14.dp.toPx()).roundToInt()) }
                            .width(with(density) { (w - pad * 2).toDp() })
                            .height(InlineLyricHeight)
                            .graphicsLayer { alpha = inlineSlot * (1f - m * 2f).coerceIn(0f, 1f) },
                    )
                }

                // Middle: lyrics or queue (empty in artwork mode).
                var activePane by remember { mutableStateOf(if (mode == Mode.Queue) Mode.Queue else Mode.Lyrics) }
                if (mode != Mode.Art) activePane = mode
                val listTop = columns?.contentTop ?: smallRect.bottom + with(density) { (if (h < 690.dp.toPx()) 14 else 20).dp.toPx() }
                val listBottom = columns?.paneBottom ?: h
                val paneMotion = lyricMotion && !settings.powerSaving &&
                    !app.qsmusic.core.designsystem.component.rememberReducedMotion()
                if (m > 0.01f) {
                    Box(
                        Modifier
                            .offset { IntOffset(leftInset.roundToInt(), listTop.roundToInt()) }
                            .width(with(density) { (leftWidth - leftInset).toDp() })
                            .height(with(density) { (listBottom - listTop).coerceAtLeast(0f).toDp() })
                            .graphicsLayer { alpha = ((m - 0.3f) / 0.7f).coerceIn(0f, 1f) },
                    ) {
                        AnimatedContent(
                            targetState = activePane,
                            modifier = Modifier.fillMaxSize().clipToBounds(),
                            transitionSpec = {
                                if (paneMotion) {
                                    (fadeIn(tween(260, delayMillis = 105)) togetherWith
                                        fadeOut(tween(150))) using null
                                } else fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            },
                            label = "pane",
                        ) { pane ->
                            val softness by transition.animateFloat(
                                transitionSpec = { tween(if (!paneMotion) 0 else if (targetState == EnterExitState.Visible) 365 else 150) },
                                label = "paneSoftness",
                            ) { if (it == EnterExitState.Visible) 0f else 1f }
                            Box(Modifier.fillMaxSize()
                                .then(if (pane == Mode.Queue && !split) Modifier.padding(bottom = with(density) {
                                    reservedControls.toDp()
                                }) else Modifier)
                                .graphicsLayer {
                                    val amount = if (paneMotion) softness else 0f
                                    translationX = (if (pane == Mode.Queue) 14f else -14f) * 1.dp.toPx() * amount
                                    val blur = amount * 4.dp.toPx()
                                    renderEffect = if (blur > .2f) BlurEffect(blur, blur, TileMode.Decal) else null
                                }) {
                                when (pane) {
                                    Mode.Lyrics -> androidx.compose.runtime.CompositionLocalProvider(
                                        app.qsmusic.core.designsystem.theme.LocalFontScope provides "lyrics",
                                        LocalDensity provides if (lyrics?.lines.isNullOrEmpty()) density
                                            else LyricDensity(density, style.lyricSize / 100f),
                                    ) {
                                        AppleLyrics(
                                            lineGap = style.lyricGapDp(settings.personalization.display.size) / 2f,
                                            letterLyrics = settings.letterLyrics,
                                            effects = settings.lyricEffects,
                                            motionAllowed = lyricMotion,
                                            sweep = settings.lyricSweep,
                                            rebound = settings.lyricRebound,
                                            powerSaving = settings.powerSaving,
                                            lyrics = displayLyrics,
                                            positionProvider = lyricPositionProvider,
                                            scrubbing = previewing,
                                            readings = readings,
                                            showTranslation = settings.showTranslation,
                                            // Keep recovery actions above the system bar and tappable when the transport fades.
                                            bottomInset = if (split) 26.dp else with(density) { reservedControls.toDp() } *
                                                (if (noLyricLines) 1f else controlsAlpha),
                                            alignment = settings.lyricAlignment,
                                            onRetry = { lyricsAttempt++ },
                                            onSeek = { seek((it - lyricOffsetMs).coerceAtLeast(0L)) },
                                            paneState = lyricsPane,
                                            emptyStart = with(density) { pad.toDp() },
                                            reserveOptions = !split && settings.showLyricOptions && track != null,
                                            onManualMatch = if (track != null) ({ openTools(ToolPage.Manual) }) else null,
                                        )
                                    }
                                    Mode.Queue -> AppleQueue(p, player, compact = compact, originalSpacing = originalSpacing)
                                    Mode.Art -> Box(Modifier)
                                }
                            }
                        }
                    }
                }

                if (showLyricOptions) {
                    val available = settings.showLyricOptions && mode == Mode.Lyrics && !controlsHidden && !overlayOpen &&
                        controlsAlpha >= .98f && lyricButtonAlpha >= .98f
                    LyricOptionsButton(
                        modifier = Modifier.align(Alignment.BottomEnd)
                            .windowInsetsPadding(nav.only(WindowInsetsSides.Right))
                            .padding(end = with(density) { pad.toDp() - 8.dp })
                            .offset { IntOffset(0, -controlsHeight) }
                            .graphicsLayer {
                                alpha = lyricButtonAlpha * m
                                translationY = size.height * (1f - controlsAlpha)
                            }
                            .then(if (available) Modifier else Modifier.clearAndSetSemantics { }),
                        backdrop = lyricBackdrop, anchor = lyricAnchor, enabled = available, hasLyrics = !lyrics?.lines.isNullOrEmpty(),
                        script = script, converting = converting, hasTranslation = translated,
                        showTranslation = settings.showTranslation,
                        motion = lyricMotion, kanaChecked = showKana.takeIf { kanaAvailable },
                        toggleKana = { player.alignment.setKana(!showKana) },
                        openVocals = { openTools(ToolPage.Vocal) },
                        toggleScript = player::toggleLyricConversion,
                        toggleTranslation = { player.setTranslationVisible(!settings.showTranslation) },
                    )
                }

                // Bottom controls: progress + quality badge, transport, volume, lyrics / tools / queue.
                Column(
                    Modifier
                        .align(if (split) Alignment.BottomEnd else Alignment.BottomCenter)
                        .width(with(density) { (if (split) w - leftWidth else w).toDp() })
                        .onSizeChanged { controlsHeight = it.height }
                        .graphicsLayer {
                            alpha = controlsAlpha * if (style.dimPlayerControls) .84f else 1f
                            translationY = size.height * (1f - controlsAlpha)
                        }
                        .then(if (controlsHidden) Modifier.clearAndSetSemantics { } else Modifier)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = true)
                                down.consume()
                                while (true) {
                                    val event = awaitPointerEvent()
                                    event.changes.forEach { it.consume() }
                                    if (event.changes.none { it.pressed }) break
                                }
                            }
                        }
                        .windowInsetsPadding(if (split) nav.only(WindowInsetsSides.Right + WindowInsetsSides.Bottom) else nav)
                        .padding(horizontal = with(density) { pad.toDp() })
                        .padding(bottom = if (tight) 2.dp else 10.dp),
                ) {
                    val activeFailure = p.failure?.takeIf {
                        it.scope == app.qsmusic.core.model.PlaybackFailureScope.CurrentTrack && it.trackKey == track?.key
                    }
                    if (activeFailure != null && !controlsHidden) {
                        val actionSpec = when (activeFailure.action) {
                            app.qsmusic.core.model.PlaybackRecoveryAction.ReloadCurrent -> app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                label = androidx.compose.ui.res.stringResource(R.string.recovery_retry),
                                onClick = { player.retryFailedCurrentTrack(activeFailure.operationId, activeFailure.trackKey) },
                                primary = true,
                            )
                            app.qsmusic.core.model.PlaybackRecoveryAction.SignInSource -> onSignInSource?.let { signIn ->
                                app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                    label = androidx.compose.ui.res.stringResource(R.string.recovery_sign_in),
                                    onClick = {
                                        player.dismissFailure(activeFailure.operationId)
                                        signIn(activeFailure.source)
                                    },
                                    primary = true,
                                )
                            }
                            app.qsmusic.core.model.PlaybackRecoveryAction.SwitchSource -> track?.takeIf { player.otherSourcesOf(it.source).isNotEmpty() }?.let {
                                app.qsmusic.core.designsystem.component.RecoveryActionSpec(
                                    label = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.playback_switch_source),
                                    onClick = { openTools(ToolPage.Main) },
                                )
                            }
                            app.qsmusic.core.model.PlaybackRecoveryAction.None -> null
                        }
                        app.qsmusic.core.designsystem.component.RecoveryInlineBanner(
                            title = app.qsmusic.core.designsystem.component.localizedFailureTitle(activeFailure.detail.kind),
                            action = actionSpec,
                            diagnostics = listOf(activeFailure.detail),
                            onDismiss = { player.dismissFailure(activeFailure.operationId) },
                            onDark = true,
                            modifier = Modifier.padding(bottom = if (compact) 4.dp else 8.dp),
                        )
                    }
                    val duration = p.durationMs
                    val soloistQuality = if (track?.source == app.qsmusic.core.model.Source.Spotify) {
                        app.qsmusic.core.data.spotify.SoloistSettings.route.collectAsStateWithLifecycle().value
                            .outputFor(track.id)?.qualityName()
                    } else null
                    val actual = audioDetails?.takeIf { it.key == track?.key }
                    val auto = track?.source?.supportsCache == true && when {
                        settings.autoWifiQuality == settings.autoCellularQuality -> settings.autoWifiQuality
                        player.wifiNetwork.collectAsStateWithLifecycle(initialValue = null).value == true -> settings.autoWifiQuality
                        else -> settings.autoCellularQuality
                    }
                    val qualityLabel = if (auto) {
                        val rate = actual?.bitrate?.takeIf { it > 0 }?.let { "${(it.toLong() + 500) / 1000} kbps" }
                        val format = rate ?: actual?.codec?.takeIf { it.isNotBlank() }
                        if (format == null) UiText.Automatic() else UiText.Automatic() + "·" + format
                    } else soloistQuality ?: actual?.label?.takeIf { it.isNotBlank() } ?: UiText.DefaultQuality()
                    LivePlaybackScrubber(
                        originalSpacing = originalSpacing,
                        trackKey = track?.key,
                        durationMs = duration,
                        positionProvider = positionProvider,
                        visible = controlsAlpha > 0f,
                        preview = preview,
                        enabled = duration > 0,
                        qualityLabel = qualityLabel,
                        onCommit = { f -> seek((f * duration).toLong()) },
                        qualityModifier = qualityMenu(track, player, settings, qualityLabel, enabled = track != null),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = buttonSpacing).heightIn(max = transportHeight)
                            .graphicsLayer { alpha = if (style.dimPlayerControls) .96f else 1f },
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val transportMotion = lyricMotion && !settings.powerSaving && !app.qsmusic.core.designsystem.component.rememberReducedMotion()
                        TransportButton(R.drawable.ic_previous, UiText.PreviousSong(), 36.dp, motion = transportMotion, enabled = !p.singleTrackLocked(settings)) {
                            stepTrack(1)
                        }
                        TransportButton(
                            if (p.transportPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                            if (p.transportPlaying) UiText.Pause() else UiText.Play(),
                            46.dp,
                            motion = transportMotion,
                            swap = p.transportPlaying,
                            loading = p.loading && p.transportPlaying,
                        ) { player.togglePlayPause() }
                        TransportButton(R.drawable.ic_next, UiText.NextSong(), 36.dp, motion = transportMotion, enabled = !p.singleTrackLocked(settings)) {
                            stepTrack(-1)
                        }
                    }
                    if (style.volume && !compact) VolumeScrubber(enabled = true, originalSpacing = originalSpacing)
                    Row(
                        Modifier.fillMaxWidth().padding(top = buttonSpacing).padding(horizontal = if (compact) 12.dp else 26.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        style.actions.forEach { action ->
                            when (action) {
                                PlayerAction.Lyrics -> {
                                    val lyricsSelected = mode == Mode.Lyrics
                                    val lyricsDimmed = lyricsEmpty &&
                                        lyricsPane.emptyReason != app.qsmusic.core.data.lyrics.LyricsEmptyReason.Failed &&
                                        !lyricsSelected
                                    ToggleGlyph(
                                        icon = R.drawable.ic_lyrics,
                                        label = UiText.Lyrics(),
                                        selected = lyricsSelected,
                                        dimmed = lyricsDimmed,
                                        onLongClick = { if (track != null) openTools(ToolPage.Lyrics) },
                                    ) {
                                        if (mode == Mode.Lyrics) {
                                            mode = Mode.Art
                                        } else {
                                            mode = Mode.Lyrics
                                            if (lyricsPane.emptyReason == app.qsmusic.core.data.lyrics.LyricsEmptyReason.Failed) {
                                                lyricsAttempt++
                                            }
                                        }
                                    }
                                }
                                PlayerAction.Tools -> {
                                    ToggleGlyph(R.drawable.ic_tools, UiText.Tools(), selected = showToolsSheet, inner = toolsAnchor.modifier) {
                                        openTools(ToolPage.Main)
                                    }
                                }
                                PlayerAction.Queue -> {
                                    ToggleGlyph(R.drawable.ic_queue, UiText.Queue(), mode == Mode.Queue) {
                                        mode = if (mode == Mode.Queue) Mode.Art else Mode.Queue
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // —— the flying artwork, drawn above the card ——
        if (track != null) {
            Box(
                Modifier
                    .offset { IntOffset(art.left.roundToInt(), art.top.roundToInt()) }
                    .graphicsLayer { alpha = 1f - motionAlpha() }
                    .size(with(density) { art.width.coerceAtLeast(0f).toDp() }, with(density) { art.height.coerceAtLeast(0f).toDp() })
                    .shadow(
                        with(density) { lerpF(2f, 26f, prog * (1f - m) * (if (pausedShrink < 0.95f) 0.45f else 1f)).toDp() },
                        RoundedCornerShape(with(density) { artRadius.toDp() }),
                        clip = false,
                    )
                    .clip(RoundedCornerShape(with(density) { artRadius.toDp() }))
                    .then(swipeGesture)
                    .clickable(interactionSource = null, indication = null) { if (mode != Mode.Art) mode = Mode.Art },
            ) {
                val spin = style.shape == ArtworkShape.Circle && settings.animatedArtwork &&
                    motion == null && track.coverUrl != null
                val angle = remember(track.key) { mutableFloatStateOf(0f) }
                LaunchedEffect(spin, mode, p.isPlaying) {
                    if (!spin || mode != Mode.Art || !p.isPlaying) return@LaunchedEffect
                    var last = withFrameNanos { it }
                    while (true) {
                        val next = withFrameNanos { it }
                        angle.floatValue = (angle.floatValue + (next - last).coerceAtMost(100_000_000L) * 1.5e-8f) % 360f
                        last = next
                    }
                }
                PlayerCover(track, with(density) { bigSize.toDp() }, trackBlur, if (spin) Modifier.graphicsLayer {
                    rotationZ = angle.floatValue
                } else Modifier)
                val cm = motion
                if (cm != null && motionInCover) (cm.squareUrl ?: cm.tallUrl)?.let { u ->
                    key(u, cm) {
                        MotionArtworkVideo(
                            u,
                            active = p.isPlaying && m < 0.5f && prog > 0.98f,
                            onReadyChanged = { motionReady = it },
                            modifier = Modifier
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(with(density) { bigSize.toDp() })
                                .graphicsLayer {
                                    val k = if (bigSize > 0f) art.width / bigSize else 1f
                                    scaleX = k; scaleY = k
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    alpha = if (motionReady) motionFade.value * videoFactor else 0f
                                },
                        )
                    }
                }
            }
        }

        }

        if (track != null) {
            val menuBottom = sheet.top + if (split) splitTitle else lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m) + with(density) { 14.dp.toPx() }
            val menuTop = sheet.top + if (split) splitTitle + titleHeight else lerpF(bigRect.bottom + titleGap + titleHeight, smallRect.bottom, m) + with(density) { 10.dp.toPx() }
            GoToMenu(
                visible = goMenu && prog > 0.98f,
                backdrop = menuBackdrop,
                track = track,
                bottomPx = menuBottom,
                startPx = if (titleLeft) leftInset else if (split) leftWidth else 0f,
                topPx = menuTop,
                onDismiss = { goMenu = false },
                onAlbum = { id -> goMenu = false; controller.closeThen { onOpenAlbum(id) } },
                onArtist = { a -> goMenu = false; controller.closeThen { onOpenArtist(a) } },
            )
        }
        PlayerToolsSheet(
            visible = showToolsSheet && prog > 0.98f,
            initialPage = toolsPage,
            backdrop = menuBackdrop,
            track = track,
            lyrics = lyrics,
            settings = settings,
            sleepTimer = sleepTimer,
            currentLyricProvider = currentLyricProvider,
            player = player,
            onOpenModels = { showToolsSheet = false; controller.closeThen(onOpenModels) },
            onDismiss = { showToolsSheet = false },
        )
    }
}

@Composable
private fun PlaybackClock(
    playback: State<PlaybackState>,
    position: MutableLongState,
    lyrics: Boolean,
    followFrames: Boolean,
    clock: LyricPlaybackClock,
    visualTime: MutableLongState,
) {
    val sample = playback.value
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    fun tick(now: Long) {
        val state = playback.value
        val raw = state.positionNow(now.coerceAtLeast(state.sampledAt))
        val track = state.track
        val audible = if (state.isPlaying && track?.source == app.qsmusic.core.model.Source.Spotify)
            app.qsmusic.core.data.spotify.SoloistSettings.audible?.takeIf { it.valid(track.id, now) } else null
        val heard = (audible?.now(now) ?: raw).let { if (state.durationMs > 0) minOf(it, state.durationMs) else it }
        position.longValue = heard
        visualTime.longValue = clock.update(now, audible?.at ?: state.sampledAt,
            heard, state.isPlaying, state.durationMs, audible?.position ?: state.positionMs,
            speed = if (audible != null) 1f else state.playbackSpeed)
    }
    if (!sample.isPlaying) SideEffect { tick(app.qsmusic.core.model.monotonicMs()) }
    LaunchedEffect(owner, playback, clock, sample.isPlaying, lyrics, followFrames) {
        if (!sample.isPlaying) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            val stepMs = if (lyrics) 33L else 250L
            while (isActive) {
                if (followFrames) withFrameNanos { tick(it / 1_000_000L) }
                else {
                    tick(app.qsmusic.core.model.monotonicMs())
                    delay(stepMs)
                }
            }
        }
    }
}

@Composable
private fun LiveInlineLyric(
    dust: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    scatter: Boolean,
    textProvider: () -> String,
    instant: Boolean,
    enabled: Boolean,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = textProvider()
    var last by remember(dust) { mutableStateOf("") }
    if (text.isNotBlank()) SideEffect { last = text }
    if (text.isBlank()) {
        if (scatter && last.isNotBlank()) {
            var layout by remember(last) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            // Keep the same fixed-height text constraints as the settled AnimatedContent.
            InlineText(last, modifier.lyricDust(layout) { dust.value }, { layout = it }) { 0f }
        }
        return
    }
    InlineLyric(
        text = text,
        instant = instant,
        modifier = modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            enabled = enabled && text.isNotBlank(),
            onClick = onOpenLyrics,
        ),
    )
}

@Composable
private fun spokenDuration(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    return when {
        hours > 0 -> androidx.compose.ui.res.stringResource(
            app.qsmusic.feature.player.R.string.slider_time_hour_min_sec,
            hours,
            minutes,
            seconds,
        )
        minutes > 0 -> androidx.compose.ui.res.stringResource(
            app.qsmusic.feature.player.R.string.slider_time_min_sec,
            minutes,
            seconds,
        )
        else -> androidx.compose.ui.res.stringResource(
            app.qsmusic.feature.player.R.string.slider_time_sec,
            seconds,
        )
    }
}

@Composable
private fun PlaybackTimeRow(
    originalSpacing: Boolean,
    content: @Composable (Modifier, Modifier, Modifier) -> Unit,
) {
    val row = Modifier.fillMaxWidth().padding(top = 8.dp)
    if (originalSpacing) {
        Box(row, contentAlignment = Alignment.Center) {
            content(Modifier.align(Alignment.CenterStart), Modifier.fillMaxWidth(.62f), Modifier.align(Alignment.CenterEnd))
        }
    } else {
        Row(row, verticalAlignment = Alignment.CenterVertically) {
            content(Modifier, Modifier.weight(1f), Modifier)
        }
    }
}

@Composable
private fun LivePlaybackScrubber(
    originalSpacing: Boolean,
    trackKey: String?,
    durationMs: Long,
    positionProvider: () -> Long,
    visible: Boolean,
    enabled: Boolean,
    qualityLabel: String,
    onCommit: (Float) -> Unit,
    qualityModifier: Modifier,
    preview: androidx.compose.runtime.MutableState<Float?>,
) {
    // The time display and progress bar have no reason to recompose at lyric frame rate.
    val sample by remember(positionProvider) { derivedStateOf { positionProvider() / 100L * 100L } }
    val posNow = if (visible) sample.coerceIn(0L, durationMs.coerceAtLeast(0L)) else 0L
    val canSeek = enabled && durationMs > 0L
    val progressLabel = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.slider_playback_progress)
    val seekUnavailable = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.slider_seek_unavailable)
    val spokenState = if (canSeek) {
        androidx.compose.ui.res.stringResource(
            app.qsmusic.feature.player.R.string.slider_playback_state,
            spokenDuration(posNow),
            spokenDuration(durationMs),
        )
    } else {
        seekUnavailable
    }
    AppleScrubber(
        originalSpacing = originalSpacing,
        value = if (durationMs > 0) posNow.toFloat() / durationMs else 0f,
        onCommit = onCommit,
        preview = preview,
        enabled = canSeek,
        trackKey = trackKey,
        sliderModifier = app.qsmusic.core.designsystem.component.AdjustableSlider.modifier(
            label = progressLabel,
            value = posNow.toFloat(),
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            steps = ((durationMs / 5_000L).toInt() - 1).coerceAtLeast(0),
            stepSize = 5_000f,
            stateText = spokenState,
            enabled = canSeek,
            disabledReason = seekUnavailable,
            onSetValue = { targetMs ->
                if (durationMs > 0L) {
                    val frac = (targetMs.coerceIn(0f, durationMs.toFloat()) / durationMs.toFloat()).coerceIn(0f, 1f)
                    preview.value = frac
                    onCommit(frac)
                }
            },
            shape = RoundedCornerShape(10.dp),
            onDark = true,
        ),
    ) { f, active ->
        PlaybackTimeRow(originalSpacing) { start, center, end ->
            val pos = if (active || preview.value != null) (f * durationMs).toLong() else posNow
            val tint = Color.White.copy(alpha = if (active) 0.95f else 0.72f)
            Text(
                formatTime(pos),
                modifier = start,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
            )
            Box(
                center
                    .clip(RoundedCornerShape(50))
                    .then(if (enabled) qualityModifier else Modifier)
                    .padding(horizontal = if (originalSpacing) 4.dp else 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = qualityLabel,
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        fadeIn(tween(240, delayMillis = 100)) togetherWith fadeOut(tween(160)) using SizeTransform(clip = false)
                    },
                    label = "audioFormat",
                ) { text ->
                    val radius by transition.animateFloat(transitionSpec = { tween(300) }, label = "audioBlur") {
                        if (it == EnterExitState.Visible) 0f else 6f
                    }
                    Text(text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = .88f),
                        modifier = Modifier.graphicsLayer {
                            val px = radius.dp.toPx()
                            renderEffect = if (px > .1f) BlurEffect(px, px, TileMode.Decal) else null
                        })
                }
            }
            Text(
                "−" + formatTime((durationMs - pos).coerceAtLeast(0)),
                modifier = end,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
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
    startPx: Float,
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
    val bounds = LocalWindowInfo.current.containerSize
    val gap = with(density) { 18.dp.toPx() }
    val rightBar = WindowInsets.navigationBars.getRight(density, androidx.compose.ui.platform.LocalLayoutDirection.current)
    val left = (startPx + gap).coerceAtMost(bounds.width - rightBar - gap - with(density) { 250.dp.toPx() }).coerceAtLeast(0f)
    val top = (if (above) bottomPx - menuHeight else topPx)
        .coerceIn(gap, max(gap, bounds.height - menuHeight - gap))
    val albumId = track.albumId
    val artists = remember(track.key, track.artists, track.uploader) { track.clickableArtists }
    var pickingArtist by remember(visible, track.key) { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                .width(250.dp)
                .heightIn(max = with(density) { (bounds.height - gap * 2).coerceAtLeast(1f).toDp() })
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
                    backdrop = app.qsmusic.core.designsystem.component.rememberFrostedBackdrop(backdrop),
                    shape = { RoundedCornerShape(26.dp) },
                    effects = {
                        vibrancy()
                        blur(24.dp.toPx())
                    },
                    onDrawSurface = {
                        if (android.os.Build.VERSION.SDK_INT < 31) drawRect(Color(0xB8262629))
                        else drawRect(Color.White.copy(alpha = 0.16f))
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
                                val sub = if (a.id.startsWith(app.qsmusic.core.data.bilibili.BilibiliApi.UP_PREFIX)) "UP 主 · ${UiText.Bilibili()}" else track.source.label
                                GoToArtistRow(a.name, sub) { onArtist(a) }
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

internal fun showInlineLyric(split: Boolean, slot: Float, pageOffset: Float): Boolean =
    !split && slot > .01f && pageOffset < .5f

@Composable
private fun InlineLyric(text: String, instant: Boolean, modifier: Modifier = Modifier) {
    if (instant) {
        InlineText(text, modifier) { 0f }
        return
    }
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
        InlineText(line, Modifier) { blur }
    }
}

@Composable
private fun InlineText(line: String, modifier: Modifier, onLayout: ((androidx.compose.ui.text.TextLayoutResult) -> Unit)? = null, blur: () -> Float) {
    Text(
        line,
        scope = "lyrics",
        onTextLayout = onLayout,
        color = Color.White.copy(alpha = 0.68f),
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val r = blur().dp.toPx()
                renderEffect = if (r > 0.1f) BlurEffect(r, r, TileMode.Decal) else null
            },
    )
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
    val targets by player.likeTargets.collectAsStateWithLifecycle()
    val liked by player.liked.collectAsStateWithLifecycle()
    val t = targets[source]
    val reading by player.readingLikes.collectAsStateWithLifecycle()
    val known = source in targets && source !in reading
    val ready by animateFloatAsState(if (known) 1f else 0f, tween(260, easing = FastOutSlowInEasing), label = "likeStarReady")
    val on = known && t != null && player.isLiked(t, liked)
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
        color = if (ms != 0L) Qs.colors.action else Qs.colors.secondaryLabel,
    )
}

internal fun formatLyricOffset(ms: Long): String {
    val tenths = ms / 100L
    val sign = if (tenths > 0L) "+" else ""
    return String.format(java.util.Locale.getDefault(), "%s%.1fs", sign, tenths / 10.0)
}

@Composable
private fun SyncedMarqueeText(
    text: String,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight,
    scrollPx: Float,
    overflows: Boolean,
    gap: androidx.compose.ui.unit.Dp,
    onMeasureWidth: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .fadeHorizontalEdges(fadeLeft = overflows && scrollPx > 1f, fadeRight = overflows)
            .clipToBounds(),
    ) {
        Row(
            Modifier
                .wrapContentWidth(unbounded = true, align = Alignment.Start)
                .graphicsLayer { translationX = -scrollPx },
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
