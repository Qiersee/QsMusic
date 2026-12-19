package app.qsmusic.feature.search

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.recognize.CaptureSource
import app.qsmusic.core.data.recognize.RecognizedSong
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.theme.Qs
import kotlin.math.roundToInt

@Composable
fun RecognizeScreen(contentPadding: androidx.compose.foundation.layout.PaddingValues, onBack: () -> Unit, vm: RecognizeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pendingSource by remember { mutableStateOf<CaptureSource?>(null) }

    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) vm.start(CaptureSource.System, r.data)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val source = pendingSource
        pendingSource = null
        if (!granted || source == null) return@rememberLauncherForActivityResult vm.permissionDenied()
        if (source == CaptureSource.System) projectionLauncher.launch(vm.screenCaptureIntent()) else vm.start(source, null)
    }
    fun begin() {
        val source = state.source
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        when {
            !granted -> { pendingSource = source; micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            source == CaptureSource.System -> projectionLauncher.launch(vm.screenCaptureIntent())
            else -> vm.start(source, null)
        }
    }

    GlassPage(onBack = { vm.stop(); onBack() }, contentPadding = contentPadding) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hasResults = state.results.isNotEmpty()
            val listening = state.phase == RecognizePhase.Listening
            val buttonSize by animateDpAsState(if (hasResults) 120.dp else 184.dp, spring(0.82f, 260f), label = "recButton")
            val centerY = inner.calculateTopPadding() + 56.dp + (if (hasResults) 76.dp else (maxHeight - inner.calculateTopPadding()) * 0.36f)
            val buttonCenter by animateDpAsState(centerY, spring(0.82f, 260f), label = "recButtonY")

            SourceSwitch(
                state.source, enabled = !listening, onChange = vm::setSource,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = inner.calculateTopPadding() + 4.dp),
            )

            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, (buttonCenter - buttonSize * 0.95f).roundToPx()) },
                contentAlignment = Alignment.Center,
            ) {
                ListenButton(buttonSize, listening, state.level, onClick = { if (listening) vm.stop() else begin() })
            }

            val statusTop = buttonCenter + buttonSize * 0.75f + 16.dp
            AnimatedVisibility(
                visible = !hasResults,
                enter = fadeIn(tween(220)), exit = fadeOut(tween(160)),
                modifier = Modifier.align(Alignment.TopCenter).offset { IntOffset(0, statusTop.roundToPx()) },
            ) {
                StatusLine(state)
            }

            if (hasResults) {
                val listTop = buttonCenter + buttonSize / 2 + 20.dp
                LazyColumn(
                    Modifier.fillMaxSize().padding(top = listTop),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = inner.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(state.results, key = { _, s -> s.title + "|" + s.artistText }) { index, song ->
                        ResultCard(song, index, resolving = state.resolvingKey == song.title + "|" + song.artistText) { vm.play(song) }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { vm.autoStartIfIdle { begin() } }
    LaunchedEffect(state.message) {
        state.message?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); vm.messageShown() }
    }
}

@Composable
private fun SourceSwitch(source: CaptureSource, enabled: Boolean, onChange: (CaptureSource) -> Unit, modifier: Modifier) {
    val options = listOf(CaptureSource.Microphone to UiText.Microphone(), CaptureSource.System to UiText.DeviceAudio())
    val selected = options.indexOfFirst { it.first == source }
    val indicator by animateFloatAsState(selected.toFloat(), spring(0.78f, 420f), label = "recSource")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, tween(200), label = "recSourceAlpha")
    var width by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(50))
            .background(Qs.colors.label.copy(alpha = 0.07f))
            .padding(3.dp)
            .onSizeChanged { width = it.width },
    ) {
        val segment = with(density) { (width / options.size).toDp() }
        Box(
            Modifier
                .offset { IntOffset((indicator * width / options.size).roundToInt(), 0) }
                .width(segment).height(34.dp)
                .clip(RoundedCornerShape(50))
                .background(Qs.colors.background),
        )
        Row {
            options.forEachIndexed { i, (value, label) ->
                val on = i == selected
                val tint by androidx.compose.animation.animateColorAsState(
                    if (on) Qs.colors.label else Qs.colors.secondaryLabel, tween(200), label = "recSourceTint",
                )
                Row(
                    Modifier
                        .width(112.dp).height(34.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(value) },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painterResource(if (value == CaptureSource.Microphone) R.drawable.ic_mic else R.drawable.ic_volume_up), null, Modifier.size(16.dp), tint = tint)
                    Spacer(Modifier.width(5.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge, color = tint)
                }
            }
        }
    }
}

@Composable
private fun ListenButton(size: androidx.compose.ui.unit.Dp, listening: Boolean, level: Float, onClick: () -> Unit) {
    val accent = Qs.colors.accent
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.93f else 1f, spring(0.6f, 500f), label = "recPress")
    val active by animateFloatAsState(if (listening) 1f else 0f, tween(320, easing = FastOutSlowInEasing), label = "recActive")
    val pulse by animateFloatAsState(level, spring(0.9f, 300f), label = "recLevel")
    val waves = rememberInfiniteTransition(label = "recWaves")
    val phase by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "recWavePhase")
    val breathe by waves.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "recBreathe")
    Box(Modifier.size(size * 1.9f), contentAlignment = Alignment.Center) {

        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = active }) {
            val r0 = size.toPx() / 2
            for (i in 0 until 3) {
                val t = (phase + i / 3f) % 1f
                val r = r0 * (1f + 0.85f * t)
                drawCircle(accent.copy(alpha = 0.32f * (1f - t)), r, style = Stroke(width = (2.5f + 2f * (1f - t)) * density))
            }
            drawCircle(accent.copy(alpha = 0.14f), r0 * (1.04f + 0.22f * pulse))
        }
        Box(
            Modifier
                .size(size)
                .graphicsLayer {
                    val s = press * (1f + active * (0.03f * breathe + 0.06f * pulse))
                    scaleX = s; scaleY = s
                }
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(accent, lerpColor(accent, Color(0xFF7A1FFF), 0.45f)), Offset.Zero, Offset.Infinite))
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics { contentDescription = if (listening) UiText.StopListening() else UiText.StartListening() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_recognize), null, Modifier.size(size * 0.42f), tint = Color.White)
        }
    }
}

private fun lerpColor(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

@Composable
private fun StatusLine(state: RecognizeUiState) {
    val text = when (state.phase) {
        RecognizePhase.Listening -> UiText.Listening()
        RecognizePhase.NotFound -> UiText.NoMatchFound()
        RecognizePhase.Error -> state.error.orEmpty()
        RecognizePhase.Idle -> ""
        RecognizePhase.Done -> ""
    }
    androidx.compose.animation.AnimatedContent(
        text,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
        label = "recStatus",
    ) { t ->
        Text(
            t, style = MaterialTheme.typography.titleMedium, color = Qs.colors.secondaryLabel,
            textAlign = TextAlign.Center, modifier = Modifier.width(280.dp),
        )
    }
}

@Composable
private fun ResultCard(song: RecognizedSong, index: Int, resolving: Boolean, onClick: () -> Unit) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60L * index)
        appear.animateTo(1f, spring(0.8f, Spring.StiffnessLow))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.value.coerceIn(0f, 1f)
                val s = 0.86f + 0.14f * appear.value
                scaleX = s; scaleY = s
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                translationY = (1f - appear.value) * -24.dp.toPx()
            }
            .clip(RoundedCornerShape(16.dp))
            .background(Qs.colors.label.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(song.coverUrl, 64.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artistText, style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(song.album.takeIf { it.isNotBlank() }, song.providers.sortedBy { it.ordinal }.joinToString(" · ") { it.label }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = Qs.colors.tertiaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedContent(
                resolving,
                transitionSpec = { (fadeIn(tween(180)) + scaleIn(initialScale = 0.7f)) togetherWith (fadeOut(tween(140)) + scaleOut(targetScale = 0.7f)) },
                label = "recPlay",
            ) { busy ->
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Qs.colors.accent, strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_play), UiText.Play(), Modifier.size(22.dp), tint = Qs.colors.accent)
            }
        }
    }
}
