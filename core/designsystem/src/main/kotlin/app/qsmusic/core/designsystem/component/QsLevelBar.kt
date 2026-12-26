package app.qsmusic.core.designsystem.component

import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.theme.Qs
import kotlin.math.abs
import kotlin.math.min

/** Observe the press without consuming a parent scroll or changing the slider's semantics. */
@Composable
fun rememberBarPress(enabled: Boolean): Pair<Modifier, Float> {
    val haptic = LocalHapticFeedback.current
    var held by remember(enabled) { mutableStateOf(false) }
    val reduced = rememberReducedMotion()
    val pulse = remember { androidx.compose.animation.core.Animatable(0f) }
    var presses by remember { mutableIntStateOf(0) }
    LaunchedEffect(presses, reduced) {
        if (presses == 0 || reduced) return@LaunchedEffect
        pulse.animateTo(1f, androidx.compose.animation.core.tween(95))
        snapshotFlow { held }.first { !it }
        pulse.animateTo(0f, spring(.8f, 460f))
    }
    val press = Modifier.pointerInput(enabled, haptic) {
        if (enabled) awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            haptic.qsTick()
            held = true
            presses++
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally { held = false }
        }
    }
    return press to if (reduced) (if (held) 1f else 0f) else pulse.value
}

@Composable
fun LevelTrack(
    fraction: Float,
    pressed: Float,
    color: Color,
    rail: Color,
    origin: Float = 0f,
    mark: Float? = null,
    spectrum: Brush? = null,
) {
    Canvas(Modifier.fillMaxWidth().height(14.dp).graphicsLayer { scaleX = 1f + .03f * pressed }) {
        val bar = (6f + 6f * pressed).dp.toPx()
        val top = (size.height - bar) / 2f
        val r = CornerRadius(bar / 2)
        val x = size.width * fraction.coerceIn(0f, 1f)
        val start = size.width * origin.coerceIn(0f, 1f)
        if (spectrum != null) {
            drawRoundRect(spectrum, Offset(0f, top), Size(size.width, bar), r)
            drawLine(Color.Black.copy(.55f), Offset(x, top - 2.dp.toPx()), Offset(x, top + bar + 2.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White, Offset(x, top - 2.dp.toPx()), Offset(x, top + bar + 2.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
        } else {
            drawRoundRect(rail, Offset(0f, top), Size(size.width, bar), r)
            drawRoundRect(color, Offset(min(x,start), top), Size(abs(x-start), bar), r)
            mark?.let {
                val tick = it * size.width
                drawLine(if (x >= tick) Color.Black.copy(.48f) else Color.White.copy(.72f),
                    Offset(tick, top), Offset(tick, top + bar), 1.dp.toPx())
            }
        }
    }
}

@Composable
fun LevelThumb(pressed: Float, modifier: Modifier = Modifier) {
    val growth = 1f + .20f * pressed
    Box(modifier.size(27.dp, 19.dp).graphicsLayer { scaleX = growth; scaleY = growth }
        .shadow(3.dp, CircleShape).background(Color.White, CircleShape))
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QsLevelBar(
    value: Float, onValueChange: (Float) -> Unit, modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f, steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null, color: Color = Qs.colors.controlTint,
    rail: Color = Qs.colors.label.copy(.13f), spectrum: Brush? = null,
) {
    val (press, thick) = rememberBarPress(true)
    // Keep the finger continuous, and only quantize the value sent to the setting.
    val state = remember(valueRange) { androidx.compose.material3.SliderState(value, 0, valueRange) }
    var drag by remember(valueRange, steps) { mutableStateOf<Float?>(null) }
    val reduced = rememberReducedMotion()
    val position = remember(valueRange) { androidx.compose.animation.core.Animatable(value) }
    // Start the detent animation at the last finger position, even on a one-frame tap.
    var releaseStart by remember(valueRange, steps) { mutableStateOf<Float?>(null) }
    LaunchedEffect(drag, value, reduced, steps) {
        if (drag != null) return@LaunchedEffect
        releaseStart?.let { position.snapTo(it) }
        releaseStart = null
        if (steps == 0 || reduced) position.snapTo(value)
        else position.animateTo(value, spring(.86f, 540f))
    }
    val current = drag ?: if (steps == 0 || reduced) value
        else releaseStart ?: position.value.coerceIn(valueRange)
    val interval = (valueRange.endInclusive - valueRange.start) / (steps + 1)
    fun quantize(raw: Float): Float {
        if (steps <= 0 || interval <= 0f) return raw
        val index = ((raw - valueRange.start) / interval).roundToInt()
        return (valueRange.start + interval * index).coerceIn(valueRange)
    }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val discrete = if (steps <= 0) Modifier else Modifier
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, steps) }
        .onPreviewKeyEvent { event ->
            val delta = when (event.key) {
                Key.DirectionLeft -> if (rtl) 1 else -1
                Key.DirectionRight -> if (rtl) -1 else 1
                Key.DirectionDown -> -1
                Key.DirectionUp -> 1
                else -> return@onPreviewKeyEvent false
            }
            if (event.type == KeyEventType.KeyDown) onValueChange(quantize(value + delta * interval))
            if (event.type == KeyEventType.KeyUp) onValueChangeFinished?.invoke()
            true
        }
    SideEffect { state.value = current }
    Slider(state = state, onValueChange = { raw ->
        val nearest = quantize(raw)
        if (steps > 0) {
            val pull = (1f - abs(nearest - raw) / (interval * .25f)).coerceIn(0f, 1f)
            drag = raw + (nearest - raw) * pull
        }
        onValueChange(nearest)
    }, onValueChangeFinished = {
        releaseStart = drag
        drag = null
        onValueChangeFinished?.invoke()
    }, modifier = modifier.then(discrete).then(press), thumb = {
        if (spectrum == null) {
            LevelThumb(thick)
        }
    }, track = {
        LevelTrack(sliderValueToFraction(current, valueRange), thick, color, rail,
            sliderValueToFraction(0f, valueRange), spectrum = spectrum)
    })
}
