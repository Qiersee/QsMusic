package app.qsmusic.feature.settings

import java.text.Normalizer
import java.util.Locale

/** Stable per preference, not per route. Different scopes must have different keys. */
internal data class SearchOption(
    val key: String, val title: String, val aliases: List<String>, val paths: List<SearchPath>,
)
internal data class SearchPath(val page: SearchPage, val label: String, val tab: Int = 0)
internal data class SearchHit(val option: SearchOption, val path: SearchPath, val score: Int, val alias: String?)
enum class SearchPage { Lyrics, Font, Audio, Model, Style, Player, Motion, Overlay, Offline, About }

private fun fold(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
private val spaces = Regex("\\s+")
internal fun searchTokens(query: String) = fold(query).trim().split(spaces).filter { it.isNotBlank() }.distinct()

/** Map matches back to the original UTF-16 offsets, even for full-width text and accents. */
internal fun matchedRanges(text: String, words: List<String>): List<IntRange> {
    if (text.isEmpty() || words.isEmpty()) return emptyList()
    val boundaries = java.text.BreakIterator.getCharacterInstance(Locale.ROOT)
    boundaries.setText(text)
    val starts = mutableListOf<Int>()
    val ends = mutableListOf<Int>()
    val normalized = StringBuilder()
    var start = boundaries.first()
    while (true) {
        val end = boundaries.next()
        if (end == java.text.BreakIterator.DONE) break
        val cluster = fold(text.substring(start, end))
        normalized.append(cluster)
        repeat(cluster.length) { starts += start; ends += end }
        start = end
    }
    val marks = BooleanArray(text.length)
    words.filter { it.isNotEmpty() }.forEach { word ->
        var i = normalized.indexOf(word)
        while (i >= 0) {
            marks.fill(true, starts[i], ends[i + word.length - 1])
            i = normalized.indexOf(word, i + 1)
        }
    }
    return buildList {
        var i = 0
        while (i < marks.size) {
            if (!marks[i]) { i++; continue }
            val first = i
            while (i < marks.size && marks[i]) i++
            add(first until i)
        }
    }
}

internal fun searchOptions(options: List<SearchOption>, words: List<String>): List<SearchHit> {
    if (words.isEmpty()) return emptyList()
    return options.mapNotNull { opt ->
        val title = fold(opt.title)
        val aliases = opt.aliases.map(::fold)
        opt.paths.mapNotNull path@{ path ->
            val label = fold(path.label)
            var score = 0
            var alias: String? = null
            for (word in words) {
                val matching = aliases.indexOfFirst { word in it }
                score += when {
                    word == title -> 120
                    title.startsWith(word) -> 80
                    word in title -> 60
                    matching >= 0 -> {
                        if (word !in label) alias = opt.aliases[matching]
                        if (aliases[matching] == word) 45 else 30
                    }
                    word in label -> 10
                    else -> return@path null
                }
                // Use an explicitly named parent to break a tie between two routes.
                if (label.startsWith(word)) score++
            }
            SearchHit(opt, path, score, alias)
        }.maxByOrNull { it.score }
    }.sortedByDescending { it.score }
}
