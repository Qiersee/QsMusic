package app.qsmusic.feature.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.qsmusic.core.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun PlaybackState.neighbor(direction: Int) = when {
    direction < 0 && hasNext -> nextIndex
    direction > 0 && hasPrevious -> previousIndex
    else -> -1
}.let { if (it == index) null else queue.getOrNull(it) }

internal fun swipeDirection(travel: Float, speed: Float): Int = when {
    abs(travel) < .035f || travel * speed < -.16f -> 0
    abs(travel) < .27f && abs(speed) < 1.25f -> 0
    travel < 0 -> -1
    else -> 1
}

internal class PlayerSwipe(private val scope: CoroutineScope) {
    var shift by mutableFloatStateOf(0f)
        private set
    private var animation: Job? = null
    private var committing = false

    fun cancel() { animation?.cancel() }

    fun step(direction: Int, motion: Boolean, change: () -> Unit) {
        if (committing) return
        committing = true
        animation?.cancel()
        animation = scope.launch {
            try {
                if (motion) Animatable(shift).animateTo(direction.toFloat(), tween(160)) { shift = value }
                change()
                kotlinx.coroutines.delay(450)
                Animatable(shift).animateTo(0f, spring()) { shift = value }
            } finally { committing = false }
        }
    }

    private fun restore() {
        animation?.cancel()
        animation = scope.launch {
            Animatable(shift).animateTo(0f, spring(.91f, 405f)) { shift = value }
        }
    }

    fun gesture(state: PlaybackState, motion: Boolean, change: (Int) -> Unit) =
        Modifier.pointerInput(this, state.nextIndex, state.previousIndex, motion) {
            val tracker = VelocityTracker()
            var travel = 0f
            var active = false
            try {
                detectHorizontalDragGestures(
                    onDragStart = {
                        active = !committing
                        if (active) {
                            animation?.cancel()
                            travel = shift
                            tracker.resetTracking()
                        }
                    },
                    onDragCancel = { if (active) restore(); active = false },
                    onDragEnd = {
                        if (active) {
                            active = false
                            val dir = swipeDirection(travel, tracker.calculateVelocity().x / size.width.coerceAtLeast(1))
                            if (state.neighbor(dir) == null) restore()
                            else step(dir, motion) { change(dir) }
                        }
                    },
                ) { event, dx ->
                    if (active) {
                        tracker.addPosition(event.uptimeMillis, event.position)
                        travel = (travel + dx / size.width.coerceAtLeast(1)).coerceIn(-1f, 1f)
                        if (motion) shift = if (state.neighbor(if (travel < 0) -1 else 1) != null) travel else travel * .12f
                    }
                }
            } finally {
                if (active) restore()
            }
        }
}

// Restrict the second render pass to the last few rows of pixels above the timeline.
@Composable
internal fun Modifier.queueLowerEdge(list: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val content = rememberGraphicsLayer()
    val strip = rememberGraphicsLayer()
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val fade = minOf(38.dp.toPx(), size.height * .24f)
        val top = size.height - fade
        val mask = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), top, size.height)
        val blur = 3.dp.toPx()
        val band = kotlin.math.ceil(fade + 2 * blur).toInt()
        val start = size.height - band
        val overlay = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 2 * blur, band.toFloat())
        strip.renderEffect = BlurEffect(blur, blur, TileMode.Clamp)
        strip.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
        onDrawWithContent {
            // LazyColumn can move child layers without invalidating the blurred copy.
            // Observe placement in the drawing phase and discard the strip at the padded end.
            val placement = list.layoutInfo
            if (!list.canScrollForward || placement.visibleItemsInfo.isEmpty() || fade < 1f || size.width < 1f) {
                drawContent()
            } else {
                content.record { this@onDrawWithContent.drawContent() }
                drawLayer(content)
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    strip.record(IntSize(size.width.toInt(), band)) {
                        translate(top = -start) { drawLayer(content) }
                        drawRect(overlay, blendMode = BlendMode.DstIn)
                    }
                    translate(top = start) { drawLayer(strip) }
                }
                drawRect(mask, blendMode = BlendMode.DstIn)
            }
        }
    }
}
