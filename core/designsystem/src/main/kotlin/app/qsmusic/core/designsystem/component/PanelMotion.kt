package app.qsmusic.core.designsystem.component

import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.animation.core.animate
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Distances are dp, velocities dp/s. A fast reversal always returns to rest. */
internal fun shouldDismissPanel(distance: Float, height: Float, speed: Float): Boolean {
    if (speed < -420f || distance < 12f) return false
    return distance >= (height * .28f).coerceIn(56f, 104f) || speed >= 780f
}

@Composable
fun rememberPanelMotion(enabled: Boolean, onDismiss: () -> Unit): PanelMotion {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val currentDismiss by rememberUpdatedState(onDismiss)
    val active by rememberUpdatedState(enabled)
    val motion = remember(density, scope) { PanelMotion(scope, density, { active }) { currentDismiss() } }
    LaunchedEffect(enabled, motion) { if (enabled) motion.reset() }
    return motion
}

/** Move the measured surface in placement so the glass samples the current window coordinates. */
fun Modifier.panelOffset(motion: PanelMotion, hidden: () -> Float): Modifier = layout { measurable, constraints ->
    val panel = measurable.measure(constraints)
    layout(panel.width, panel.height) {
        val y = panel.height * hidden().coerceIn(0f, 1f) + motion.offset
        panel.placeRelative(0, y.roundToInt())
    }
}

@Stable
class PanelMotion internal constructor(
    private val scope: CoroutineScope,
    private val density: Float,
    private val enabled: () -> Boolean,
    private val dismiss: () -> Unit,
) {
    var offset by mutableFloatStateOf(0f)
        private set
    private var height = 360f * density
    val dragFraction: Float get() = (offset / height).coerceIn(0f, 1f)
    private var rebound: Job? = null
    private var closing = false
    internal fun reset() {
        rebound?.cancel()
        closing = false
        offset = 0f
    }

    private fun move(delta: Float): Float {
        if (closing || !enabled()) return 0f
        rebound?.cancel()
        val before = offset
        offset = (before + delta).coerceIn(0f, height)
        return offset - before
    }

    private fun settle(speed: Float, cancelled: Boolean = false) {
        if (closing || !enabled() || offset <= 0f) return
        rebound?.cancel()
        if (!cancelled && shouldDismissPanel(offset / density, height / density, speed / density)) {
            closing = true
            dismiss()
        } else {
            rebound = scope.launch {
                animate(offset, 0f, initialVelocity = speed.coerceAtMost(0f),
                    animationSpec = SurfaceMotion.present) { value, _ ->
                    offset = value.coerceAtLeast(0f)
                }
            }
        }
    }

    private val scroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && available.y < 0f && offset > 0f)
                Offset(0f, move(available.y)) else Offset.Zero

        // Only the remainder after a child has reached the top belongs to the panel.
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (source == NestedScrollSource.UserInput && available.y > 0f)
                Offset(0f, move(available.y)) else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset <= 0f) return Velocity.Zero
            settle(available.y)
            return Velocity(0f, available.y)
        }
    }
    val container = Modifier.onSizeChanged { height = it.height.coerceAtLeast(1).toFloat() }.nestedScroll(scroll)
    val handle = Modifier.pointerInput(this) {
        val tracker = VelocityTracker()
        var y = 0f
        detectVerticalDragGestures(
            onDragStart = { y = 0f; tracker.resetTracking() },
            onDragEnd = { settle(tracker.calculateVelocity().y) },
            onDragCancel = { settle(0f, cancelled = true) },
        ) { change, delta ->
            y += delta
            tracker.addPosition(change.uptimeMillis, Offset(0f, y))
            move(delta)
        }
    }
}

/** Attach to the content below a panel. Only move input focus for keyboard navigation. */
@Composable
fun rememberPanelReturnFocus(open: Boolean): Modifier {
    val requester = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (open) saved = input.inputMode == InputMode.Keyboard && requester.saveFocusedChild()
        else if (saved) {
            saved = false
            if (input.inputMode == InputMode.Keyboard) requester.restoreFocusedChild()
        }
    }
    return Modifier.focusRequester(requester).focusGroup()
}
