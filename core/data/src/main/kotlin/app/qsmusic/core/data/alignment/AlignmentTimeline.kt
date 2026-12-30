package app.qsmusic.core.data.alignment

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.Lyrics
import kotlin.math.roundToLong

/** Convert acoustic units back to original text without moving any measured onset. */
internal object AlignmentTimeline {
    fun hasAnchors(lines: List<LyricLine>) = lines.any { it.startMs > 0 } &&
        lines.all { it.startMs in 0..Int.MAX_VALUE.toLong() } &&
        lines.zipWithNext().all { (a, b) -> a.startMs <= b.startMs }

    fun words(
        text: String, ends: IntArray, active: IntArray, first: Int,
        startsMs: IntArray, endsMs: IntArray, duration: Long,
    ): List<LyricWord> {
        val result = ArrayList<LyricWord>(active.size)
        var from = 0
        for (i in active.indices) {
            val start = startsMs[first + i].toLong()
            val end = minOf(endsMs[first + i].toLong(), duration)
            if (start < 0 || end <= start) return emptyList()
            val next = active.getOrNull(i + 1)
            val until = if (next == null) text.length else ends[next - 1]
            val slice = text.substring(from, until)
            from = until
            val prev = result.lastOrNull()
            if (prev != null) {
                if (start < prev.startMs) return emptyList()
                if (start == prev.startMs) {
                    // A skipped aside can share a frame with the sung word.
                    result[result.lastIndex] = prev.copy(
                        text = prev.text + slice, durationMs = maxOf(prev.durationMs, end - start),
                    )
                    continue
                }
                if (prev.startMs + prev.durationMs > start) {
                    result[result.lastIndex] = prev.copy(durationMs = start - prev.startMs)
                }
            }
            result.add(LyricWord(start, end - start, slice))
        }
        return result
    }

    private fun validWords(line: LyricLine, duration: Long): Boolean {
        if (line.words.isEmpty()) return false
        var previousEnd = 0L
        for (word in line.words) {
            if (word.startMs !in previousEnd until duration ||
                word.durationMs !in 1..(duration - word.startMs)) return false
            previousEnd = word.startMs + word.durationMs
        }
        return line.words.joinToString("") { it.text } == line.text
    }

    /** Only adjust the line clock between measured anchors. Never interpolate syllables. */
    fun reconcile(
        original: List<LyricLine>, predicted: List<LyricLine>, timed: Boolean, duration: Long,
    ): List<LyricLine>? {
        if (duration <= 0 || predicted.size != original.size) return null
        val anchors = original.mapIndexed { i, line ->
            val candidate = if (validWords(line, duration)) line else predicted[i]
            if (candidate.text != line.text || !validWords(candidate, duration)) null else {
                val start = candidate.words.first().startMs
                val last = candidate.words.last()
                line.copy(startMs = start, durationMs = last.startMs + last.durationMs - start, words = candidate.words)
            }
        }
        val indices = anchors.indices.filter { anchors[it] != null }
        // A few chance matches should not replace a complete transcript. LRC can retain more line-only rows.
        val requiredRatio = if (timed) 10 else 4
        if (indices.isEmpty() || indices.size * requiredRatio < original.count { it.text.isNotBlank() }) return null
        if (indices.zipWithNext().any { (a, b) -> anchors[a]!!.startMs > anchors[b]!!.startMs }) return null

        val result = ArrayList<LyricLine>(original.size)
        var cursor = 0
        fun shift(index: Int) = anchors[index]!!.startMs - original[index].startMs
        for ((i, line) in original.withIndex()) {
            val anchor = anchors[i]
            if (anchor != null) {
                result.add(anchor)
                cursor++
                continue
            }
            val before = indices.getOrNull(cursor - 1)
            val after = indices.getOrNull(cursor)
            val ceiling = after?.let { anchors[it]!!.startMs } ?: duration
            val floor = result.lastOrNull()?.startMs ?: 0L
            val start = if (timed) {
                val delta = when {
                    before == null -> shift(requireNotNull(after))
                    after == null -> shift(before)
                    else -> {
                        val span = original[after].startMs - original[before].startMs
                        val progress = if (span > 0) (line.startMs - original[before].startMs).toDouble() / span
                            else (i - before).toDouble() / (after - before)
                        shift(before) + ((shift(after) - shift(before)) * progress).roundToLong()
                    }
                }
                if (i == 0 && line.startMs == 0L) 0L else line.startMs + delta
            } else {
                // No LRC reference. Use a detected phrase or a boundary of known audio,
                // never spread missing words evenly over a passage.
                val guess = predicted[i]
                if (guess.durationMs > 0 && guess.startMs in floor..ceiling) guess.startMs
                else result.lastOrNull()?.endMs ?: 0L
            }.coerceIn(floor, minOf(ceiling, duration - 1))
            val length = if (timed) line.durationMs else predicted[i].durationMs
            result.add(line.copy(startMs = start, durationMs = length.coerceIn(0, ceiling - start), words = emptyList()))
        }
        return result
    }

    fun restore(original: Lyrics, rows: List<LyricLine>): Lyrics? {
        if (rows.none { it.words.isNotEmpty() }) return null
        if (rows.zipWithNext().any { (a, b) -> a.startMs > b.startMs }) return null
        if (rows.any { line ->
            line.startMs < 0 || line.durationMs !in 0..(Long.MAX_VALUE - line.startMs) ||
                line.words.isNotEmpty() && (!validWords(line, line.endMs) || line.words.first().startMs < line.startMs)
        }) return null
        return original.copy(lines = rows, isWordSynced = true, untimed = false)
    }
}
