package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

fun clampSliderValue(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val lo = range.start
    val hi = range.endInclusive
    if (lo >= hi) return lo
    if (value.isNaN()) return lo
    if (value.isInfinite()) return if (value > 0f) hi else lo
    return value.coerceIn(lo, hi)
}

fun sliderValueToFraction(value: Float, range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    if (span <= 0f) return 0f
    return ((clampSliderValue(value, range) - range.start) / span).coerceIn(0f, 1f)
}

fun sliderFractionToValue(fraction: Float, range: ClosedFloatingPointRange<Float>): Float {
    val f = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    return range.start + (range.endInclusive - range.start) * f
}

fun stepSliderValue(
    current: Float,
    step: Float,
    direction: Int,
    range: ClosedFloatingPointRange<Float>,
    snapTarget: Float? = null,
    snapEpsilon: Float = 0f,
): Float {
    val base = clampSliderValue(current, range)
    if (step <= 0f || direction == 0 || range.endInclusive <= range.start) return base
    var next = clampSliderValue(base + step * direction, range)
    if (snapTarget != null && snapEpsilon > 0f && abs(next - snapTarget) <= snapEpsilon) {
        next = clampSliderValue(snapTarget, range)
    }
    return next
}

fun stepPlaybackPositionMs(currentMs: Long, durationMs: Long, deltaMs: Long = 5_000L): Long {
    if (durationMs <= 0L) return 0L
    return (currentMs.coerceIn(0L, durationMs) + deltaMs).coerceIn(0L, durationMs)
}

fun stepMediaVolumeIndex(currentStep: Int, minStep: Int, maxStep: Int, delta: Int): Int {
    if (maxStep <= minStep) return minStep
    return (currentStep.coerceIn(minStep, maxStep) + delta).coerceIn(minStep, maxStep)
}

fun quantizeEqBandDb(rawDb: Float, stepDb: Float = 0.5f, zeroSnapDb: Float = 0.2f): Float {
    val clamped = clampSliderValue(rawDb, -12f..12f)
    if (abs(clamped) <= zeroSnapDb) return 0f
    return ((clamped / stepDb).roundToInt() * stepDb).coerceIn(-12f, 12f)
}

object AdjustableSlider {
    fun modifier(
        label: String,
        value: Float,
        valueRange: ClosedFloatingPointRange<Float>,
        steps: Int,
        stepSize: Float,
        stateText: String,
        enabled: Boolean,
        onSetValue: (Float) -> Unit,
        disabledReason: String? = null,
        vertical: Boolean = false,
        snapTarget: Float? = null,
        snapEpsilon: Float = 0f,
        extraCustomActions: List<CustomAccessibilityAction> = emptyList(),
        shape: Shape = RoundedCornerShape(12.dp),
        onDark: Boolean? = null,
    ): Modifier = Modifier.qsAdjustableSlider(
        label = label,
        value = value,
        valueRange = valueRange,
        steps = steps,
        stepSize = stepSize,
        stateText = stateText,
        enabled = enabled,
        onSetValue = onSetValue,
        disabledReason = disabledReason,
        vertical = vertical,
        snapTarget = snapTarget,
        snapEpsilon = snapEpsilon,
        extraCustomActions = extraCustomActions,
        shape = shape,
        onDark = onDark,
    )
}

fun Modifier.qsAdjustableSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    stepSize: Float,
    stateText: String,
    enabled: Boolean,
    onSetValue: (Float) -> Unit,
    disabledReason: String? = null,
    vertical: Boolean = false,
    snapTarget: Float? = null,
    snapEpsilon: Float = 0f,
    extraCustomActions: List<CustomAccessibilityAction> = emptyList(),
    shape: Shape = RoundedCornerShape(12.dp),
    onDark: Boolean? = null,
): Modifier = composed {
    val clamped = clampSliderValue(value, valueRange)
    val latestValue by rememberUpdatedState(clamped)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestSet by rememberUpdatedState(onSetValue)

    this
        .qsFocusRing(shape = shape, onDark = onDark)
        .onKeyEvent { ev ->
            if (!latestEnabled || ev.type != KeyEventType.KeyDown) return@onKeyEvent false
            val target: Float? = when (ev.key) {
                Key.DirectionLeft -> stepSliderValue(latestValue, stepSize, -1, valueRange, snapTarget, snapEpsilon)
                Key.DirectionRight -> stepSliderValue(latestValue, stepSize, +1, valueRange, snapTarget, snapEpsilon)
                Key.DirectionDown -> if (vertical) stepSliderValue(latestValue, stepSize, -1, valueRange, snapTarget, snapEpsilon) else null
                Key.DirectionUp -> if (vertical) stepSliderValue(latestValue, stepSize, +1, valueRange, snapTarget, snapEpsilon) else null
                Key.PageUp -> stepSliderValue(latestValue, stepSize * 3f, +1, valueRange, snapTarget, snapEpsilon)
                Key.PageDown -> stepSliderValue(latestValue, stepSize * 3f, -1, valueRange, snapTarget, snapEpsilon)
                Key.MoveHome -> valueRange.start
                Key.MoveEnd -> valueRange.endInclusive
                else -> null
            }
            if (target != null) {
                if (target != latestValue) latestSet(target)
                true
            } else {
                false
            }
        }
        .focusable()
        .semantics(mergeDescendants = true) {
            contentDescription = label
            stateDescription = if (!enabled && !disabledReason.isNullOrBlank()) disabledReason else stateText
            progressBarRangeInfo = ProgressBarRangeInfo(
                current = clamped,
                range = valueRange,
                steps = steps.coerceAtLeast(0),
            )
            if (!enabled) {
                disabled()
            } else {
                setProgress(label = label) { target ->
                    val next = clampSliderValue(target, valueRange)
                    latestSet(next)
                    true
                }
                if (extraCustomActions.isNotEmpty()) {
                    customActions = extraCustomActions
                }
            }
        }
}
