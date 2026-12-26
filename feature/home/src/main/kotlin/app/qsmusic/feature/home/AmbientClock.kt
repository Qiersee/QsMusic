package app.qsmusic.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import app.qsmusic.core.designsystem.component.LocalAmbientMotionPaused
import kotlinx.coroutines.flow.first

internal val LocalAmbientTime = compositionLocalOf<FloatState?> { null }

private const val TICK_NANOS = 33_000_000L

private object AmbientEpoch {
    var seconds = 0f
}

@Composable
internal fun rememberAmbientTime(): FloatState {
    val paused = LocalAmbientMotionPaused.current
    val time = remember { mutableFloatStateOf(AmbientEpoch.seconds) }
    val reduced = app.qsmusic.core.designsystem.component.rememberReducedMotion()
    LaunchedEffect(paused, reduced) {
        if (reduced) return@LaunchedEffect
        while (true) {
            if (paused.value) snapshotFlow { paused.value }.first { !it }
            var last = 0L
            while (!paused.value) {
                withFrameNanos { now ->
                    if (last == 0L) last = now
                    val dt = now - last
                    if (dt >= TICK_NANOS) {
                        val step = (dt / 1e9f).coerceAtMost(0.1f)
                        time.floatValue = (time.floatValue + step) % 36_000f
                        AmbientEpoch.seconds = time.floatValue
                        last = now
                    }
                }
            }
        }
    }
    return time
}

@Composable
internal fun ambientTime(): FloatState = LocalAmbientTime.current ?: rememberAmbientTime()
