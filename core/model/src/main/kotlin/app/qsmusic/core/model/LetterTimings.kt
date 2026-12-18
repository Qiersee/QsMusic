package app.qsmusic.core.model

import java.text.BreakIterator
import java.util.Locale

fun supportsLetterWave(word: LyricWord): Boolean =
    word.durationMs > 0 && word.text.length in 1..96 && word.text.any { it.isLetter() } &&
        word.text.all { !it.isLetter() || when (Character.UnicodeScript.of(it.code)) {
            Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK -> true
            else -> false
        } }

fun letterTimings(word: LyricWord): List<LyricWord> {
    val text = word.text
    if (text.length < 2 || !supportsLetterWave(word)) return listOf(word)
    val starts = mutableListOf<Int>()
    val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT)
    boundaries.setText(text)
    var i = boundaries.first()
    while (i != BreakIterator.DONE && i < text.length) {
        val cp = text.codePointAt(i)
        if (Character.isLetter(cp)) starts.add(i)
        i = boundaries.next()
    }
    if (starts.size < 2) return listOf(word)
    starts[0] = 0
    val count = starts.size
    return List(count) { index ->
        val start = word.durationMs * index / count
        val end = word.durationMs * (index + 1) / count
        LyricWord(word.startMs + start, end - start, text.substring(starts[index], starts.getOrNull(index + 1) ?: text.length))
    }
}

// All letters share a bounded lift window. Their highlight still follows the full sung duration.
fun letterLift(elapsedMs: Long, durationMs: Long, fraction: Float): Float {
    if (elapsedMs <= 0L) return 0f
    val window = durationMs.coerceIn(1L, 420L).toFloat()
    if (elapsedMs >= window) return 1f
    val delay = minOf(window * 0.42f, 145f)
    val t = ((elapsedMs - delay * fraction) / (window - delay)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

fun letterLight(elapsedMs: Long, durationMs: Long, index: Int, count: Int): Float {
    if (elapsedMs <= 0L) return 0f
    if (elapsedMs >= durationMs) return 1f
    val span = minOf(2.5f, count * 0.65f)
    val progress = elapsedMs.toFloat() / durationMs
    val t = ((progress * (count - 1 + span) - index) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
