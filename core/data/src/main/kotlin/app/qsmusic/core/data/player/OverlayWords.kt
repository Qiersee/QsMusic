package app.qsmusic.core.data.player

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.PlaybackState

internal fun PlaybackState.overlayPosition(offset: Long): Long =
    (if (isBuffering) positionMs else positionNow()) + offset

internal fun overlayDelay(now: Long, next: Long, speed: Float): Long? =
    if (next <= now || speed <= 0f || !speed.isFinite()) null
    else kotlin.math.ceil((next - now) / speed.toDouble()).toLong().coerceAtLeast(1L)

/** UTF-16 offsets into the displayed line. Timings are absolute, never estimated from line length. */
internal data class OverlayWord(val start: Int, val end: Int, val at: Long, val duration: Long) {
    fun fraction(time: Long): Float = ((time - at).toFloat() / duration).coerceIn(0f, 1f)
}

internal fun overlayWords(line: LyricLine): List<OverlayWord> {
    val result = ArrayList<OverlayWord>(line.words.size)
    var cursor = 0
    for (word in line.words) {
        val token = word.text.trim()
        if (token.isEmpty()) continue
        val start = line.text.indexOf(token, cursor)
        if (start < 0 || word.durationMs <= 0 || word.startMs < (result.lastOrNull()?.at ?: 0L))
            return emptyList()
        cursor = start + token.length
        result += OverlayWord(start, cursor, word.startMs, word.durationMs)
    }
    return result
}

// A smooth attack and release keep the halo from flashing at every word boundary.
internal fun overlayGlowRadius(fraction: Float, textSize: Float): Float {
    val t = fraction.coerceIn(0f, 1f)
    val envelope = 4f * t * (1f - t)
    return textSize * 0.29f * envelope
}
