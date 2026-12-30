package app.qsmusic.feature.player

import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import java.util.Locale
import app.qsmusic.core.data.lyrics.lyricScript
import app.qsmusic.core.data.lyrics.withScript
import app.qsmusic.core.model.LyricScriptTarget
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.Assert.*
import org.junit.Test

class LyricOptionsTest {
    @Test fun conversionStaysOnUntilDisabledAndRestartsInAppLanguage() {
        val initial = app.qsmusic.core.model.AppSettings()
        assertFalse(initial.convertLyricScript)
        assertNull(lyricScript(Locale.CHINA, LyricScriptTarget.Off))
        for (target in LyricScriptTarget.entries.filterNot { it == LyricScriptTarget.Off }) {
            val hidden = initial.copy(showLyricOptions = false, showTranslation = false, lyricScriptTarget = target)
            assertTrue(hidden.convertLyricScript)
            assertFalse(hidden.showTranslation)
            val off = hidden.copy(lyricScriptTarget = hidden.lyricScriptTarget.toggled())
            assertFalse(off.convertLyricScript)
            assertEquals(LyricScriptTarget.AppLanguage, off.lyricScriptTarget.toggled())
        }
    }
    @Test fun kanaOptionRequiresInstalledModelAndJapaneseSource() {
        fun song(text: String, translation: String? = null) =
            Lyrics(listOf(LyricLine(0, 1000, text, translation = translation)), false)
        assertTrue(app.qsmusic.core.model.AppSettings().showLyricOptions)
        assertFalse((null as Lyrics?).kanaAvailable(true))
        assertFalse(song("風の音").kanaAvailable(false))
        assertFalse(song("风声", "風の音").kanaAvailable(true))
        assertFalse(song("Song").kanaAvailable(true))
        assertTrue(song("風の音").kanaAvailable(true))
        assertTrue(song("カタカナ").kanaAvailable(true))
    }

    @Test fun explicitTargetsOverrideLanguageWithoutChangingTheDefault() {
        for (locale in listOf(Locale.US, Locale.TAIWAN, Locale.CHINA)) {
            assertEquals("Traditional-Simplified", lyricScript(locale, LyricScriptTarget.Simplified))
            assertEquals("Simplified-Traditional", lyricScript(locale, LyricScriptTarget.Traditional))
            assertEquals(lyricScript(locale), lyricScript(locale, LyricScriptTarget.AppLanguage))
        }
        assertEquals(LyricScriptTarget.Off, app.qsmusic.core.model.AppSettings().lyricScriptTarget)
    }

    @Test fun lyricScaleAppliesToMainAndSupplementaryTextExactlyOnce() {
        val base = Density(2f, 1f)
        for (ratio in listOf(.8f, 1f, 1.35f, 2f)) {
            with(LyricDensity(base, ratio)) {
                for (size in listOf(16.sp, 18.sp, 29.sp)) {
                    assertEquals(size.value * 2f * ratio, size.toPx(), .001f)
                    assertEquals(size.value, size.toDp().toSp().value, .001f)
                }
            }
        }
    }

    @Test fun scriptFollowsAppLanguageAndRegion() {
        assertEquals("Traditional-Simplified", lyricScript(Locale.forLanguageTag("zh-Hans")))
        assertEquals("Simplified-Traditional", lyricScript(Locale.forLanguageTag("zh-Hant")))
        assertEquals("Simplified-Traditional", lyricScript(Locale.TAIWAN))
        assertEquals("Simplified-Traditional", lyricScript(Locale.forLanguageTag("zh-HK")))
        assertNull(lyricScript(Locale.JAPANESE))
    }

    @Test fun phraseConversionKeepsWordPositionsAndOriginalData() {
        val line = LyricLine(100, 900, "頭髮 頭", listOf(
            LyricWord(100, 300, "頭"), LyricWord(400, 100, "髮"), LyricWord(500, 500, "頭"),
        ), "風聲")
        val lyrics = Lyrics(listOf(line), true)
        val converted = lyrics.withScript { it.replace("頭髮", "头发").replace("風聲", "风声") }
        val result = converted.lines.single()
        assertEquals("头发 頭", result.text)
        assertEquals("风声", result.translation)
        assertEquals(listOf("头", "发", "頭"), result.words.map { it.text })
        assertEquals(line.words.map { it.startMs to it.durationMs }, result.words.map { it.startMs to it.durationMs })
        assertEquals("頭髮 頭", lyrics.lines.first().text)
    }

    @Test fun japaneseReadingKeysAndOptionalTranslations() {
        val sample = LyricLine(0, 1000, "風の音", translation = " ")
        val source = Lyrics(listOf(sample), false)
        assertFalse(source.hasTranslation())
        assertEquals(sample.text, source.withScript { it.replace("風", "风") }.lines.first().text)
        assertTrue(Lyrics(listOf(sample, sample.copy(translation = "风声")), false).hasTranslation())
    }

    @Test fun upcomingBlurIsStrongerAndBounded() {
        assertEquals(0f, lyricDepthDp(0, true), 0f)
        for (i in 1..5) {
            assertTrue(lyricDepthDp(i, true) > lyricDepthDp(i, false))
            assertTrue(lyricDepthDp(i, true) > lyricDepthDp(i - 1, true))
        }
        assertEquals(lyricDepthDp(5, true), lyricDepthDp(300, true), 0f)
    }
}
