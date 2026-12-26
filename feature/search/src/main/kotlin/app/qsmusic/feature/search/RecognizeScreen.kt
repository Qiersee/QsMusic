package app.qsmusic.feature.search

import app.qsmusic.core.designsystem.component.openPermissionSettings
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.qsmusic.core.data.recognize.CaptureSource
import app.qsmusic.core.data.recognize.RecognizedSong
import app.qsmusic.core.designsystem.R
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.qsmusic.core.designsystem.component.PhoneContentLayout
import app.qsmusic.core.designsystem.component.RecoveryActionButton
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

@Composable
fun RecognizeScreen(contentPadding: PaddingValues, onBack: () -> Unit, vm: RecognizeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pencil = rememberPencilBoilFrame()
    var pendingSource by rememberSaveable { mutableStateOf<CaptureSource?>(null) }
    val activity = LocalActivity.current
    val mic = Manifest.permission.RECORD_AUDIO
    val prefs = remember(context) { context.getSharedPreferences("recognition_permissions", 0) }
    var denied by remember { mutableStateOf(prefs.getBoolean("denied", false)) }
    fun hasMic() = ContextCompat.checkSelfPermission(context, mic) == PackageManager.PERMISSION_GRANTED
    fun requiresSettings() = activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(activity, mic)
    var openSettings by remember { mutableStateOf(denied && requiresSettings()) }
    fun rememberDenial(value: Boolean) {
        openSettings = value && requiresSettings()
        denied = value
        prefs.edit().putBoolean("denied", value).apply()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hasMic()) {
            if (denied) rememberDenial(false)
            vm.permissionRestored()
        } else {
            openSettings = denied && requiresSettings()
        }
    }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) vm.start(CaptureSource.System, r.data)
        else vm.screenSharingDeclined()
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val source = pendingSource
        pendingSource = null
        rememberDenial(!granted)
        if (!granted) return@rememberLauncherForActivityResult vm.permissionDenied()
        vm.permissionRestored()
        if (source == null) return@rememberLauncherForActivityResult
        if (source == CaptureSource.System) projectionLauncher.launch(vm.screenCaptureIntent()) else vm.start(source, null)
    }
    fun begin(automatic: Boolean = false) {
        val source = state.source
        when {
            !hasMic() && automatic && denied -> vm.permissionDenied()
            !hasMic() && openSettings -> {
                context.openPermissionSettings()
            }
            !hasMic() -> { pendingSource = source; micLauncher.launch(mic) }
            source == CaptureSource.System -> projectionLauncher.launch(vm.screenCaptureIntent())
            else -> vm.start(source, null)
        }
    }

    GlassPage(onBack = { vm.stop(); onBack() }, contentPadding = contentPadding, edgeFade = { 0f }) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hasResults = state.results.isNotEmpty() && !state.needsPermission && !state.needsSharing
            val listening = state.phase == RecognizePhase.Listening
            val available = maxHeight - inner.calculateTopPadding() - inner.calculateBottomPadding()
            val target = PhoneContentLayout.recognitionSize(maxWidth.value.toInt(), available.value.toInt(), hasResults).dp
            val sketchSize by animateDpAsState(target, spring(0.82f, 260f), label = "recSketchSize")
            val slack = if (hasResults) 0.dp else (available - target - 162.dp).coerceAtLeast(0.dp) * 0.45f
            val centerY = inner.calculateTopPadding() + 56.dp + target / 2 + slack
            val buttonCenter by animateDpAsState(centerY, spring(0.82f, 260f), label = "recSketchY")

            PencilSourceSwitch(
                source = state.source,
                enabled = !listening,
                pencil = pencil,
                onChange = vm::setSource,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = inner.calculateTopPadding() + 4.dp),
            )

            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, (buttonCenter - sketchSize / 2).roundToPx()) },
                contentAlignment = Alignment.Center,
            ) {
                PencilListenButton(
                    size = sketchSize,
                    listening = listening,
                    level = state.level,
                    pencil = pencil,
                    onClick = { if (listening) vm.stop() else begin() },
                )
            }

            val statusTop = buttonCenter + sketchSize / 2 + 10.dp
            AnimatedVisibility(
                visible = !hasResults,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.TopCenter).offset { IntOffset(0, statusTop.roundToPx()) },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PencilStatusLine(state, pencil)
                    if (state.needsPermission || state.needsSharing) {
                        RecoveryActionButton(
                            label = if (state.needsPermission && openSettings) stringResource(R.string.recovery_open_settings) else UiText.Retry(),
                            onClick = { begin() },
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            if (hasResults) {
                val listTop = buttonCenter + sketchSize / 2 + 12.dp
                LazyColumn(
                    Modifier.fillMaxSize().padding(top = listTop),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = inner.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(state.results, key = { _, s -> s.title + "|" + s.artistText }) { index, song ->
                        PencilResultCard(
                            song = song,
                            index = index,
                            pencil = pencil,
                            resolving = state.resolvingKey == song.title + "|" + song.artistText,
                            onClick = { vm.play(song) },
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { vm.autoStartIfIdle { begin(automatic = true) } }
    LaunchedEffect(state.message) {
        state.message?.let { app.qsmusic.core.model.PhoneNotices.show(it, app.qsmusic.core.model.PhoneNotices.Kind.Search); vm.messageShown() }
    }
}

@Composable
private fun rememberPencilBoilFrame(): IntState {
    val owner = LocalLifecycleOwner.current
    val frame = remember { mutableIntStateOf(0) }
    LaunchedEffect(owner) {
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                delay(220L)
                frame.intValue = (frame.intValue + 1) % 5
            }
        }
    }
    return frame
}

private data class PencilMark(val path: Path, val width: Float, val alpha: Float, val accent: Boolean = false)

private fun buildDiscSketch(seed: Int): List<PencilMark> = buildList {
    val rng = Random(seed)
    fun shake() = rng.nextFloat() - 0.5f
    fun stroke(width: Float, alpha: Float, accent: Boolean = false, steps: Int = 14, point: (Float) -> Offset) {
        val path = Path()
        for (i in 0..steps) {
            val p = point(i.toFloat() / steps) + Offset(shake(), shake()) * 1.35f
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        add(PencilMark(path, width * (0.90f + rng.nextFloat() * 0.20f), alpha, accent))
    }
    fun arc(cx: Float, cy: Float, radius: Float, start: Float, end: Float, width: Float, alpha: Float, accent: Boolean = false) {
        val steps = max(12, ((end - start) * radius / 4.2f).toInt())
        stroke(width, alpha, accent, steps) {
            val a = start + it * (end - start)
            Offset(cx + radius * cos(a), cy + radius * sin(a))
        }
    }

    val cx = 120f
    val cy = 120f
    repeat(3) { n ->
        arc(cx, cy, 62f + n * 1.0f, -0.7f + n * 0.9f, 5.75f + n * 0.9f, if (n == 0) 2.2f else 1.0f, 0.88f)
    }
    repeat(14) { i ->
        val r = 29f + i * 2.15f
        val a0 = i * 2.1f
        arc(cx, cy, r, a0, a0 + 4.4f, 0.85f, 0.16f)
        arc(cx, cy, r, 1.9f + 0.12f * sin(i.toFloat()), 3.15f, 0.9f, 0.44f)
        arc(cx, cy, r, 5.05f, 6.08f + 0.12f * cos(i.toFloat()), 0.85f, 0.40f)
    }
    repeat(3) { n ->
        arc(cx, cy, 24f + n * 0.8f, 0f, 6.35f, 1.45f, 0.92f, accent = true)
    }
    for (i in -12..12) {
        val y = i * 1.85f
        val span = sqrt((540f - y * y).coerceAtLeast(0f))
        if (span > 2f) {
            stroke(1.9f, 0.84f, accent = true, steps = 6) {
                val x = (2f * it - 1f) * span
                Offset(cx + 0.78f * x + 0.62f * y, cy - 0.62f * x + 0.78f * y)
            }
        }
    }
    fun sparkle(x: Float, y: Float, size: Float) {
        repeat(4) { n ->
            val a = n * (PI.toFloat() / 2f) + 0.16f
            stroke(1.55f, 0.90f, accent = true, steps = 4) {
                Offset(x, y) + Offset(cos(a), sin(a)) * (it * if (n % 2 == 0) size * 0.72f else size)
            }
        }
    }
    sparkle(42f, 48f, 10f)
    sparkle(202f, 62f, 8.5f)
    sparkle(194f, 192f, 10.5f)

    stroke(1.85f, 0.88f, accent = false, steps = 8) { Offset(44f, 186f - 22f * it) }
    stroke(1.85f, 0.88f, accent = false, steps = 6) { Offset(44f + 13f * it, 164f - 4f * it) }
    arc(38.5f, 188f, 5.5f, 0f, 6.3f, 1.8f, 0.88f)
}

private fun buildWaveRing(seed: Int, cx: Float, cy: Float, radius: Float, wobbleAmp: Float): Path {
    val rng = Random(seed)
    val steps = 42
    val path = Path()
    for (i in 0..steps) {
        val a = (2.0 * PI * i / steps).toFloat()
        val jitter = (rng.nextFloat() - 0.5f) * wobbleAmp
        val r = radius + jitter
        val x = cx + r * cos(a)
        val y = cy + r * sin(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    return path
}

@Composable
private fun PencilSourceSwitch(
    source: CaptureSource,
    enabled: Boolean,
    pencil: IntState,
    onChange: (CaptureSource) -> Unit,
    modifier: Modifier,
) {
    val options = listOf(CaptureSource.Microphone to UiText.Microphone(), CaptureSource.System to UiText.DeviceAudio())
    val selected = options.indexOfFirst { it.first == source }
    val indicator by animateFloatAsState(selected.toFloat(), spring(0.78f, 420f), label = "recSource")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "recSourceAlpha")
    var width by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val ink = Qs.colors.label
    val paper = Qs.colors.background

    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .padding(2.dp),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val f = pencil.intValue
            val rng = Random(701 + f * 31)
            val w = size.width
            val h = size.height
            val r = h / 2f
            fun sketchPill(pad: Float, strokeW: Float, op: Float) {
                val p = Path()
                val steps = 36
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val pt = when {
                        t < 0.25f -> {
                            val u = t / 0.25f
                            Offset(r + u * (w - 2f * r), pad)
                        }
                        t < 0.50f -> {
                            val a = -PI.toFloat() / 2f + ((t - 0.25f) / 0.25f) * PI.toFloat()
                            Offset(w - r + (r - pad) * cos(a), r + (r - pad) * sin(a))
                        }
                        t < 0.75f -> {
                            val u = (t - 0.50f) / 0.25f
                            Offset(w - r - u * (w - 2f * r), h - pad)
                        }
                        else -> {
                            val a = PI.toFloat() / 2f + ((t - 0.75f) / 0.25f) * PI.toFloat()
                            Offset(r + (r - pad) * cos(a), r + (r - pad) * sin(a))
                        }
                    }
                    val j = Offset(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f) * 1.4f
                    if (i == 0) p.moveTo(pt.x + j.x, pt.y + j.y) else p.lineTo(pt.x + j.x, pt.y + j.y)
                }
                drawPath(p, ink.copy(alpha = op), style = Stroke(strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            sketchPill(1.5f, 2.2f, 0.62f)
            sketchPill(2.5f, 1.1f, 0.28f)
        }
        Box(
            Modifier
                .padding(4.dp)
                .onSizeChanged { width = it.width },
        ) {
            val segment = with(density) { (width / options.size).toDp() }
            Box(
                Modifier
                    .offset { IntOffset((indicator * width / options.size).roundToInt(), 0) }
                    .width(segment)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(ink),
            )
            Row {
                options.forEachIndexed { i, (value, label) ->
                    val on = i == selected
                    val tint by animateColorAsState(
                        if (on) paper else ink.copy(alpha = 0.72f),
                        tween(180),
                        label = "recSourceTint",
                    )
                    Row(
                        Modifier
                            .width(114.dp)
                            .height(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(value) },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(if (value == CaptureSource.Microphone) R.drawable.ic_mic else R.drawable.ic_volume_up),
                            null,
                            Modifier.size(15.dp),
                            tint = tint,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = tint)
                    }
                }
            }
        }
    }
}

@Composable
private fun PencilListenButton(
    size: Dp,
    listening: Boolean,
    level: Float,
    pencil: IntState,
    onClick: () -> Unit,
) {
    val ink = Qs.colors.label
    val paper = Qs.colors.background
    val accent = Qs.colors.controlTint
    val frames = remember { List(5) { buildDiscSketch(100 + it * 17) } }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.93f else 1f, spring(0.6f, 500f), label = "recPress")
    val active by animateFloatAsState(if (listening) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "recActive")
    val pulse by animateFloatAsState(level, spring(0.88f, 280f), label = "recLevel")
    val waves = rememberInfiniteTransition(label = "recWaves")
    val phase by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(3800, easing = LinearEasing)), label = "recWavePhase")
    val breathe by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "recBreathe")

    Box(
        Modifier
            .size(size)
            .graphicsLayer {
                val s = press * (1f + active * (0.025f * breathe + 0.055f * pulse))
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = if (listening) UiText.StopListening() else UiText.StartListening() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val f = pencil.intValue
            val s = this.size.width / 240f
            scale(s, pivot = Offset.Zero) {
                if (active > 0.01f) {
                    for (i in 0 until 3) {
                        val t = (phase + i / 3f) % 1f
                        val r = 64f + 50f * t
                        val op = (1f - t) * 0.58f * active
                        val ring = buildWaveRing(500 + f * 13 + i * 7, 120f, 120f, r, 3.0f + 2.5f * pulse)
                        drawPath(
                            ring,
                            color = (if (i == 0) accent else ink).copy(alpha = op),
                            style = Stroke(width = 1.8f + 1.4f * (1f - t), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    val liveR = 67f + 16f * pulse
                    val liveRing = buildWaveRing(900 + f * 19, 120f, 120f, liveR, 2.8f + 6.5f * pulse)
                    drawPath(
                        liveRing,
                        color = accent.copy(alpha = (0.35f + 0.45f * pulse) * active),
                        style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                if (active < 0.99f) {
                    val idleRing = buildWaveRing(300 + f * 11, 120f, 120f, 72f, 2.2f)
                    drawPath(
                        idleRing,
                        color = ink.copy(alpha = 0.22f * (1f - active)),
                        style = Stroke(
                            width = 1.4f,
                            cap = StrokeCap.Round,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f, 8f), f * 2f),
                        ),
                    )
                }

                frames[f].forEach { mark ->
                    drawPath(
                        mark.path,
                        color = if (mark.accent) accent else ink,
                        alpha = mark.alpha,
                        style = Stroke(mark.width, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }

                drawCircle(paper, 6.2f, Offset(120f, 120f))
                drawCircle(ink, 3.2f, Offset(120f, 120f))
            }
        }
    }
}

@Composable
private fun PencilStatusLine(state: RecognizeUiState, @Suppress("UNUSED_PARAMETER") pencil: IntState) {
    var dotCount by remember { mutableIntStateOf(1) }
    LaunchedEffect(state.phase) {
        if (state.phase != RecognizePhase.Listening) {
            dotCount = 1
            return@LaunchedEffect
        }
        while (isActive) {
            delay(620L)
            dotCount = (dotCount % 3) + 1
        }
    }
    AnimatedContent(
        state.phase to state.error,
        transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
        label = "recStatus",
    ) { (phase, error) ->
        val text = when (phase) {
            RecognizePhase.Listening -> UiText.Listening().trimEnd('.', '…') + ".".repeat(dotCount)
            RecognizePhase.NotFound -> UiText.NoMatchFound()
            RecognizePhase.Error -> error.orEmpty()
            RecognizePhase.Idle -> UiText.StartListening()
            RecognizePhase.Done -> ""
        }
        Text(
            text,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = if (phase == RecognizePhase.Listening) FontWeight.SemiBold else FontWeight.Medium,
                letterSpacing = (-0.2).sp,
            ),
            color = if (phase == RecognizePhase.Listening) Qs.colors.label else Qs.colors.secondaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(280.dp),
        )
    }
}

@Composable
private fun PencilResultCard(
    song: RecognizedSong,
    index: Int,
    pencil: IntState,
    resolving: Boolean,
    onClick: () -> Unit,
) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(60L * index)
        appear.animateTo(1f, spring(0.8f, Spring.StiffnessLow))
    }
    val ink = Qs.colors.label
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.value.coerceIn(0f, 1f)
                val s = 0.88f + 0.12f * appear.value
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                translationY = (1f - appear.value) * -20.dp.toPx()
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val f = (pencil.intValue + index) % 5
            val rng = Random(1200 + index * 97 + f * 29)
            val w = size.width
            val h = size.height
            val pad = 2f
            val p = Path()
            val pts = listOf(
                Offset(pad + 14f, pad), Offset(w - pad - 14f, pad),
                Offset(w - pad, pad + 14f), Offset(w - pad, h - pad - 14f),
                Offset(w - pad - 14f, h - pad), Offset(pad + 14f, h - pad),
                Offset(pad, h - pad - 14f), Offset(pad, pad + 14f),
                Offset(pad + 14f, pad),
            )
            pts.forEachIndexed { idx, pt ->
                val j = Offset(rng.nextFloat() - 0.5f, rng.nextFloat() - 0.5f) * 1.6f
                if (idx == 0) p.moveTo(pt.x + j.x, pt.y + j.y) else p.lineTo(pt.x + j.x, pt.y + j.y)
            }
            drawPath(p, ink.copy(alpha = 0.34f), style = Stroke(2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(song.coverUrl, 60.dp, corner = 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artistText, style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(song.album.takeIf { it.isNotBlank() }, song.providers.sortedBy { it.ordinal }.joinToString(" · ") { it.label }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Qs.colors.tertiaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    resolving,
                    transitionSpec = { (fadeIn(tween(180)) + scaleIn(initialScale = 0.7f)) togetherWith (fadeOut(tween(140)) + scaleOut(targetScale = 0.7f)) },
                    label = "recPlay",
                ) { busy ->
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Qs.colors.action, strokeWidth = 2.dp)
                    else Icon(painterResource(R.drawable.ic_play), UiText.Play(), Modifier.size(20.dp), tint = Qs.colors.action)
                }
            }
        }
    }
}
