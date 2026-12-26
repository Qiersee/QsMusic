package app.qsmusic.feature.player

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import app.qsmusic.core.designsystem.component.rememberMorphAnchor
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.MenuItemRole
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.core.designsystem.component.qsTick
import app.qsmusic.core.designsystem.component.qsTap
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import app.qsmusic.core.model.UiText
import android.os.Process
import android.os.SystemClock
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import app.qsmusic.core.designsystem.component.QsSwitch
import app.qsmusic.core.designsystem.component.qsFocusRing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import app.qsmusic.core.data.alignment.AlignmentModel
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.vocal.VocalMode
import app.qsmusic.core.data.vocal.VocalPreset
import app.qsmusic.core.data.vocal.VocalSeparationState
import app.qsmusic.core.designsystem.R
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MAX_MIX_LEVEL = 1.5f
private const val CPU_SAMPLE_MS = 2_000L
private const val CPU_WINDOW_MS = 12_000L

private class AppCpuMeter(private val cores: Int) {
    private class Sample(val wallMs: Long, val cpuMs: Long)
    private val samples = ArrayDeque<Sample>()
    fun sample(wallMs: Long, cpuMs: Long): Int? {
        samples.addLast(Sample(wallMs, cpuMs))
        while (samples.size > 2 && wallMs - samples[1].wallMs >= CPU_WINDOW_MS) samples.removeFirst()
        val elapsed = wallMs - samples.first().wallMs
        if (elapsed <= 0L) return null
        val pct = (cpuMs - samples.first().cpuMs) * 100.0 / (elapsed * cores)
        return pct.roundToInt().coerceIn(0, 100)
    }
}

@Composable
private fun rememberAppCpuPercent(active: Boolean): Int? {
    val pct by produceState<Int?>(null, active) {
        if (!active) { value = null; return@produceState }
        val meter = AppCpuMeter(Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
        while (true) {
            value = meter.sample(SystemClock.elapsedRealtime(), Process.getElapsedCpuTime())
            delay(CPU_SAMPLE_MS)
        }
    }
    return pct
}

@Composable
internal fun VocalPowerSwitch(checked: Boolean, change: (Boolean) -> Unit) {
    val press = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val label = UiText.VocalSeparation()
    Box(Modifier.size(48.dp).qsFocusRing(CircleShape, onDark = true)
        .semantics { contentDescription = label }
        .toggleable(checked, press, indication = null, role = Role.Switch) {
            haptic.qsTap()
            change(it)
        }, contentAlignment = Alignment.Center) {
        QsSwitch(checked, pressed = press, offTrack = PlayerPanel.offTrack)
    }
}

@Composable
internal fun VocalSeparationContent(
    panelScroll: androidx.compose.foundation.ScrollState,
    onDisclosure: () -> Unit,
    onToggle: (Boolean) -> Unit,
    vocalState: VocalSeparationState,
    onVocalLevelChange: (Float) -> Unit,
    onAccompanimentLevelChange: (Float) -> Unit,
    onSelectPreset: (VocalPreset) -> Unit,
    onPreferUltraChange: (Boolean) -> Unit,
    threadChoices: List<Int>,
    onSetThreads: (Int) -> Unit,
    onOpenModels: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { java.text.NumberFormat.getPercentInstance(locale) }
    val haptic = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }
    val cpuPercent = rememberAppCpuPercent(expanded && vocalState.enabled)

    val reduced = rememberReducedMotion()
    val threadsAnchor = rememberMorphAnchor()
    // Follow the growing scroll range on the same frames as the disclosure.
    // User input cancels the scroll mutation and retakes control immediately.
    val reveal = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    reveal.targetState = expanded
    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        panelScroll.scroll {
            do {
                withFrameNanos { }
                val end = panelScroll.maxValue
                if (end != Int.MAX_VALUE) scrollBy((end - panelScroll.value).toFloat())
            } while (!reveal.isIdle)
        }
    }
    val details by animateFloatAsState(if (expanded) 1f else 0f,
        if (reduced) androidx.compose.animation.core.snap() else tween(250), label = "runtimeReveal")

    val cardBg = PlayerPanel.group
    val onSurface = Color.White
    val onMuted = PlayerPanel.secondary
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (vocalState.enabled && !vocalState.formatSupported) {
            Text(UiText.VocalUnsupported(), fontSize = 13.sp, color = onMuted)
        }
        // Independent Vocal & Accompaniment Sliders + Presets
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(cardBg)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val vocalLabel = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.slider_vocals_label)
            val accLabel = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.slider_accompaniment_label)
            val disabledReason = androidx.compose.ui.res.stringResource(app.qsmusic.feature.player.R.string.slider_vocal_disabled)
            MixLevelBar(
                icon = R.drawable.ic_vocal_sing,
                label = vocalLabel,
                level = vocalState.level,
                enabled = vocalState.enabled,
                disabledReason = disabledReason,
                fillColor = Color.White.copy(alpha = 0.88f),
                onLevelChange = onVocalLevelChange,
            )
            MixLevelBar(
                icon = R.drawable.ic_music_note,
                label = accLabel,
                level = vocalState.accompanimentLevel,
                enabled = vocalState.enabled,
                disabledReason = disabledReason,
                fillColor = Color(0xFFB8D4FF).copy(alpha = 0.86f),
                onLevelChange = onAccompanimentLevelChange,
            )

            // Quick Mix Presets
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val presets = listOf(
                    VocalPreset.Accompaniment to (UiText.PresetBacking()),
                    VocalPreset.GuideVocal to (UiText.PresetGuide()),
                    VocalPreset.VocalsOnly to (UiText.PresetVocals()),
                    VocalPreset.Original to (UiText.PresetOriginal()),
                )
                presets.forEach { (preset, label) ->
                    val selected = vocalState.enabled && preset.matches(vocalState.level, vocalState.accompanimentLevel)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 42.dp)
                            .semantics(mergeDescendants = true) { this.selected = selected }
                            .clip(CircleShape)
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.10f))
                            .clickable(role = Role.Button) {
                                haptic.qsTap()
                                if (!vocalState.enabled) onToggle(true)
                                onSelectPreset(preset)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color(0xFF141418) else Color.White.copy(alpha = 0.88f),
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // Missing AI model banner (one-tap jump to Settings -> On-Device Models)
        if (!vocalState.modelReady) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(cardBg)
                    .clickable {
                        onOpenModels()
                    }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(R.drawable.ic_download), null, Modifier.size(20.dp), tint = onSurface)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = UiText.VocalDownload(),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = onSurface,
                    )
                    Text(
                        text = UiText.VocalInstallHint(),
                        fontSize = 12.sp,
                        color = onMuted,
                    )
                }
                Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(16.dp), tint = onMuted)
            }
        }

        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cardBg)
                .semantics { stateDescription = if (expanded) UiText.PanelExpanded() else UiText.PanelCollapsed() }
                .clickable(role = Role.Button) { onDisclosure(); expanded = !expanded }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(UiText.VocalRuntime(), Modifier.weight(1f), fontSize = 15.sp, color = onSurface)
            val turn by androidx.compose.animation.core.animateFloatAsState(
                if (expanded) 90f else 0f, label = "runtimeDisclosure",
            )
            Icon(painterResource(R.drawable.ic_chevron_right), null,
                Modifier.size(16.dp).graphicsLayer { rotationZ = turn }, tint = onMuted)
        }
        AnimatedVisibility(
            visibleState = reveal,
            enter = if (reduced) EnterTransition.None else expandVertically(tween(270), expandFrom = Alignment.Top) + fadeIn(tween(190)),
            exit = if (reduced) ExitTransition.None else shrinkVertically(tween(250), shrinkTowards = Alignment.Top) + fadeOut(tween(205)),
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(cardBg)
                .graphicsLayer {
                    val radius = (1f - details) * 9.dp.toPx()
                    renderEffect = if (radius > .1f) androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Decal) else null
                }
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Model quality toggle when both Standard & Ultra are installed
                    if (vocalState.hasStandard && vocalState.hasUltra) {
                        app.qsmusic.core.designsystem.component.VocalTierSelector(
                            vocalState.preferUltra, onPreferUltraChange,
                        )
                    } else {
                        Text(
                            text = UiText.VocalModels(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                                .clickable {
                                    onOpenModels()
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            val active = vocalState.enabled && vocalState.modelReady
            val measured = active && vocalState.speedFactor > 0f
            val none = "—"

            val rateSuffix = when (vocalState.sampleRate) {
                48_000 -> " · 48kHz"
                44_100 -> " · %.1f kHz".format(locale, 44.1)
                in 80_000..200_000 -> " · ${vocalState.sampleRate / 1000}kHz"
                else -> ""
            }
            val modelVal = if (vocalState.modelReady) {
                when (vocalState.activeModel) {
                    AlignmentModel.NvsUltra -> UiText.VocalUltra()
                    AlignmentModel.NvsStandard -> UiText.Standard()
                    AlignmentModel.VocalSeparator -> "MDX"
                    else -> "AI"
                } + rateSuffix
            } else none

            val processorVal = UiText.VocalThreads(vocalState.threads)

            val speedVal = if (measured) String.format(locale, "%.2f×", vocalState.speedFactor) else none
            val busyVal = if (measured) percent.format(vocalState.busyPercent / 100.0) else none
            val bufferVal = if (active && vocalState.bufferedSeconds > 0.05f) {
                val sec = String.format(locale, "%.1f", vocalState.bufferedSeconds)
                UiText.SecondsShort(sec)
            } else none
            val appCpuVal = if (active && cpuPercent != null) percent.format(cpuPercent / 100.0) else none
            val memVal = if (active && vocalState.modelMemoryMb > 0) UiText.MegabytesShort(vocalState.modelMemoryMb) else none

            StatPairRow(
                leftLabel = UiText.VocalModel(),
                leftValue = modelVal,
                rightLabel = UiText.VocalProcessor(),
                rightValue = processorVal,
                rightModifier = threadsAnchor.modifier,
                onRightClick = {
                    haptic.qsTap()
                    threadsAnchor.open((threadChoices + vocalState.threads).distinct().sorted().map { count ->
                        MorphMenuItem(UiText.VocalThreads(count), checked = count == vocalState.threads,
                            role = MenuItemRole.Radio, onClick = { onSetThreads(count) })
                    }, width = 194.dp, bare = true) {
                        Text(processorVal, color = onSurface, fontSize = 14.sp)
                    }
                },
            )
            StatPairRow(
                leftLabel = UiText.VocalSpeed(),
                leftValue = speedVal,
                rightLabel = UiText.VocalBusy(),
                rightValue = busyVal,
            )
            StatPairRow(
                leftLabel = UiText.VocalBuffer(),
                leftValue = bufferVal,
                rightLabel = UiText.VocalResources(),
                rightValue = if (appCpuVal == none && memVal == none) none else "$appCpuVal · $memVal",
            )
        }
        }
    }
}

@Composable
private fun StatPairRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
    rightModifier: Modifier = Modifier,
    onRightClick: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(leftLabel, fontSize = 11.sp, color = Color.White.copy(alpha = 0.56f), maxLines = 1)
            Text(leftValue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onRightClick != null) rightModifier.heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRightClick)
                    else Modifier,
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(rightLabel, fontSize = 11.sp, color = Color.White.copy(alpha = 0.56f), maxLines = 1)
            Text(rightValue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Smooth capsule horizontal level bar supporting 0%..150% with magnetic detent at 100%. */
@Composable
private fun MixLevelBar(
    icon: Int,
    label: String,
    level: Float,
    enabled: Boolean,
    disabledReason: String,
    fillColor: Color,
    onLevelChange: (Float) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var widthPx by remember { mutableFloatStateOf(1f) }
    var lastDetent by remember { mutableIntStateOf(-1) }

    fun applyFraction(frac: Float) {
        var next = (frac.coerceIn(0f, 1f) * MAX_MIX_LEVEL)
        // Subtle magnetic snap around 100% unity
        if (abs(next - 1f) < 0.03f) next = 1f
        val detent = when {
            next <= 0.01f -> 0
            abs(next - 1f) < 0.005f -> 100
            next >= MAX_MIX_LEVEL - 0.01f -> 150
            else -> -1
        }
        if (detent >= 0 && detent != lastDetent) {
            haptic.qsTick()
        }
        lastDetent = detent
        onLevelChange(next.coerceIn(0f, MAX_MIX_LEVEL))
    }

    val reduced = rememberReducedMotion()
    val (press, growth) = app.qsmusic.core.designsystem.component.rememberBarPress(enabled)
    val animated by animateFloatAsState(level,
        if (reduced || growth > .01f) androidx.compose.animation.core.snap() else tween(280), label = "presetLevel")
    val fillFrac = (animated / MAX_MIX_LEVEL).coerceIn(0f, 1f)
    val pct = (level * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(press)
            .then(
                app.qsmusic.core.designsystem.component.AdjustableSlider.modifier(
                    label = label,
                    value = level,
                    valueRange = 0f..MAX_MIX_LEVEL,
                    steps = 29,
                    stepSize = 0.05f,
                    stateText = "$pct%",
                    enabled = enabled,
                    disabledReason = disabledReason,
                    snapTarget = 1f,
                    snapEpsilon = 0.02f,
                    onSetValue = { target ->
                        onLevelChange(target.coerceIn(0f, MAX_MIX_LEVEL))
                    },
                    shape = RoundedCornerShape(16.dp),
                    onDark = true,
                ),
            )
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset -> applyFraction(offset.x / widthPx) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset -> applyFraction(offset.x / widthPx) },
                ) { change, _ ->
                    change.consume()
                    applyFraction(change.position.x / widthPx)
                }
            },
    ) {
        // Labels stay outside the track, including when the fill passes behind their position.
        val ink = Color.White.copy(alpha = if (enabled) 1f else .76f)
        Row(
            Modifier.fillMaxWidth().padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(icon), null, Modifier.size(17.dp), tint = ink)
            Text(label, Modifier.weight(1f), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (reduced || growth > .01f) {
                Text("${pct}%", color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            } else AnimatedContent(targetState = pct, transitionSpec = {
                val sign = if (targetState > initialState) 1 else -1
                (slideInVertically(tween(235)) { sign * it } + fadeIn(tween(185))) togetherWith
                    (slideOutVertically(tween(210)) { -sign * it } + fadeOut(tween(175)))
            }, label = "mixPercent") { number ->
                val blur by transition.animateFloat(transitionSpec = { tween(200) }, label = "mixDigitBlur") {
                    if (it == EnterExitState.Visible) 0f else 5f
                }
                Text("${number}%", Modifier.graphicsLayer {
                    val r = blur.dp.toPx()
                    renderEffect = if (r > .1f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal) else null
                }, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(Modifier.fillMaxWidth().height(26.dp), contentAlignment = Alignment.Center) {
            app.qsmusic.core.designsystem.component.LevelTrack(
                fillFrac, growth, fillColor.copy(alpha = if (enabled) .62f + .36f * growth else .42f),
                Color.White.copy(alpha = if (enabled) .22f + .06f * growth else .14f), mark = 1f / MAX_MIX_LEVEL,
            )
            app.qsmusic.core.designsystem.component.LevelThumb(growth,
                Modifier.align(Alignment.CenterStart).absoluteOffset {
                    val half = 13.5.dp.toPx()
                    val x = widthPx * (.5f + (fillFrac - .5f) * (1f + .03f * growth))
                    val inset = half * (1f + .20f * growth)
                    val center = if (widthPx >= 2 * inset) x.coerceIn(inset, widthPx - inset) else widthPx / 2f
                    androidx.compose.ui.unit.IntOffset((center - half).roundToInt(), 0)
                })
        }
    }
}
