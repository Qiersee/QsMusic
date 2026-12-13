package app.qsmusic.core.designsystem.component

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt

@Composable
fun rememberElasticOverscrollFactory(): OverscrollFactory {
    val density = LocalDensity.current
    return remember(density.density) {
        with(density) { ElasticOverscrollFactory(25.dp.toPx(), 96.dp.toPx()) }
    }
}

private class ElasticOverscrollFactory(private val resistance: Float, private val limit: Float) : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = ElasticOverscrollEffect(resistance, limit)
    override fun equals(other: Any?) = other is ElasticOverscrollFactory && other.resistance == resistance && other.limit == limit
    override fun hashCode() = 31 * resistance.hashCode() + limit.hashCode()
}

internal class ElasticOverscrollEffect(private val resistance: Float, private val limit: Float) : OverscrollEffect {
    private var displacement by mutableFloatStateOf(0f)
    private var springJob: Job? = null
    private var motion = 0

    override val isInProgress: Boolean get() = displacement != 0f || springJob?.isActive == true

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput || delta.y == 0f) return performScroll(delta)
        motion++
        interruptSpring()

        val relax = if (displacement * delta.y < 0f) {
            delta.y.coerceIn(-abs(displacement), abs(displacement))
        } else 0f
        displacement += relax
        val remaining = delta - Offset(0f, relax)
        val consumed = performScroll(remaining)
        val leftover = remaining.y - consumed.y
        if (leftover == 0f) return consumed + Offset(0f, relax)

        val ratio = (resistance / sqrt(resistance * abs(displacement + leftover / 2f))).coerceAtMost(1f)
        displacement = (displacement + leftover * ratio).coerceIn(-limit, limit)
        return Offset(consumed.x, delta.y)
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        val currentMotion = ++motion
        interruptSpring()
        val start = displacement
        try {

            val springVelocity = if (start.sign == velocity.y.sign && start != 0f) velocity.y else 0f
            val available = velocity - Velocity(0f, springVelocity)

            val leftover = available - performFling(available)
            if (motion != currentMotion) return
            val speed = if (start != 0f) springVelocity else leftover.y * 0.35f
            if (start == 0f && speed == 0f) return

            coroutineScope {
                val job = launch(start = CoroutineStart.LAZY) {
                    AnimationState(start, initialVelocity = speed.coerceIn(-limit * 10f, limit * 10f))
                        .animateTo(0f, spring(dampingRatio = 1f, stiffness = 200f, visibilityThreshold = 0.5f)) {
                            displacement = value.coerceIn(-limit, limit)
                        }
                }
                springJob = job
                try {
                    job.join()
                } finally {
                    if (springJob === job) reset()
                }
            }
        } catch (e: CancellationException) {
            if (motion == currentMotion) displacement = 0f
            throw e
        }
    }

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        override fun onDetach() = reset()
        override fun onReset() = reset()

        override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) { translationY = displacement }
            }
        }
    }

    private fun interruptSpring() {
        springJob?.cancel()
        springJob = null
    }

    private fun reset() {
        motion++
        interruptSpring()
        displacement = 0f
    }
}
