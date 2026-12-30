package app.qsmusic.feature.player

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout as AndroidLayout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.TypefaceSpan
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.ResolvedTextFaces
import app.qsmusic.core.designsystem.theme.rememberTextFaces
import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.letterLight
import app.qsmusic.core.model.letterLift
import app.qsmusic.core.model.letterTimings
import app.qsmusic.core.model.supportsLetterWave
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Layout is independent of play state, including the western letter wave and sustained notes. */
@Composable
internal fun VocalText(
    cue: VocalCue,
    active: Boolean,
    position: () -> Long,
    release: () -> Float,
    letters: Boolean,
    sweep: Boolean,
    effects: Boolean,
    motion: Boolean,
    powerSaving: Boolean,
    bounds: WaveBounds,
    waveModifier: Modifier,
    onWrap: (VocalWrap?) -> Unit,
) {
    val line = cue.line ?: return
    val size = with(LocalDensity.current) { (if (cue.backing) 21.sp else 29.sp).toPx() }
    val faces = rememberTextFaces(if (cue.backing) FontWeight.SemiBold else FontWeight.Bold)
    val painter = remember(line, cue.align, size, faces, letters) {
        VocalPainter(line, cue.align, size, faces, letters)
    }
    val spoken = remember(line.text) { AnnotatedString(line.text) }
    val harmony = if (cue.backing) stringResource(app.qsmusic.core.data.R.string.lyric_harmony) else null
    val measured = remember(painter, cue, onWrap) {
        Modifier.onSizeChanged { onWrap(painter.wrap(cue)) }
    }
    Layout(
        content = {},
        modifier = Modifier.fillMaxWidth().then(waveModifier).then(measured).semantics {
            text = spoken
            if (harmony != null) stateDescription = harmony
        }.drawBehind {
            val mix = if (active) 1f else release()
            val animated = painter.timed && mix > 0f
            painter.draw(drawContext.canvas.nativeCanvas, if (animated) position() else 0L,
                mix, active, motion, sweep, effects, powerSaving)
        },
    ) { _, constraints ->
        val width = constraints.maxWidth
        val height = painter.measure(width).coerceIn(constraints.minHeight, constraints.maxHeight)
        if (waveModifier !== Modifier) painter.updateBounds(bounds)
        layout(width, height) {}
    }
}

/** Per-row cache. Measure once per width and never create a text node or GPU layer per letter. */
private class VocalPainter(
    private val line: LyricLine,
    private val align: LyricAlignment,
    private val em: Float,
    private val faces: ResolvedTextFaces,
    private val letters: Boolean,
) {
    private val origText = line.text
    private val bidi = java.text.Bidi.requiresBidi(origText.toCharArray(), 0, origText.length)
    private val ranges = sungRanges(line)
    val timed get() = ranges.isNotEmpty()
    private class Row(val start: Int, val visibleEnd: Int, val baseline: Int) {
        var axis = Float.NaN
    }
    private lateinit var rows: Array<Row>
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = faces.west
        textSize = em
        letterSpacing = when {
            bidi -> 0f
            origText.any { it in '\u3400'..'\u9fff' || it in '\u3040'..'\u30ff' } -> -.035f
            origText.all { it.code < 0x0250 || !it.isLetter() } -> -.012f
            else -> 0f
        }
        color = Color.WHITE
    }
    private lateinit var layout: StaticLayout
    private var pad = 0
    private var measuredWidth = -1
    private val runs = ArrayList<Run>()
    private val matrix = Matrix()
    private val feather = em * .64f
    private lateinit var clock: SweepClock
    private val fade by lazy(LazyThreadSafetyMode.NONE) {
        LinearGradient(0f, 0f, 1f, 0f, Color.WHITE, 0x57ffffff, Shader.TileMode.CLAMP)
    }
    private val origStyledPair = buildStyled(origText)
    private val origStyled: CharSequence = origStyledPair.first
    private val dictBoundaries by lazy(LazyThreadSafetyMode.NONE) {
        if (bidi) emptySet() else LyricLineBreaker.icuWordBoundaries(origText)
    }
    private val timedWordEnds: Set<Int> by lazy(LazyThreadSafetyMode.NONE) {
        if (ranges.isEmpty()) emptySet()
        else buildSet {
            for (r in ranges) {
                val len = r.until - r.from
                if (len >= 2) {
                    if (r.from in 1 until origText.length) add(r.from)
                    if (r.until in 1 until origText.length) add(r.until)
                }
            }
        }
    }
    private var displayText: String = origText
    private var facesByOffset: Array<Typeface> = origStyledPair.second
    private var startMap: IntArray = IntArray(origText.length + 1) { it }
    private var endMap: IntArray = startMap

    private fun buildStyled(src: String): Pair<CharSequence, Array<Typeface>> {
        val byOffset = Array(src.length) { faces.west }
        if (faces.east == faces.west || src.isEmpty()) return src to byOffset
        val span = SpannableString(src).apply {
            var from = 0
            while (from < src.length) {
                val face = faces.faceAt(src.codePointAt(from))
                var until = from
                do {
                    until += Character.charCount(src.codePointAt(until))
                } while (until < src.length && faces.faceAt(src.codePointAt(until)) == face)
                if (face != faces.west) {
                    setSpan(TypefaceSpan(face), from, until, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    byOffset.fill(face, from, until)
                }
                from = until
            }
        }
        return span to byOffset
    }

    private class Run(
        val range: SungRange, val from: Int, val until: Int,
        val row: Int, val left: Float, val right: Float, val axis: Float,
        val face: Typeface, val letter: Int, val count: Int,
    ) {
        val width = right - left
        val wave = if (count <= 1) 0f else letter.toFloat() / (count - 1)
        var wordLeft = 0f
        var wordWidth = 0f
        var sweepAxis = axis
        var halo: Bitmap? = null
        var glyph: Bitmap? = null
    }

    fun measure(width: Int): Int {
        if (width == measuredWidth) return layout.height + pad * 2
        val gravity = when (align) {
            LyricAlignment.Start -> AndroidLayout.Alignment.ALIGN_NORMAL
            LyricAlignment.End -> AndroidLayout.Alignment.ALIGN_OPPOSITE
            LyricAlignment.Center -> AndroidLayout.Alignment.ALIGN_CENTER
        }
        val broken = if (bidi) null else LyricLineBreaker.layout(
            text = origText,
            maxWidth = width.coerceAtLeast(1).toFloat(),
            measure = { from, until -> AndroidLayout.getDesiredWidth(origStyled, from, until, paint) },
            timedWordEnds = timedWordEnds,
            dictWordBoundaries = dictBoundaries,
        )
        val displayStyled: CharSequence
        if (broken != null && broken.broken) {
            displayText = broken.displayText
            startMap = broken.startMap
            endMap = broken.endMap
            val pair = buildStyled(displayText)
            displayStyled = pair.first
            facesByOffset = pair.second
        } else {
            displayText = origText
            startMap = IntArray(origText.length + 1) { it }
            endMap = startMap
            displayStyled = origStyled
            facesByOffset = origStyledPair.second
        }
        val spacing = (em * 1.27f - (paint.descent() - paint.ascent())).coerceAtLeast(0f)
        layout = StaticLayout.Builder.obtain(displayStyled, 0, displayText.length, paint, width.coerceAtLeast(1))
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setAlignment(gravity)
            .setIncludePad(false)
            .setUseLineSpacingFromFallbacks(true)
            .setLineSpacing(spacing, 1f)
            .setBreakStrategy(
                if (broken != null && broken.broken) android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE
                else android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED,
            )
            .setHyphenationFrequency(AndroidLayout.HYPHENATION_FREQUENCY_NONE)
            .build()
        pad = ceil(spacing / 2).toInt()
        measuredWidth = width
        maskPixels = 0
        runs.clear()
        if (timed) {
            rows = Array(layout.lineCount) { row ->
                Row(layout.getLineStart(row), layout.getLineVisibleEnd(row), layout.getLineBaseline(row))
            }
            mapRuns()
        }
        return layout.height + pad * 2
    }

    fun updateBounds(bounds: WaveBounds) {
        if (bounds.layout === layout) return
        bounds.layout = layout
        if (layout.lineCount > 12 || displayText.length > 512) {
            bounds.rows = emptyList()
            return
        }
        val breaks = android.icu.text.BreakIterator.getCharacterInstance().also { it.setText(displayText) }
        bounds.rows = List(layout.lineCount) { row ->
            val left = layout.getLineLeft(row).roundToInt()
            val right = layout.getLineRight(row).roundToInt()
            val cuts = mutableListOf(left)
            val start = layout.getLineStart(row)
            val end = layout.getLineVisibleEnd(row)
            if (!bidi && end - start <= 64) {
                var next = breaks.following(start)
                while (next != android.icu.text.BreakIterator.DONE && next < end) {
                    val x = layout.getPrimaryHorizontal(next).roundToInt()
                    if (x > cuts.last() && x < right) cuts.add(x)
                    next = breaks.next()
                }
            }
            // Keep joined scripts in one piece.
            cuts.add(maxOf(left + 1, right))
            WaveBounds.Row(pad + layout.getLineTop(row), pad + layout.getLineBottom(row), cuts.toIntArray())
        }
    }

    fun wrap(cue: VocalCue): VocalWrap? {
        val count = layout.lineCount
        if (count < 2) return null
        val starts = LongArray(count)
        var i = 0
        for (row in 0 until count) {
            while (i < runs.size && runs[i].row < row) i++
            val r = runs.getOrNull(i)?.takeIf { it.row == row }
            val at = if (r == null) {
                val offset = layout.getLineStart(row)
                cue.atMs + (cue.endMs - cue.atMs) * offset / displayText.length.coerceAtLeast(1)
            } else {
                r.range.word.startMs + (r.range.word.durationMs * ((r.axis - r.wordLeft) /
                    r.wordWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)).toLong()
            }
            starts[row] = maxOf(at, if (row == 0) cue.atMs else starts[row - 1])
        }
        return VocalWrap(starts, IntArray(count + 1) { layout.getLineTop(it) })
    }

    private fun mapRuns() {
        var axis = 0f
        val boundaries = FloatArray(ranges.size + 1)
        for ((index, range) in ranges.withIndex()) {
            val word = range.word
            val pieces = if (letters && supportsLetterWave(word)) letterTimings(word) else emptyList()
            val count = pieces.size.coerceAtLeast(1)
            val mappedFrom = startMap[range.from.coerceIn(0, origText.length)]
            val mappedUntil = endMap[range.until.coerceIn(0, origText.length)].coerceAtLeast(mappedFrom)
            val token = displayText.indexOf(word.text.trim(), mappedFrom).let {
                if (it in mappedFrom..mappedUntil) it else mappedFrom
            }
            var boundary = (token - word.text.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)).coerceIn(mappedFrom, mappedUntil)
            val first = runs.size
            val wordLeft = axis
            var start = mappedFrom
            for (k in 0 until count) {
                boundary = if (k == count - 1) mappedUntil else (boundary + pieces[k].text.length).coerceAtMost(mappedUntil)
                while (start < boundary) {
                    val row = layout.getLineForOffset(start)
                    val limit = minOf(boundary, layout.getLineEnd(row))
                    if (limit <= start) break
                    val face = facesByOffset[start]
                    var end = start + 1
                    while (end < limit && facesByOffset[end] == face) end++
                    val visible = minOf(end, rows[row].visibleEnd)
                    if (visible > start) {
                        val x0 = layout.getPrimaryHorizontal(start)
                        val x1 = if (visible == layout.getLineEnd(row) && row + 1 < layout.lineCount) {
                            if (layout.getParagraphDirection(row) < 0) layout.getLineLeft(row) else layout.getLineRight(row)
                        } else layout.getPrimaryHorizontal(visible)
                        val run = Run(range, start, visible, row, minOf(x0, x1), maxOf(x0, x1), axis, face, k, count)
                        if (rows[row].axis.isNaN()) rows[row].axis = axis
                        runs.add(run)
                        axis += run.width
                    }
                    start = end
                }
            }
            boundaries[index + 1] = axis
            for (j in first until runs.size) {
                runs[j].wordLeft = wordLeft
                runs[j].wordWidth = axis - wordLeft
            }
        }
        clock = SweepClock(ranges, boundaries, if (bidi) 0f else feather)
        var at = 0
        for (r in runs) {
            while (ranges[at] !== r.range) at++
            r.sweepAxis = r.axis + clock.inset(at)
        }
    }

    private fun gradient(x: Float, width: Float, rtl: Boolean) {
        matrix.setScale(if (rtl) -width else width, 1f)
        matrix.postTranslate(x + if (rtl) width * .5f else -width * .5f, 0f)
        fade.setLocalMatrix(matrix)
        paint.shader = fade
    }

    // Both full-size alpha masks share the existing per-line budget.
    private var maskPixels = 0
    private val glowPaint by lazy(LazyThreadSafetyMode.NONE) {
        Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE }
    }
    private val outlinePaint by lazy(LazyThreadSafetyMode.NONE) {
        TextPaint(paint).apply {
            shader = null
            color = Color.WHITE
            maskFilter = BlurMaskFilter(em * .115f, BlurMaskFilter.Blur.OUTER)
        }
    }

    private fun glow(canvas: Canvas, r: Run, baseline: Float, weight: Float) {
        val margin = ceil(em * .42f).toInt()
        val above = rows[r.row].baseline - layout.getLineTop(r.row) + margin
        val x = r.left - margin
        val mask = r.halo ?: run {
            val w = ceil(r.width).toInt() + 2 * margin
            val h = layout.getLineBottom(r.row) - layout.getLineTop(r.row) + 2 * margin
            if (w <= 0 || h <= 0 || w.toLong() * h > 384_000 - maskPixels) return
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            bitmap.density = Bitmap.DENSITY_NONE
            outlinePaint.typeface = r.face
            Canvas(bitmap).drawTextRun(displayText, r.from, r.until, rows[r.row].start,
                rows[r.row].visibleEnd, margin.toFloat(), above.toFloat(), false, outlinePaint)
            r.halo = bitmap
            maskPixels += w * h
            bitmap
        }
        glowPaint.alpha = (weight * 160).roundToInt()
        canvas.drawBitmap(mask, x, baseline - above, glowPaint)
    }

    // A text run can snap to a whole-pixel baseline even with SUBPIXEL_TEXT_FLAG.
    // Rasterize the held glyph once, then filter its fractional Y while the sweep
    // stays in the original canvas coordinates. Keep the original fractional X.
    private fun drawHeldRun(canvas: Canvas, r: Run, baseline: Float) {
        val margin = ceil(em * .25f).toInt()
        val above = rows[r.row].baseline - layout.getLineTop(r.row) + margin
        val x = kotlin.math.floor(r.left) - margin
        val mask = r.glyph ?: run {
            val w = ceil(r.right - x).toInt() + margin
            val h = layout.getLineBottom(r.row) - layout.getLineTop(r.row) + 2 * margin
            if (w <= 0 || h <= 0 || w.toLong() * h > 384_000 - maskPixels) {
                return drawRun(canvas, r, r.until, baseline)
            }
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            bitmap.density = Bitmap.DENSITY_NONE
            val ink = TextPaint(paint).apply {
                shader = null
                alpha = 255
            }
            Canvas(bitmap).drawTextRun(displayText, r.from, r.until, rows[r.row].start,
                rows[r.row].visibleEnd, r.left - x, above.toFloat(), false, ink)
            r.glyph = bitmap
            maskPixels += w * h
            bitmap
        }
        val filter = paint.isFilterBitmap
        paint.isFilterBitmap = true
        canvas.drawBitmap(mask, x, baseline - above, paint)
        paint.isFilterBitmap = filter
    }

    fun draw(canvas: Canvas, time: Long, mix: Float, active: Boolean, motion: Boolean, sweep: Boolean,
             effects: Boolean, powerSaving: Boolean) {
        val save = canvas.save()
        canvas.translate(0f, pad.toFloat())
        if (maskPixels > 0 && (mix <= 0f || !motion || powerSaving || !effects)) {
            for (r in runs) {
                r.halo = null
                r.glyph = null
            }
            maskPixels = 0
        }
        if (runs.isEmpty() || mix <= 0f) {
            layout.draw(canvas)
        } else if (bidi) {
            // Preserve joined glyphs and mixed-direction runs as shaped by Android.
            drawBidi(canvas, time, active, sweep)
        } else {
            val head = if (sweep && active) clock.edge(time) else 0f
            var i = 0
            while (i < runs.size) {
                val r = runs[i]
                val word = r.range.word
                val elapsed = time - word.startMs
                val lit = when {
                    !active -> 1f
                    sweep -> when {
                        head >= r.sweepAxis + r.width + feather * .5f -> 1f
                        head <= r.sweepAxis - feather * .5f -> 0f
                        else -> {
                            gradient(r.left + head - r.sweepAxis, feather, false)
                            1f
                        }
                    }
                    !motion -> if (elapsed >= word.durationMs * r.letter / r.count) 1f else 0f
                    r.count > 1 -> letterLight(elapsed, word.durationMs, r.letter, r.count)
                    else -> smoothUnit(elapsed.toFloat() / word.durationMs.coerceAtLeast(1))
                }
                val rise = when {
                    !motion -> 0f
                    !active -> mix
                    r.count > 1 -> letterLift(elapsed, word.durationMs, r.wave)
                    else -> smoothUnit(elapsed.toFloat() / word.durationMs.coerceIn(100, 360))
                }
                val age = elapsed - (r.wave * 135).toLong()
                val hold = if (effects && motion && mix > 0f && r.range.hold > 0f)
                    holdEnvelope(age, word.durationMs, r.range.last) * r.range.hold * mix else 0f
                val lift = em * .052f * rise
                paint.typeface = r.face
                paint.alpha = (87 + 168 * lit).roundToInt()
                val baseline = rows[r.row].baseline - lift
                if (hold > .001f) {
                    val weight = hold * (if (r.range.last) 1f else .88f)
                    val shift = if (powerSaving) 0f else em * holdDrift(age) * weight
                    val surface = canvas.save()
                    canvas.translate(0f, shift - em * .046f * weight)
                    if (!powerSaving) {
                        glow(canvas, r, baseline, weight)
                        drawHeldRun(canvas, r, baseline)
                    } else drawRun(canvas, r, r.until, baseline)
                    canvas.restoreToCount(surface)
                    i++
                } else {
                    // Keep shaping boundaries and each run’s measured x identical on every frame.
                    // Merging a changing prefix alters subpixel advances and kerning at the sweep edge.
                    drawRun(canvas, r, r.until, baseline)
                    i++
                }
                paint.shader = null
            }
            paint.alpha = 255
            paint.typeface = faces.west
        }
        canvas.restoreToCount(save)
    }

    private fun drawRun(canvas: Canvas, r: Run, end: Int, baseline: Float) {
        canvas.drawTextRun(displayText, r.from, end, rows[r.row].start, rows[r.row].visibleEnd,
            r.left, baseline, false, paint)
    }

    private fun drawBidi(canvas: Canvas, time: Long, active: Boolean, sweep: Boolean) {
        if (!active) {
            layout.draw(canvas)
            return
        }
        val feather = if (sweep) em * .64f else 1f
        val head = if (sweep) clock.edge(time) else
            runs.firstOrNull { it.range.word.startMs > time }?.axis ?: Float.POSITIVE_INFINITY
        for (row in 0 until layout.lineCount) {
            val start = rows[row].axis
            if (start.isNaN()) continue
            val rtl = layout.getParagraphDirection(row) < 0
            val save = canvas.save()
            canvas.clipRect(0, layout.getLineTop(row), layout.width, layout.getLineBottom(row))
            val x = (head - start).coerceIn(-em, layout.width + em)
            gradient(if (rtl) layout.getLineRight(row) - x else layout.getLineLeft(row) + x, feather, rtl)
            layout.draw(canvas)
            paint.shader = null
            canvas.restoreToCount(save)
        }
    }
}
