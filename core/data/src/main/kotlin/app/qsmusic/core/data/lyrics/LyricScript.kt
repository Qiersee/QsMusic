package app.qsmusic.core.data.lyrics

import android.icu.text.Transliterator
import app.qsmusic.core.model.LyricScriptTarget
import app.qsmusic.core.model.Lyrics
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun lyricScript(locale: Locale, target: LyricScriptTarget = LyricScriptTarget.AppLanguage): String? = when {
    target == LyricScriptTarget.Off -> null
    target == LyricScriptTarget.Simplified -> "Traditional-Simplified"
    target == LyricScriptTarget.Traditional -> "Simplified-Traditional"
    locale.language != "zh" -> null
    locale.script == "Hant" || (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO")) ->
        "Simplified-Traditional"
    else -> "Traditional-Simplified"
}

private fun String.hasKana() = any { it in '\u3040'..'\u30ff' || it in '\uff66'..'\uff9f' }

// Convert the whole phrase before splitting it at original word boundaries. The source is never edited.
fun Lyrics.withScript(convert: (String) -> String): Lyrics {
    fun render(text: String) = if (text.hasKana()) text else convert(text)
    return copy(lines = lines.map { line ->
        val text = render(line.text)
        val translation = line.translation?.let(::render)
        if (text == line.text) line.copy(translation = translation)
        else {
            var start = 0
            val mapped = line.words.map { word ->
                val index = line.text.indexOf(word.text, start)
                if (index < 0 || text.length != line.text.length) word.copy(text = render(word.text))
                else {
                    start = index + word.text.length
                    word.copy(text = text.substring(index, start))
                }
            }
            line.copy(text = text, words = mapped, translation = translation)
        }
    })
}

/** Never mutate cached lyrics. Keep the converter local to this worker. */
suspend fun Lyrics.convertedScript(script: String): Lyrics? = withContext(Dispatchers.Default) {
    try {
        val converter = Transliterator.getInstance(script)
        withScript { converter.transliterate(it) }
    } catch (_: RuntimeException) {
        null
    }
}
