package app.qsmusic.feature.settings

import org.junit.Assert.*
import org.junit.Test

class SettingMatchesTest {
    private val layout = SearchPath(SearchPage.Lyrics, "歌词 › 排版")
    private val font = SearchPath(SearchPage.Font, "字体与缩放 › 歌词", 1)
    private val display = SearchPath(SearchPage.Lyrics, "歌词 › 显示", 2)
    private val rows = listOf(
        SearchOption("pause", "暂停时自动隐藏播放控件", listOf("暂停隐藏"), listOf(display)),
        SearchOption("scale", "歌词缩放", listOf("歌词大小"), listOf(layout, font)),
        SearchOption("gap", "歌词行距", listOf("歌词间距", "字距"), listOf(layout, font)),
        SearchOption("other", "歌词行距", emptyList(), listOf(SearchPath(SearchPage.Overlay, "悬浮歌词"))),
    )
    private fun search(query: String) = searchOptions(rows, searchTokens(query))

    @Test fun explicitPathWinsWithoutDuplicatingSharedValues() {
        assertEquals(layout, search("歌词缩放").single().path)
        assertEquals(font, search("字体  缩放").first().path)
        assertEquals(1, search("歌词").count { it.option.key == "scale" })
    }
    @Test fun sameLabelInDifferentScopesIsNotDeduplicated() {
        assertEquals(listOf("gap", "other"), search("歌词行距").map { it.option.key })
    }
    @Test fun matchesByNamePrecedeParentAndAliases() {
        assertEquals("scale", search("歌词").first().option.key)
        assertEquals(display, search("歌词 暂停").single().path)
        assertEquals("歌词间距", search("歌词间距").single().alias)
        assertTrue(search("歌词 音质").isEmpty())
        assertTrue(search("  ").isEmpty())
    }
    @Test fun emphasisMapsToOriginalTextAndMergesOverlappingRanges() {
        assertEquals(listOf(0..1, 3..4), matchedRanges("字体与缩放", searchTokens("字体 缩放")))
        assertEquals(listOf(0..3), matchedRanges("播放控件", searchTokens("播放 播放控件")))
        assertEquals(listOf(0..1, 3..4), matchedRanges("ＥＱ EQ", searchTokens("eq")))
        assertEquals(listOf(0..1), matchedRanges("e\u0301galiseur", searchTokens("É")))
        assertEquals(listOf(2..3), matchedRanges("🎵歌词", searchTokens("歌词")))
        assertEquals(emptyList<IntRange>(), matchedRanges("歌词", searchTokens(".*")))
    }
    @Test fun indexGrowthDoesNotChangeExactMatches() {
        val many = rows + List(300) { SearchOption("new$it", "设置 $it", emptyList(), listOf(layout)) }
        assertEquals("pause", searchOptions(many, searchTokens("暂停")).first().option.key)
    }
}
