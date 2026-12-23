package app.qsmusic.feature.player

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
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.runtime.collectAsState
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

/*
 * "正在播放"，参照 MelaChat 的 iOS 26 Apple Music 实现：
 * - 浮在整个 App 上的一张卡：点迷你胶囊，胶囊长成整屏，封面从胶囊飞到大图位置，后面的 App 缩成圆角卡片。
 *   向下拖动卡片跟手，松手按距离 / 速度决定收回还是弹回。
 * - 背景是封面放大、模糊、提高饱和度后缓慢漂移旋转的几层。
 * - 封面：播放时满尺寸，暂停时回弹缩小到 84%。
 * - 歌词：封面缩到左上角，大号粗体左对齐；其它句随距离变暗变模糊；手动滚动 3 秒后回到当前句；
 *   前奏 / 长间奏显示呼吸的三个点；播放中 5 秒不碰屏幕自动收起控件。
 * - 待播清单：随机 / 循环 / 清除，长按把手拖动排序。
 */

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

    /** 播放页完全展开、盖住整个 App（没在拖动）。首页的环境动画据此暂停。 */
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

    /** 先收起播放页，卡片快缩回迷你条时再跳转（视频里「前往专辑 / 艺人」的节奏）。 */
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
    content: @Composable () -> Unit,
) {
    val preload: PlayerViewModel = hiltViewModel()
    // 只取封面地址，播放进度每 0.5 秒刷新时不再让整个宿主重组。
    val preloadState = preload.state.collectAsStateWithLifecycle()
    val preloadCover by remember { derivedStateOf { preloadState.value.track?.coverUrl } }
    PreloadAlbumBackdrop(preloadCover)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val p = controller.progress.value.coerceIn(0f, 1f)
        val distance = controller.closeFrom?.top ?: if (controller.dragging) controller.drag else 0f
        val behind = (1f - distance / height * 1.4f).coerceIn(0f, 1f) * p
        // 播放页完全展开、没在拖动或收起时，卡片不透明且铺满全屏（圆角为 0），下面的界面完全看不见，
        // 但它带着 10dp 模糊每帧照画（菜单取样背景时还要再画一遍）。这时不画它；一开始拖动或收起就照常画。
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
        message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); player.consumeMessage() }
    }
    val settings by player.settings.collectAsStateWithLifecycle()
    app.qsmusic.core.designsystem.component.LightStatusBarIcons()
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
    var lyrics by remember(track?.key) { mutableStateOf<Lyrics?>(null) }
    val showKana by player.alignment.showKana.collectAsStateWithLifecycle()
    val kanaEnabled = showKana && app.qsmusic.core.data.alignment.AlignmentModel.Japanese in modelState.installed
    var readings by remember(lyrics, kanaEnabled) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(lyrics, kanaEnabled) {
        if (kanaEnabled) lyrics?.let { readings = player.alignment.readings(it) }
    }
    var lyricsAttempt by remember(track?.key) { mutableIntStateOf(0) }
    LaunchedEffect(track?.key, track?.title, lyricsAttempt, currentLyricProvider, customLyricsVersion, alignmentVersion) {
        val t = track ?: return@LaunchedEffect
        lyrics = null
        lyrics = player.lyricsFor(t)
    }
    // 没有歌词 = 已查完且为空。手动切换歌词源后即使无歌词也留在歌词页，方便用户点顶部继续切其他源。
    val noLyrics = lyrics?.lines?.isEmpty() == true
    var openLyricsWhenFound by remember(track?.key) { mutableStateOf(false) }
    LaunchedEffect(lyrics) {
        val l = lyrics ?: return@LaunchedEffect
        if (l.lines.isNotEmpty() && openLyricsWhenFound) { openLyricsWhenFound = false; mode = Mode.Lyrics }
        if (l.lines.isEmpty() && mode == Mode.Lyrics && currentLyricProvider == app.qsmusic.core.data.lyrics.LyricsRepository.LyricProvider.Auto) {
            mode = Mode.Art
        }
    }
    // Apple Music 动态封面（任何平台的歌都按艺人 + 专辑去 Apple 找）。
    // 换歌时旧视频先淡出，再换成新视频，第一帧出来后再淡入；不瞬间切换、不闪黑。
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

    // 播放进度独立状态容器，避免 NowPlayingSheet 整页每帧（60–120fps）重组；
    // 暂停时停止计时，歌词页约 30fps（33ms），封面/队列页 4Hz（250ms），仅由叶节点局部读取。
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

    BackHandler(enabled = mode != Mode.Art) { mode = Mode.Art }
    // 点歌名 / 艺人名弹出「前往专辑 · 前往艺人」（视频里的玻璃小菜单）。
    var goMenu by remember { mutableStateOf(false) }
    BackHandler(enabled = goMenu) { goMenu = false }
    // 预测性返回。封面模式下系统返回手势直接把播放页往下带（和下拉关闭同一套状态），
    // 松手收回迷你播放条；取消则弹回原位。
    val windowSize = LocalWindowInfo.current.containerSize
    val overlayOpen = showToolsSheet || goMenu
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
    // 封面模式歌名下的一栏歌词。纯音乐（网易云只给一句「纯音乐，请欣赏」）和没有歌词时不显示，这一栏收起。
    val inlineLines = lyrics?.lines?.takeIf { l -> l.isNotEmpty() && !l.all { it.text.isBlank() || "纯音乐" in it.text } }
    val inlineOn = settings.inlineLyric && inlineLines != null
    val inlineSlot by animateFloatAsState(if (inlineOn) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 300f), label = "inlineSlot")
    val pausedShrink by animateFloatAsState(if (!style.shrink || p.isPlaying || p.loading) 1f else 0.84f, spring(dampingRatio = 0.62f, stiffness = 220f), label = "shrink")
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val split = window.width >= with(density) { 480.dp.roundToPx() } &&
        (window.width > window.height || settings.splitPlayer && window.width >= with(density) { 700.dp.roundToPx() })

    val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
    // Drag down to dismiss. In lyrics / queue mode only the header drags; when tools/lyrics sheets are open, let them handle gestures.
    var lastTouch by remember { mutableLongStateOf(0L) }
    var controlsHidden by remember { mutableStateOf(false) }
    LaunchedEffect(mode, split, p.isPlaying, lastTouch, overlayOpen, previewing) {
        controlsHidden = false
        if (mode == Mode.Lyrics && !split && p.isPlaying && !overlayOpen && !previewing) {
            delay(5000L)
            controlsHidden = true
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
        val pad = with(density) { (if (split && maxWidth < 600.dp) 16 else 28).dp.toPx() }
        val nav = WindowInsets.navigationBars
        val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
        val leftInset = if (split) nav.getLeft(density, direction).toFloat() else 0f
        val rightInset = if (split) nav.getRight(density, direction).toFloat() else 0f
        val leftWidth = if (split) leftInset + (w - leftInset - rightInset) * .49f else w
        val compact = split && maxHeight < 420.dp
        val tight = compact && maxHeight < 362.dp
        val transportHeight = if (split) 88.dp else (maxHeight - 560.dp).coerceIn(62.dp, 88.dp)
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
        // 动态封面的可见度——封面模式、播放页完全展开、视频第一帧出来之后才显示。
        // Apple 的动态封面铺满上半屏（motionA）；TIDAL 的就是封面本身在动，放进封面卡片里（coverMotionA）。
        val motionInCover = split || style.compactCover || motion?.inCover == true || style.shape != ArtworkShape.Rounded ||
            style.background == PlayerBackground.Black || style.background == PlayerBackground.Accent
        val motionA = if (motionInCover) 0f else motionShown * (1f - m) * smooth01((prog - 0.8f) / 0.2f)
        val coverMotionA = if (motionInCover) motionShown * smooth01((prog - 0.8f) / 0.2f) else 0f
        val contentAlpha = ((prog - 0.55f) / 0.45f).coerceIn(0f, 1f)
        var controlsHeight by remember { mutableIntStateOf(0) }
        var titleHeight by remember { mutableIntStateOf(with(density) { 56.dp.toPx().roundToInt() }) }
        var artTitleHeight by remember { mutableIntStateOf(with(density) { 56.dp.toPx().roundToInt() }) }

        // Artwork: big (shrinks when paused) ↔ small top-left (lyrics / queue), morphed from the mini player.
        // 封面模式下歌名和进度条之间原来有一大块空位。现在整组「封面 + 歌名」贴着下方控件排：
        // 歌名下面只留一栏当前歌词（[InlineLyric]），没有歌词或在设置里关掉时这一栏收起，只剩一点间距；
        // 封面受屏幕宽度限制放不满时，多出来的空间放到封面上方。
        val artTopMin = statusTop + with(density) { 60.dp.toPx() }
        val reservedControls = controlsHeight.takeIf { it > 0 }?.toFloat() ?: with(density) { 290.dp.toPx() }
        val titleGap = with(density) { 26.dp.toPx() }
        val slot = with(density) { (InlineLyricHeight * inlineSlot + 14.dp).toPx() }
        val stackBottom = h - reservedControls - slot
        val availableSize = (if (split) min(leftWidth - leftInset - 2 * pad, h - artTopMin - pad)
            else min(w - pad * 2, stackBottom - artTitleHeight - titleGap - artTopMin))
            .coerceAtLeast(with(density) { 64.dp.toPx() })
        val bigSize = if (style.compactCover) availableSize * .76f else availableSize
        val artTop = if (split) (h + artTopMin - pad - bigSize) / 2 else
            max(artTopMin, stackBottom - artTitleHeight - titleGap - bigSize)
        val bigLeft = (leftWidth + leftInset - bigSize) / 2
        val bigRect = Rect(bigLeft, artTop, bigLeft + bigSize, artTop + bigSize)
        val shrunk = Rect(
            bigRect.center.x - bigSize * pausedShrink / 2, bigRect.center.y - bigSize * pausedShrink / 2,
            bigRect.center.x + bigSize * pausedShrink / 2, bigRect.center.y + bigSize * pausedShrink / 2,
        )
        val smallSize = with(density) { 62.dp.toPx() }
        val smallTop = statusTop + with(density) { 68.dp.toPx() }
        val smallRect = if (split) Rect(bigRect.center.x, bigRect.center.y, bigRect.center.x, bigRect.center.y)
            else Rect(pad, smallTop, pad + smallSize, smallTop + smallSize)
        val splitTitle = max(statusTop + with(density) { (if (compact) 10 else 56).dp.toPx() },
            (h - reservedControls - titleHeight) * 0.65f)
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

        // 仅在菜单或功能面板展开/退场期间采集全屏 backdrop，常规播放零离屏 GPU 拷贝。
        val menuBackdrop = rememberLayerBackdrop()
        var captureMenuBackdrop by remember { mutableStateOf(false) }
        LaunchedEffect(goMenu, showToolsSheet) {
            if (goMenu || showToolsSheet) {
                captureMenuBackdrop = true
            } else if (captureMenuBackdrop) {
                delay(450L)
                captureMenuBackdrop = false
            }
        }
        Box(Modifier.fillMaxSize().then(if (captureMenuBackdrop) Modifier.layerBackdrop(menuBackdrop) else Modifier)) {
        // —— the card ——
        Box(
            Modifier
                .offset { IntOffset(sheet.left.roundToInt(), sheet.top.roundToInt()) }
                .size(with(density) { sheet.width.toDp() }, with(density) { sheet.height.toDp() })
                // 卡片整体先是透明的（下面就是真的迷你播放条），随展开很快淡入；
                // 原来一开始就是一块实心深灰底，迷你条会先「变成灰块」再出现模糊封面。
                .graphicsLayer { alpha = smooth01(prog / 0.32f) }
                .clip(RoundedCornerShape(with(density) { sheetRadius.toDp() }))
                .background(Color(0xFF1C1C1E))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val initial = androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        val down = awaitFirstDown(requireUnconsumed = false, pass = initial)
                        val revealOnly = mode == Mode.Lyrics && (controlsHidden || controlsAlpha < .98f) &&
                            down.position.y >= size.height - controlsHeight
                        lastTouch = android.os.SystemClock.uptimeMillis()
                        if (revealOnly) {
                            // Keep vertical scrolling available, but never pass this tap to a lyric.
                            do {
                                val event = awaitPointerEvent(initial)
                                event.changes.forEach { if (!it.pressed) it.consume() }
                            } while (event.changes.any { it.pressed })
                        }
                    }
                },
        ) {
            // 背景始终按全屏尺寸渲染再按卡片宽度缩放，卡片只是一扇窗口。
            // 原来按卡片尺寸渲染，卡片小时 25dp 的模糊把封面糊成一块均匀的灰，长大后才显出颜色，看起来像灰底突然变成模糊。
            when (style.background) {
                PlayerBackground.Black -> Box(Modifier.fillMaxSize().background(Color.Black))
                PlayerBackground.Accent -> Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(Color.Black, Qs.colors.accent, .52f), Color.Black))
                ))
                else -> AlbumBackdrop(
                    track?.coverUrl,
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
            // 起点和迷你条同一层玻璃色，随展开褪掉，颜色不会跳。
            Box(Modifier.fillMaxSize().background(miniTint.copy(alpha = miniTint.alpha * (1f - smooth01(prog / 0.45f)))))
            // 动态封面——像 iOS 26 的 Apple Music，视频铺满播放页上半部，向下渐隐到视频底色，歌名和控件压在上面。
            val mo = motion
            if (mo != null && !motionInCover && prog > 0.01f) {
                // 视频高度只跟屏幕宽度走（3:4 竖版或 1:1），不再跟着歌词栏的展开 / 收起每帧改尺寸——
                // TextureView 每帧改大小时旧缓冲会在底边露出一条。底边整块用视频底色盖住，并裁掉视频本身的边界外内容。
                val url = mo.tallUrl ?: mo.squareUrl
                // Apple 竖版视频的主体大约在高度的 15%–67%（封面框在中间、四周延展的，或整幅画面、下方压着专辑名文字的）。
                // 视频按比例放大（最多 1.3 倍，左右裁掉），让主体正好填满「Playing From」下方到歌名上方 24dp 之间，
                // 主体不被顶部文字压住、离歌名不空一大段，封面也尽量大。上方用视频底色补齐，接缝渐变。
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
                    // 浅色视频（底色接近白）时，白字压在白底上看不见。照 Apple Music 的做法，
                    // 从歌名上方开始往下逐渐压暗成中性灰（歌名处约 26%，控件处约 38%），白色文字和按键始终看得清。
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
                // Grabber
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
                if (!compact) PlayingFrom(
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
                // 标题行左右边距与进度条严格同为 pad（28dp），右侧 GlassCircle 靠右对齐，左右视觉边距一致且不超出进度条。
                // 歌名与艺人名同步跑马灯——先滚完一轮的项在起点等待另一项滚完，双方都完成后至少停顿 3 秒再开始下一轮。
                val titleY = if (split) splitTitle else lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m)
                val titleX = if (split) leftWidth + pad else lerpF(pad, smallRect.right + with(density) { 14.dp.toPx() }, m)
                Row(
                    Modifier
                        .offset { IntOffset(titleX.roundToInt(), titleY.roundToInt()) }
                        .width(with(density) { (w - titleX - pad - rightInset).coerceAtLeast(1f).toDp() })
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
                    track?.let { t ->
                        StarButton(
                            liked = t.key in likedIds,
                            modifier = starAnchor.modifier,
                            onLongClick = {
                                // 长按列出所有能收藏的平台，每行右边一颗星（空心 = 未收藏，实心 = 已收藏），点了切换、菜单不收。
                                player.prepareLikeTargets(t)
                                starAnchor.open(
                                    player.likeSources.map { src ->
                                        MorphMenuItem(src.label, keepOpen = true, trailing = { LikeStar(player, src) }) { player.toggleLikeOn(src) }
                                    },
                                    width = 220.dp,
                                    bare = true,
                                ) {
                                    // 与 StarButton 里的图标同一张、同一尺寸，交接时不闪。
                                    androidx.compose.material3.Icon(
                                        androidx.compose.ui.res.painterResource(if (t.key in likedIds) R.drawable.ic_star else R.drawable.ic_star_outline),
                                        null, Modifier.size(23.dp), tint = Color.White,
                                    )
                                }
                            },
                        ) { player.toggleLike(t) }
                    }
                    val effectsLabel = androidx.compose.ui.res.stringResource(app.qsmusic.core.data.R.string.lyric_effects)
                    val sweepLabel = androidx.compose.ui.res.stringResource(app.qsmusic.core.data.R.string.lyric_sweep)
                    val reboundLabel = androidx.compose.ui.res.stringResource(app.qsmusic.core.data.R.string.lyric_rebound)
                    GlassCircle(R.drawable.ic_more, UiText.More(), 32.dp, inner = moreAnchor.modifier) {
                        val t = track ?: return@GlassCircle
                        moreAnchor.open(
                            buildList {
                                if (mode == Mode.Lyrics) {
                                    add(MorphMenuItem(effectsLabel, checked = settings.lyricEffects) {
                                        player.setLyricEffects(!settings.lyricEffects)
                                    })
                                    add(MorphMenuItem(sweepLabel, checked = settings.lyricSweep) {
                                        player.setLyricSweep(!settings.lyricSweep)
                                    })
                                    add(MorphMenuItem(reboundLabel, checked = settings.lyricRebound) {
                                        player.setLyricRebound(!settings.lyricRebound)
                                    })
                                }
                                val own = player.ownPlaylists(t.source)
                                if (own.isNotEmpty()) add(MorphMenuItem(UiText.AddToPlaylist(), R.drawable.ic_plus, children = own.take(12).map { pl -> MorphMenuItem(pl.name) { player.addToPlaylist(pl, t) } }))
                                player.removablePlaylist(t)?.let { pl -> add(MorphMenuItem(UiText.RemoveFromPlaylist(), R.drawable.ic_trash, destructive = true) { player.removeFromPlaylist(pl, t) }) }
                                add(MorphMenuItem(UiText.PlayNext(), R.drawable.ic_play_next) { player.playNext(t) })
                                add(MorphMenuItem(UiText.AddToQueue(), R.drawable.ic_queue) { player.enqueue(t) })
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

                if (!split && inlineSlot > 0.01f) {
                    // 单行歌词局部派生当前行文本，避免整页随播放进度重组。
                    val inlineText by remember(lyrics, inlineLines, lyricPositionProvider) {
                        derivedStateOf {
                            inlineLines?.let { l -> lyrics?.leadIndexAt(lyricPositionProvider())?.takeIf { it in l.indices }?.let { l[it].text } }.orEmpty()
                        }
                    }
                    LiveInlineLyric(
                        textProvider = { inlineText },
                        instant = previewing,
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
                // 记住最近一次非封面面板（activePane），从歌词切回封面时不再把 AnimatedContent 切到空 Box，
                // 高度也不突变，只随 m 平滑淡出，彻底解决歌词闪现到屏幕顶端的问题。
                var activePane by remember { mutableStateOf(if (mode == Mode.Queue) Mode.Queue else Mode.Lyrics) }
                if (mode != Mode.Art) activePane = mode
                val listTop = if (split) statusTop + with(density) { (if (compact) 22 else 58).dp.toPx() }
                    else smallRect.bottom + with(density) { (if (h < 690.dp.toPx()) 14 else 20).dp.toPx() }
                if (m > 0.01f) {
                    Box(
                        Modifier
                            .offset { IntOffset(leftInset.roundToInt(), listTop.roundToInt()) }
                            .width(with(density) { (leftWidth - leftInset).toDp() })
                            .height(with(density) { (h - listTop - (if (activePane == Mode.Lyrics || split) 0f else controlsHeight.toFloat())).coerceAtLeast(0f).toDp() })
                            .graphicsLayer { alpha = ((m - 0.3f) / 0.7f).coerceIn(0f, 1f) },
                    ) {
                        AnimatedContent(activePane, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) }, label = "pane") { pane ->
                            when (pane) {
                                Mode.Lyrics -> androidx.compose.runtime.CompositionLocalProvider(
                                    app.qsmusic.core.designsystem.theme.LocalFontScope provides "lyrics",
                                    LocalDensity provides androidx.compose.ui.unit.Density(
                                        density.density, density.fontScale * style.lyricSize / 100f,
                                    ),
                                ) {
                                    AppleLyrics(
                                        lineGap = style.lineGap,
                                        letterLyrics = settings.letterLyrics,
                                        effects = settings.lyricEffects,
                                        motionAllowed = lyricMotion,
                                        sweep = settings.lyricSweep,
                                        rebound = settings.lyricRebound,
                                        powerSaving = settings.powerSaving,
                                        lyrics = lyrics,
                                        positionProvider = lyricPositionProvider,
                                        scrubbing = previewing,
                                        readings = readings,
                                        showTranslation = settings.showTranslation,
                                        bottomInset = if (split) 26.dp else with(density) { controlsHeight.toDp() } * controlsAlpha,
                                        alignment = settings.lyricAlignment,
                                        onRetry = { lyricsAttempt++ },
                                        onSeek = { seek((it - lyricOffsetMs).coerceAtLeast(0L)) },
                                    )
                                }
                                Mode.Queue -> AppleQueue(p, player)
                                Mode.Art -> Box(Modifier)
                            }
                        }
                    }
                }

                // Bottom controls: progress + quality badge, transport, volume, lyrics / tools / queue.
                // 在歌词模式下，底部控制栏展开时拦截空白处触摸与滑动，防止穿透误触底下的歌词行。
                Column(
                    Modifier
                        .align(if (split) Alignment.BottomEnd else Alignment.BottomCenter)
                        .width(with(density) { (if (split) w - leftWidth else w).toDp() })
                        .onSizeChanged { controlsHeight = it.height }
                        .graphicsLayer {
                            alpha = controlsAlpha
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
                    val duration = p.durationMs
                    val soloistQuality = if (track?.source == app.qsmusic.core.model.Source.Spotify) {
                        app.qsmusic.core.data.spotify.SoloistSettings.route.collectAsStateWithLifecycle().value
                            .outputFor(track.id)?.qualityName()
                    } else null
                    val qualityLabel = soloistQuality ?: audioDetails?.takeIf { it.key == track?.key }?.label
                        ?.takeIf { it.isNotBlank() } ?: UiText.DefaultQuality()
                    LivePlaybackScrubber(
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
                        Modifier.fillMaxWidth().padding(vertical = buttonSpacing).heightIn(max = transportHeight),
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
                    if (style.volume && !compact) VolumeScrubber(enabled = true)
                    Row(
                        Modifier.fillMaxWidth().padding(top = buttonSpacing).padding(horizontal = if (compact) 12.dp else 26.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 长按底部歌词键弹出歌词源切换二级菜单（bare = true + 匹配 keyContent 无缝变形）。
                        style.actions.forEach { action ->
                            when (action) {
                                PlayerAction.Lyrics -> {
                                    val lyricsSelected = mode == Mode.Lyrics
                                    val lyricsDimmed = noLyrics && !lyricsSelected
                                    ToggleGlyph(
                                        icon = R.drawable.ic_lyrics,
                                        label = UiText.Lyrics(),
                                        selected = lyricsSelected,
                                        dimmed = lyricsDimmed,
                                        onLongClick = { if (track != null) openTools(ToolPage.Lyrics) },
                                    ) {
                                        if (noLyrics && mode != Mode.Lyrics) {
                                            openLyricsWhenFound = true
                                            lyricsAttempt++
                                        } else {
                                            mode = if (mode == Mode.Lyrics) Mode.Art else Mode.Lyrics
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
                    // 动态封面出来后，静态封面淡出（切到歌词页时再淡入并飞到左上角）。
                    .graphicsLayer { alpha = 1f - motionA }
                    .size(with(density) { art.width.coerceAtLeast(0f).toDp() }, with(density) { art.height.coerceAtLeast(0f).toDp() })
                    .shadow(
                        with(density) { lerpF(2f, 26f, prog * (1f - m) * (if (pausedShrink < 0.95f) 0.45f else 1f)).toDp() },
                        RoundedCornerShape(with(density) { artRadius.toDp() }),
                        clip = false,
                    )
                    .clip(RoundedCornerShape(with(density) { artRadius.toDp() }))
                    .clickable { if (mode != Mode.Art) mode = Mode.Art },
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
                Cover(track, with(density) { bigSize.toDp() }, if (spin) Modifier.graphicsLayer {
                    rotationZ = angle.floatValue
                } else Modifier)
                val cm = motion
                if (cm != null && motionInCover) (cm.squareUrl ?: cm.tallUrl)?.let { u ->
                    key(u) {
                        MotionArtworkVideo(
                            u,
                            active = p.isPlaying && m < 0.5f && prog > 0.98f,
                            onFirstFrame = { motionReady = true },
                            // 固定按大封面尺寸布局、只用缩放跟着卡片变大变小：TextureView 每帧改尺寸会在边上露出旧画面。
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

        // —— 「前往专辑 · 前往艺人」，盖在最上面 ——
        if (track != null) {
            val menuBottom = sheet.top + if (split) splitTitle else lerpF(bigRect.bottom + titleGap, smallRect.top + with(density) { 8.dp.toPx() }, m) + with(density) { 14.dp.toPx() }
            val menuTop = sheet.top + if (split) splitTitle + titleHeight else lerpF(bigRect.bottom + titleGap + titleHeight, smallRect.bottom, m) + with(density) { 10.dp.toPx() }
            GoToMenu(
                visible = goMenu && prog > 0.98f,
                backdrop = menuBackdrop,
                track = track,
                bottomPx = menuBottom,
                startPx = if (split) leftWidth else 0f,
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
        position.longValue = raw
        val track = state.track
        val audible = if (state.isPlaying && track?.source == app.qsmusic.core.model.Source.Spotify)
            app.qsmusic.core.data.spotify.SoloistSettings.audible?.takeIf { it.valid(track.id, now) } else null
        visualTime.longValue = clock.update(now, audible?.at ?: state.sampledAt,
            audible?.now(now) ?: raw, state.isPlaying, state.durationMs, audible?.position ?: state.positionMs)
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
    textProvider: () -> String,
    instant: Boolean,
    enabled: Boolean,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = textProvider()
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
private fun LivePlaybackScrubber(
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
    val posNow = if (visible) sample else 0L
    AppleScrubber(
        value = if (durationMs > 0) posNow.toFloat() / durationMs else 0f,
        onCommit = onCommit,
        preview = preview,
        enabled = enabled,
    ) { f, active ->
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            val pos = if (active || preview.value != null) (f * durationMs).toLong() else posNow
            val tint = Color.White.copy(alpha = if (active) 0.95f else 0.72f)
            Text(
                formatTime(pos),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            // 音质切换按键改为透明样式。
            Box(
                Modifier.fillMaxWidth(.62f)
                    .clip(RoundedCornerShape(50))
                    .then(if (enabled) qualityModifier else Modifier)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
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
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun SourcePill(track: Track) {
    // 音源用白色平台 logo，不再写名称。
    PlatformLogo(track.source, Modifier.padding(end = 10.dp), size = 22.dp, color = Color.White.copy(alpha = 0.9f))
}

internal fun formatTime(ms: Long): String {
    val total = ms / 1000
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * 点歌名弹出的小菜单：半透明的磨砂圆角卡，从歌名左上方弹簧放大出来；
 * 「前往专辑 / 专辑名」「前往艺人 / 艺人名」。点空白处或返回键收起。
 */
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
    // 上方放得下就从标题上方弹出（大封面模式，同视频）；歌词模式标题贴近顶部，改为从标题下方弹出。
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
                // 真正的背景模糊（Kyant backdrop 取播放页画面，模糊 + 提亮），再压一层白和一层黑，接近 iOS 的磨砂菜单。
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

/** 多艺人二级选择行（不带左侧麦克风图标，简洁排版）。 */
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

/**
 * 封面模式歌名下的一栏歌词：只显示正在唱的那一句，最多两行。
 * 换句时旧句往上淡出、新句从下方淡入，两句在过渡中都是模糊的，落定后才清晰。
 */
@Composable
private fun InlineLyric(text: String, instant: Boolean, modifier: Modifier = Modifier) {
    if (instant) {
        InlineText(text, modifier, 0f)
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
        InlineText(line, Modifier, blur)
    }
}

@Composable
private fun InlineText(line: String, modifier: Modifier, blur: Float) {
    Text(
        line,
        scope = "lyrics",
        color = Color.White.copy(alpha = 0.68f),
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val r = blur.dp.toPx()
                renderEffect = if (r > 0.1f) BlurEffect(r, r, TileMode.Decal) else null
            },
    )
}

/**
 * 下拉（或预测性返回）时卡片不只是平移，而是边跟手边收窄、变矮，
 * 已经在往迷你播放条的方向缩，松手后接着缩回去，不会先跳回全屏大小。
 */
internal fun dragRect(full: Rect, drag: Float): Rect {
    val f = (drag / full.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val inset = full.width * 0.07f * f
    return Rect(full.left + inset, full.top + drag, full.right - inset, full.bottom + drag - full.height * 0.05f * f)
}

private fun smooth01(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}


/** 长按星标菜单里每个平台行尾的星：找对应歌曲时半透明，空心 / 实心交叉淡化。 */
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
    // 读取中是描边流动的星，读完后交叉淡化成空心 / 实心星，不瞬间替换。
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

/** 固定音源菜单里的勾（多选，随设置实时变化、淡入淡出）。null = 「不固定」那一行。 */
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

/** 歌词偏移实时数值徽章（放在 keepOpen 二级菜单行尾，点 ±0.1s 时实时跳变）。 */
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

internal fun formatLyricOffset(ms: Long): String {
    val tenths = ms / 100L
    val sign = if (tenths > 0L) "+" else ""
    return String.format("%s%.1fs", sign, tenths / 10.0)
}

/**
 * 可同步协调的跑马灯单行文本——支持双份无缝首尾衔接与左右羽化渐隐。
 */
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

/**
 * 超长歌名/艺人滚动时在右端（以及滚动中的左端）做平滑羽化渐隐，不再硬截断。
 */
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

/** 睡眠定时的时长文字：90 → 1 小时 30 分钟。 */
internal fun formatTimerMinutes(m: Int): String = when {
    m < 60 -> UiText.Minutes(m)
    m % 60 == 0 -> UiText.Hours(m / 60)
    else -> UiText.Hours(m / 60) + " " + UiText.Minutes(m % 60)
}
