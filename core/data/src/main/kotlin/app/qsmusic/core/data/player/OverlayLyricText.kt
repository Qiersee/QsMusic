package app.qsmusic.core.data.player

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.TextPaint
import android.widget.TextView
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.PlaybackState

/** Draw the same shaped Layout twice so a highlight never changes wrapping or glyph positions. */
internal class OverlayLyricText(context: Context) : TextView(context) {
    var strokeEnabled = false
    var strokeColor = Color.BLACK
    var strokeWidthPx = 0f
    private var line: LyricLine? = null
    private var words: List<OverlayWord> = emptyList()
    private var state: PlaybackState? = null
    private var offset = 0L
    private var glow = false
    private val savedPaint = TextPaint()
    private val lit = Path()
    private val active = Path()

    private val wake = Runnable { invalidate() }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var halo: Bitmap? = null
    private var haloWord: OverlayWord? = null
    private var haloLayout: android.text.Layout? = null
    private var haloSize = 0f
    private var haloX = 0f
    private var haloY = 0f

    override fun onDetachedFromWindow() {
        removeCallbacks(wake)
        halo = null
        haloLayout = null
        super.onDetachedFromWindow()
    }

    fun sync(next: LyricLine?, clock: PlaybackState, offsetMs: Long, glowEnabled: Boolean) {
        val changed = line !== next
        if (changed) {
            halo = null
            haloWord = null
            line = next
            words = next?.let(::overlayWords).orEmpty()
        }
        val wasMoving = state?.let { it.isPlaying && !it.isBuffering } == true
        val refresh = changed || glow != glowEnabled || offset != offsetMs ||
            clock.isPlaying || wasMoving || state?.positionMs != clock.positionMs
        state = if (words.isEmpty()) null else clock
        offset = offsetMs
        glow = glowEnabled
        if (changed || words.isNotEmpty() && refresh) {
            removeCallbacks(wake)
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val clock = state
        val layout = layout ?: return
        if (!strokeEnabled && clock == null) {
            super.onDraw(canvas)
            return
        }
        val save = canvas.save()
        savedPaint.set(paint)
        try {
            canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
            if (strokeEnabled && strokeWidthPx > 0f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = strokeWidthPx
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = strokeColor
                layout.draw(canvas)
                paint.set(savedPaint)
            }
            paint.color = currentTextColor
            if (clock == null) {
                layout.draw(canvas)
                return
            }
            val now = clock.overlayPosition(offset)
            val index = words.indexOfLast { it.at <= now }
            val word = words.getOrNull(index)
            val fraction = word?.fraction(now) ?: 0f
            val animate = ValueAnimator.areAnimatorsEnabled()
            removeCallbacks(wake)
            if (clock.isPlaying && !clock.isBuffering && isShown) {
                if (animate && word != null && fraction < 1f) postInvalidateOnAnimation()
                else words.getOrNull(index + 1)?.let { next ->
                    overlayDelay(now, next.at, clock.playbackSpeed)?.let { postDelayed(wake, it) }
                }
            }
            paint.alpha = (paint.alpha * 0.62f).toInt()
            layout.draw(canvas)
            if (word == null) return
            val end = if (index == words.lastIndex && fraction == 1f) text.length else word.end
            if (end > layout.text.length || end <= 0) return
            lit.rewind()
            layout.getSelectionPath(0, end, lit)
            paint.color = currentTextColor
            if (glow && animate && fraction > 0f && fraction < 1f) {
                drawHalo(canvas, layout, word, fraction)
            }
            canvas.clipPath(lit)
            if (fraction < 1f && animate) clipProgress(canvas, layout, word, fraction)
            layout.draw(canvas)
        } finally {
            paint.set(savedPaint)
            canvas.restoreToCount(save)
        }
    }

    // Draw a blurred copy of only the active glyphs before clipping the crisp foreground.
    // Reuse the mask for every frame of the word, including pauses and long notes.
    private fun drawHalo(canvas: Canvas, shaped: android.text.Layout, word: OverlayWord, fraction: Float) {
        if (haloWord !== word || haloLayout !== shaped || haloSize != textSize) {
            haloWord = word
            haloLayout = shaped
            haloSize = textSize
            halo = null
            active.rewind()
            shaped.getSelectionPath(word.start, word.end, active)
            val bounds = RectF()
            active.computeBounds(bounds, true)
            val left = kotlin.math.floor(bounds.left)
            val top = kotlin.math.floor(bounds.top)
            val w = kotlin.math.ceil(bounds.right - left).toInt()
            val h = kotlin.math.ceil(bounds.bottom - top).toInt()
            if (w <= 0 || h <= 0 || w.toLong() * h > 1_048_576) return
            val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
            val ink = TextPaint(paint)
            try {
                val buffer = Canvas(mask)
                buffer.translate(-left, -top)
                buffer.clipPath(active)
                paint.clearShadowLayer()
                paint.color = Color.WHITE
                shaped.draw(buffer)
                val shift = IntArray(2)
                val blur = Paint().apply {
                    maskFilter = BlurMaskFilter(overlayGlowRadius(.5f, textSize).coerceIn(1f, 64f), BlurMaskFilter.Blur.NORMAL)
                }
                halo = mask.extractAlpha(blur, shift).apply { density = Bitmap.DENSITY_NONE }
                haloX = left + shift[0]
                haloY = top + shift[1]
            } finally {
                paint.set(ink)
                mask.recycle()
            }
        }
        haloPaint.color = currentTextColor
        haloPaint.alpha = (haloPaint.alpha * 4f * fraction * (1f - fraction)).toInt().coerceIn(0, 255)
        halo?.let { canvas.drawBitmap(it, haloX, haloY, haloPaint) }
    }

    private fun clipProgress(canvas: Canvas, shaped: android.text.Layout, word: OverlayWord, fraction: Float) {
        val first = shaped.getLineForOffset(word.start)
        val last = shaped.getLineForOffset(word.end - 1)
        fun start(row: Int): Float = when {
            row == first -> shaped.getPrimaryHorizontal(word.start)
            shaped.getParagraphDirection(row) < 0 -> shaped.getLineRight(row)
            else -> shaped.getLineLeft(row)
        }
        fun end(row: Int): Float = when {
            row == last && word.end != shaped.getLineEnd(row) -> shaped.getPrimaryHorizontal(word.end)
            shaped.getParagraphDirection(row) < 0 -> shaped.getLineLeft(row)
            else -> shaped.getLineRight(row)
        }
        var total = 0f
        for (row in first..last) total += kotlin.math.abs(end(row) - start(row))
        var remaining = total * fraction
        for (row in first..last) {
            val from = start(row)
            val to = end(row)
            val length = kotlin.math.abs(to - from)
            if (remaining < length) {
                val edge = from + (to - from) * (remaining / length).coerceAtLeast(0f)
                val top = shaped.getLineTop(row).toFloat()
                val bottom = shaped.getLineBottom(row).toFloat()
                if (to < from) canvas.clipOutRect(0f, top, edge, bottom)
                else canvas.clipOutRect(edge, top, shaped.width.toFloat(), bottom)
            }
            remaining -= length
        }
    }
}
