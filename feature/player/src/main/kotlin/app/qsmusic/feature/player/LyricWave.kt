package app.qsmusic.feature.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** A single wave travels along the physical x axis, independent of the reading direction. */
internal class LyricWave private constructor(val durationMs: Int, val speed: Float, private val distancePx: Float) {
    // Sample a chain of damped followers once per line change, independent of frame rate.
    private val links = 12
    private val steps = 120
    private val stride = steps + 1
    private val positions = FloatArray((links + 1) * stride)
    private val stretch = .072f + .045f * speed
    private val peaks = FloatArray(links + 1)
    // Move most of the distance early and spend the remaining time easing into place.
    private fun approach(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        val r = 1f - u
        return 1f - r * r * r * r * r * (1f + 5f * u)
    }

    init {
        val follow = 1f / (1f + (.068f + .046f * speed) * steps / links)
        for (k in 1..steps) {
            val t = k.toFloat() / steps
            positions[k] = approach(t / .64f)
            // Tighten the coupling on approach. A follower can never pass its neighbour.
            val gain = follow + (1f - follow) * smoothUnit((t - .64f) / .15f)
            for (j in 1..links) {
                val i = j * stride + k
                val prev = positions[i - 1]
                positions[i] = prev + gain * (positions[i - stride] - prev)
            }
        }
        // Anchor the shape to each follower's motion, then let it relax independently.
        for (j in 0..links) {
            var k = 1
            while (k < steps && positions[j * stride + k] < .42f) k++
            val i = j * stride + k
            val f = (.42f - positions[i - 1]) / (positions[i] - positions[i - 1])
            peaks[j] = (k - 1 + f) / steps
        }
    }

    fun scroll(t: Float) = approach(t / .80f)

    fun lift(t: Float, x: Float): Float {
        val time = t.coerceIn(0f, 1f) * steps
        val k = time.toInt().coerceAtMost(steps - 1)
        val link = x.coerceIn(0f, 1f) * links
        val j = link.toInt().coerceAtMost(links - 1)
        val i = j * stride + k
        val a = positions[i] + (time - k) * (positions[i + 1] - positions[i])
        val b = positions[i + stride] + (time - k) * (positions[i + stride + 1] - positions[i + stride])
        return a + (link - j) * (b - a)
    }

    // Position stops first. The last part of the transition only restores glyph height.
    fun strain(t: Float, x: Float): Float {
        val link = x.coerceIn(0f, 1f) * links
        val j = link.toInt().coerceAtMost(links - 1)
        val peak = peaks[j] + (link - j) * (peaks[j + 1] - peaks[j])
        if (t < peak) {
            val attack = minOf(peak, .18f)
            return stretch * smoothUnit(1f + (t - peak) / attack)
        }
        // One continuous relaxation through a shallow compression. Its final four
        // derivatives vanish, so the recovery has no second kick near the baseline.
        val u = ((t - peak) / (1f - peak)).coerceIn(0f, 1f)
        val r = 1f - u
        return stretch * r * r * r * r * r * (1f + 5f * u - 29f * u * u)
    }

    // Short phrases use the middle of the chain, keeping the lag per character bounded.
    fun coordinate(centerPx: Float, spanPx: Float, em: Float): Float =
        .5f + (centerPx - .5f * spanPx) / maxOf(spanPx, 5.5f * em)

    fun offset(t: Float, lifted: Float, influence: Float, em: Float): Float {
        val base = distancePx * scroll(t)
        val reach = minOf(distancePx, 2.25f * em) * influence
        return (base.roundToInt() - base) + reach * (scroll(t) - lifted)
    }

    companion object {
        fun fromScroll(elapsedMs: Long, nextMs: Long, distanceDp: Float, distancePx: Float = distanceDp): LyricWave {
            val interval = elapsedMs.coerceIn(350, 3600).toFloat()
            val cadence = 1f - smoothUnit((interval - 650f) / 2400f)
            val speed = .78f * cadence + .22f * smoothUnit((distanceDp / interval - .018f) / .105f)
            val duration = (1220f - 300f * speed).roundToInt()
            val budget = if (nextMs > 0) (nextMs * .96f).roundToInt().coerceAtLeast(1) else duration
            return LyricWave(minOf(duration, budget), speed, distancePx)
        }
    }
}

internal class WaveBounds {
    class Row(val top: Int, val bottom: Int, val cuts: IntArray)
    var layout: android.text.Layout? = null
    var rows: List<Row> = emptyList()
    private var textLayout: androidx.compose.ui.text.TextLayoutResult? = null

    // The reading and translation have independent line breaks, ligatures and glyph positions.
    fun measureText(result: androidx.compose.ui.text.TextLayoutResult) {
        if (textLayout === result) return
        textLayout = result
        val text = result.layoutInput.text.text
        if (text.isEmpty() || text.length > 512 || result.lineCount > 12) {
            rows = emptyList()
            return
        }
        val bidi = java.text.Bidi.requiresBidi(text.toCharArray(), 0, text.length)
        val breaks = android.icu.text.BreakIterator.getCharacterInstance().apply { setText(text) }
        rows = List(result.lineCount) { row ->
            val left = result.getLineLeft(row).roundToInt()
            val right = result.getLineRight(row).roundToInt()
            val cuts = mutableListOf(left)
            val start = result.getLineStart(row)
            val end = result.getLineEnd(row, visibleEnd = true)
            if (!bidi && end - start <= 64) {
                var next = breaks.following(start)
                while (next != android.icu.text.BreakIterator.DONE && next < end) {
                    val x = result.getHorizontalPosition(next, usePrimaryDirection = true).roundToInt()
                    if (x > cuts.last() && x < right) cuts.add(x)
                    next = breaks.next()
                }
            }
            cuts.add(maxOf(left + 1, right))
            Row(result.getLineTop(row).roundToInt(), result.getLineBottom(row).roundToInt(), cuts.toIntArray())
        }
    }
}

@Composable
internal fun Modifier.lyricWave(
    enabled: Boolean, bounds: WaveBounds, weight: Float,
    wave: () -> LyricWave?, progress: () -> Float,
): Modifier {
    if (!enabled) return this
    val layer = rememberGraphicsLayer()
    return drawWithContent {
        val curve = wave()
        val t = if (curve == null) 1f else progress()
        val w = kotlin.math.ceil(size.width).toInt()
        val h = kotlin.math.ceil(size.height).toInt()
        val rows = bounds.rows
        if (curve == null || t <= 0f || t >= 1f || w < 2 || h < 2 || h > 480.dp.toPx() || rows.isEmpty()) {
            drawContent()
            return@drawWithContent
        }
        layer.compositingStrategy = CompositingStrategy.Offscreen
        val em = 29.sp.toPx().coerceAtMost(40.dp.toPx())
        val pad = (.45f * em).roundToInt()
        layer.record(IntSize(w + 2 * pad, h + 2 * pad)) {
            drawContext.canvas.save()
            drawContext.canvas.translate(pad.toFloat(), pad.toFloat())
            this@drawWithContent.drawContent()
            drawContext.canvas.restore()
        }
        val canvas = drawContext.canvas.nativeCanvas
        // Apply a single vertical transform per shaped cluster. Never shear a glyph.
        for (row in rows) {
            val cuts = row.cuts
            val span = (cuts.last() - cuts.first()).coerceAtLeast(1)
            val strength = weight * (.85f + .15f * smoothUnit(span / (8f * em)))
            val influence = strength * (if (rows.size > 1) .52f else .86f)
            val center = (row.top + row.bottom) * .5f
            val top = if (row === rows.first()) -pad else row.top
            val bottom = if (row === rows.last()) h + pad else row.bottom
            for (i in 0 until cuts.lastIndex) {
                val left = if (i == 0) -pad else cuts[i]
                val right = if (i == cuts.lastIndex - 1) w + pad else cuts[i + 1]
                val x = curve.coordinate((cuts[i] + cuts[i + 1]) * .5f - cuts.first(), span.toFloat(), em)
                val lifted = curve.lift(t, x)
                val dy = curve.offset(t, lifted, influence, em)
                val strain = strength * curve.strain(t, x)
                val save = canvas.save()
                canvas.translate(0f, dy)
                canvas.scale(1f, 1f - strain, 0f, center)
                canvas.clipRect(left, top, right, bottom)
                canvas.translate(-pad.toFloat(), -pad.toFloat())
                drawLayer(layer)
                canvas.restoreToCount(save)
            }
        }
    }
}
