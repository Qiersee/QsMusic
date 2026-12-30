package app.qsmusic.core.data.alignment

import app.qsmusic.core.model.*

internal data class Boundary(val text: String, val start: Long, val end: Long)

/** Use original lyrics only. A Japanese translation does not make the song Japanese. */
fun Lyrics.supportsKanaReadings(): Boolean = lines.any { Timing.hasKana(it.text) } &&
    (lines.size <= 800 || lines.asSequence().map { it.text }.distinct().take(801).count() <= 800)

internal object Timing {
    private val han = Regex("""\p{sc=Han}""")
    private val latin = Regex("""[A-Za-z]+(?:['’][A-Za-z]+)*""")
    fun sameRecording(a: Track, b: Track): Boolean =
        a.durationMs > 0 && b.durationMs > 0 && kotlin.math.abs(a.durationMs - b.durationMs) <= 1500 &&
            a.title.isNotBlank() && a.title.trim().equals(b.title.trim(), true) &&
            a.artists.any { first -> first.name.isNotBlank() &&
                b.artists.any { second -> first.name.trim().equals(second.name.trim(), true) } }

    fun hasKana(text: String) = text.any { it in 'ぁ'..'ゖ' || it in 'ァ'..'ヺ' }
    fun hasHan(text: String) = han.containsMatchIn(text)
    fun model(text: String) = when {
        hasKana(text) -> null
        han.containsMatchIn(text) -> AlignmentModel.Mandarin
        latin.containsMatchIn(text) -> AlignmentModel.English
        else -> null
    }

    fun tokens(text: String, model: AlignmentModel) =
        (if (model == AlignmentModel.Mandarin) han else latin).findAll(text).toList()

    fun words(text: String, model: AlignmentModel, boundaries: List<Boundary>): List<LyricWord> {
        val parts = tokens(text, model)
        if (parts.isEmpty() || parts.size != boundaries.size) return emptyList()
        var previous = -1L
        return parts.mapIndexed { i, part ->
            val b = boundaries[i]
            if (b.end <= b.start || b.start < previous ||
                !b.text.equals(part.value.replace('’', '\''), ignoreCase = true)) return emptyList()
            previous = b.end
            val from = if (i == 0) 0 else part.range.first
            val until = parts.getOrNull(i + 1)?.range?.first ?: text.length
            LyricWord(b.start, b.end - b.start, text.substring(from, until))
        }
    }
}
