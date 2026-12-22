package app.qsmusic.feature.player

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.supportsLetterWave
import kotlin.math.PI
import kotlin.math.sin

/** UTF-16 boundaries in the displayed text, never synthetic word or line breaks. */
internal data class SungRange(
    val from: Int,
    val until: Int,
    val word: LyricWord,
    val hold: Float,
    val last: Boolean,
)

internal fun sungRanges(line: LyricLine): List<SungRange> {
    if (line.words.isEmpty() || line.text.length > 4096) return emptyList()
    val ranges = ArrayList<SungRange>(line.words.size)
    var cursor = 0
    for (word in line.words) {
        val token = word.text.trim()
        if (token.isEmpty()) continue
        val start = line.text.indexOf(token, cursor)
        if (start < 0 || word.startMs < (ranges.lastOrNull()?.word?.startMs ?: 0L) ||
            word.durationMs !in 0..86_400_000L ||
            word.startMs > Long.MAX_VALUE - 86_400_000L) return emptyList()
        // Invalid timing metadata must not silently drop part of the displayed text.
        if ((cursor until start).any { line.text[it].isLetterOrDigit() }) return emptyList()
        val end = start + token.length
        ranges.add(SungRange(cursor, end, word, holdStrength(word, token), false))
        cursor = end
    }
    if (ranges.isEmpty() || (cursor until line.text.length).any { line.text[it].isLetterOrDigit() }) return emptyList()
    val last = ranges.indexOfLast { it.word.text.any(Char::isLetterOrDigit) }
    if (last >= 0) ranges[last] = ranges[last].copy(last = true)
    ranges[ranges.lastIndex] = ranges.last().copy(until = line.text.length)
    return ranges
}

private fun holdStrength(word: LyricWord, text: String): Float {
    if (word.durationMs < 950L || word.durationMs > 15_000L || text.none(Char::isLetter)) return 0f
    // A timestamp covering an entire phrase is not evidence of a sustained note.
    val limit = if (supportsLetterWave(word)) 14 else 3
    if (text.any(Char::isWhitespace) || text.count(Char::isLetter) > limit) return 0f
    return .58f + .42f * smoothUnit((word.durationMs - 950L) / 1450f)
}

internal fun smoothUnit(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/** All movement uses song time. A pause or a seek produces the same frame at the same position. */
internal fun holdEnvelope(elapsed: Long, duration: Long, final: Boolean): Float {
    if (elapsed <= 0 || duration <= 0) return 0f
    val attack = (duration * .36f).coerceIn(260f, 620f)
    val release = (duration * .31f).coerceIn(290f, 560f)
    val remaining = duration - elapsed + if (final) 220L else 40L
    if (remaining <= 0) return 0f
    return smoothUnit(elapsed / attack) * smoothUnit(remaining / release)
}

/** A small, phase-continuous drift while the note is held, expressed in em. */
internal fun holdDrift(elapsed: Long): Float =
    (.0075 * sin(elapsed * (2 * PI / 530)) + .003 * sin(elapsed * (2 * PI / 323))).toFloat()

internal fun rippleLag(elapsedMs: Float, distance: Int): Float {
    if (distance <= 0 || elapsedMs <= 0 || elapsedMs >= 600) return 0f
    val n = distance.coerceAtMost(5)
    val start = n * 14f
    val t = (elapsedMs - start).coerceAtLeast(0f)
    return n * 2.25f * smoothUnit(t / 155f) * (1f - smoothUnit((t - 110f) / 405f))
}

internal fun interludePulse(fraction: Float, seconds: Float, dot: Int): Float {
    val phase = seconds / 2.5f + fraction * fraction * 1.45f - dot * .12f
    return (.5 - .5 * kotlin.math.cos(phase * 2 * PI)).toFloat()
}

/**
 * Flatten wrapped words onto one reading axis. Pauses get one invisible feather of space so that
 * the last glyph stays bright without illuminating the next one. Short timestamp gaps and overlaps
 * share a boundary, and syllables with identical timestamps share a single advancing edge.
 */
internal class SweepClock(
    ranges: List<SungRange>,
    boundaries: FloatArray,
    feather: Float,
) {
    private val starts: LongArray
    private val ends: LongArray
    private val points: FloatArray
    private val speed: DoubleArray
    private val padding = FloatArray(ranges.size)

    init {
        require(boundaries.size == ranges.size + 1)
        val count = ranges.indices.count { it == 0 || ranges[it].word.startMs != ranges[it - 1].word.startMs }
        starts = LongArray(count)
        ends = LongArray(count)
        points = FloatArray(count + 1)
        points[0] = -feather * .5f
        var gap = 0f
        var i = 0
        for (group in 0 until count) {
            val start = ranges[i].word.startMs
            starts[group] = start
            var end = start
            do {
                val word = ranges[i].word
                end = maxOf(end, start + word.durationMs)
                padding[i++] = gap
            } while (i < ranges.size && ranges[i].word.startMs == start)
            val next = ranges.getOrNull(i)?.word?.startMs
            val joined = next != null && next - end <= 120
            ends[group] = if (joined) requireNotNull(next) else end
            points[group + 1] = boundaries[i] + gap + if (joined) 0f else feather * .5f
            if (!joined) gap += feather
        }
        // Shared tangents soften speed changes without overshooting the next syllable.
        speed = DoubleArray(count + 1)
        var previous = 0.0
        for (g in 0 until count) {
            val duration = ends[g] - starts[g]
            val rate = if (duration > 0) (points[g + 1].toDouble() - points[g]) / duration else 0.0
            if (g == 0) speed[0] = rate
            else if (ends[g - 1] == starts[g] && previous > 0 && rate > 0) {
                speed[g] = 2.0 * previous * rate / (previous + rate)
            }
            previous = rate
        }
        speed[count] = previous
    }

    fun inset(range: Int) = padding[range]

    fun edge(time: Long): Float {
        val group = starts.lyricIndexAt(time)
        if (group < 0) return Float.NEGATIVE_INFINITY
        if (time >= ends[group]) return points[group + 1]
        val duration = ends[group] - starts[group]
        val t = (time - starts[group]).toDouble() / duration
        val distance = points[group + 1].toDouble() - points[group]
        val entry = speed[group] * duration - distance
        val exit = distance - speed[group + 1] * duration
        return (points[group] + t * (distance + (1 - t) * ((1 - t) * entry + t * exit))).toFloat()
    }
}
