package app.qsmusic.core.data.player

import android.animation.ValueAnimator
import android.content.Context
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

    fun sync(next: LyricLine?, clock: PlaybackState, offsetMs: Long, glowEnabled: Boolean) {
        val changed = line !== next
        if (changed) {
            line = next
            words = next?.let(::overlayWords).orEmpty()
        }
        val wasMoving = state?.let { it.isPlaying && !it.isBuffering } == true
        val refresh = changed || glow != glowEnabled || offset != offsetMs ||
            clock.isPlaying || wasMoving || state?.positionMs != clock.positionMs
        state = if (words.isEmpty()) null else clock
        offset = offsetMs
        glow = glowEnabled
        if (changed || words.isNotEmpty() && refresh) invalidate()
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
            val now = clock.positionNow() + offset
            val index = words.indexOfLast { it.at <= now }
            val word = words.getOrNull(index)
            val fraction = word?.fraction(now) ?: 0f
            val animate = ValueAnimator.areAnimatorsEnabled()
            val moving = clock.isPlaying && !clock.isBuffering && animate && isShown
            paint.alpha = (paint.alpha * 0.62f).toInt()
            layout.draw(canvas)
            if (word == null) return
            val end = if (index == words.lastIndex && fraction == 1f) text.length else word.end
            if (end > layout.text.length || end <= 0) return
            lit.rewind()
            layout.getSelectionPath(0, end, lit)
            canvas.clipPath(lit)
            if (fraction < 1f && animate) {
                val row = layout.getLineForOffset(word.start)
                val last = layout.getLineForOffset(word.end - 1)
                val rtl = layout.getParagraphDirection(row) < 0
                if (row == last) {
                    val x0 = layout.getPrimaryHorizontal(word.start)
                    val x1 = if (word.end == layout.getLineEnd(row)) {
                        if (rtl) layout.getLineLeft(row) else layout.getLineRight(row)
                    } else layout.getPrimaryHorizontal(word.end)
                    val edge = x0 + (x1 - x0) * fraction
                    val bottom = layout.getLineBottom(row).toFloat()
                    val top = layout.getLineTop(row).toFloat()
                    if (rtl) canvas.clipOutRect(0f, top, edge, bottom)
                    else canvas.clipOutRect(edge, top, width.toFloat(), bottom)
                }
                if (moving) postInvalidateOnAnimation()
            }
            paint.color = currentTextColor
            // Keep the original shadow on the prefix and light only the active word.
            val radius = if (glow && animate) overlayGlowRadius(fraction, textSize) else 0f
            if (radius > 0f) {
                active.rewind()
                layout.getSelectionPath(word.start, word.end, active)
                if (word.start > 0) {
                    val prefix = canvas.save()
                    canvas.clipOutPath(active)
                    layout.draw(canvas)
                    canvas.restoreToCount(prefix)
                }
                canvas.clipPath(active)
                paint.setShadowLayer(radius, 0f, 0f, currentTextColor)
            }
            layout.draw(canvas)
        } finally {
            paint.set(savedPaint)
            canvas.restoreToCount(save)
        }
    }
}
