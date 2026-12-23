package app.qsmusic.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricLineBreakerTest {

    // 简单等宽测量：中文字符 20px，ASCII/空格 10px
    private fun measure(text: String, from: Int, until: Int): Float {
        var w = 0f
        for (i in from until until) {
            val c = text[i]
            w += if (c.code > 0x2E80) 20f else 10f
        }
        return w
    }

    @Test
    fun fitsOnSingleLineDoesNotBreak() {
        val text = "我曾经跨过山和大海"
        val res = LyricLineBreaker.layout(text, 220f, { a, b -> measure(text, a, b) })
        assertFalse(res.broken)
        assertEquals(text, res.displayText)
    }

    @Test
    fun longChineseLyricWithSpacePrefersBreakingAtSpace() {
        val text = "我曾经跨过山和大海 也穿过人山人海"
        // 总宽约 16*20 + 10 = 330，单行限宽 220：左半 180px，右半 140px
        val dict = setOf(1, 3, 5, 7, 9, 10, 11, 13, 15)
        val res = LyricLineBreaker.layout(
            text = text,
            maxWidth = 220f,
            measure = { a, b -> measure(text, a, b) },
            dictWordBoundaries = dict,
        )
        assertTrue(res.broken)
        assertEquals("我曾经跨过山和大海\n也穿过人山人海", res.displayText)
        // 空格原地替换为 '\n'，原文索引保持严格对应
        assertEquals(0, res.startMap[0])
        assertEquals(10, res.startMap[10])
        assertEquals(text.length, res.endMap[text.length])
    }

    @Test
    fun chineseWithoutSpaceRespectsWordBoundariesAndNeverSplitsWord() {
        val text = "你在我心里面一直都没有离开过"
        // 词边界：你|在|我|心里面|一直|都|没有|离开|过
        val dict = setOf(1, 2, 3, 6, 8, 9, 11, 13)
        // 每字 20px，总宽 280px，限宽 180px（每行最多 9 字）
        val res = LyricLineBreaker.layout(
            text = text,
            maxWidth = 180f,
            measure = { a, b -> measure(text, a, b) },
            dictWordBoundaries = dict,
        )
        assertTrue(res.broken)
        val lines = res.displayText.split('\n')
        assertEquals(2, lines.size)
        // 断点必须落在 dict 词边界上，不能把「心里面」「一直」「没有」「离开」拆开
        assertTrue("Expected break at word boundary, got: ${res.displayText}", lines[0].length in dict)
        assertFalse(lines[0].endsWith("一") && lines[1].startsWith("直"))
        assertFalse(lines[0].endsWith("没") && lines[1].startsWith("有"))
        assertFalse(lines[0].endsWith("离") && lines[1].startsWith("开"))
        // 非空格插入 '\n' 时映射精确跳过换行符
        val cut = lines[0].length
        assertEquals(cut, res.endMap[cut])
        assertEquals(cut + 1, res.startMap[cut])
    }

    @Test
    fun englishLyricNeverSplitsWordsAndBalances() {
        val text = "Look at the stars look how they shine for you"
        val res = LyricLineBreaker.layout(text, 260f, { a, b -> measure(text, a, b) })
        assertTrue(res.broken)
        val lines = res.displayText.split('\n')
        assertEquals(2, lines.size)
        // 两行长度差应控制在合理均衡范围内，且所有单词完整
        assertTrue(kotlin.math.abs(lines[0].length - lines[1].length) <= 8)
        assertEquals(text, lines.joinToString(" "))
    }

    @Test
    fun longLyricWithMultipleSpacesWrapsIntoBalancedThreeLinesAtSpaces() {
        val text = "如果有一天 我回到从前 回到最原始的我"
        val res = LyricLineBreaker.layout(text, 150f, { a, b -> measure(text, a, b) })
        assertTrue(res.broken)
        assertEquals("如果有一天\n我回到从前\n回到最原始的我", res.displayText)
    }

    @Test
    fun keepsClosingPunctuationAttachedToPreviousLine() {
        val text = "其实我很想念你，只是没勇气说出口"
        val dict = setOf(2, 3, 4, 6, 7, 10, 11, 13, 14, 16)
        val res = LyricLineBreaker.layout(text, 200f, { a, b -> measure(text, a, b) }, dictWordBoundaries = dict)
        assertTrue(res.broken)
        val lines = res.displayText.split('\n')
        assertEquals("其实我很想念你，", lines[0])
        assertEquals("只是没勇气说出口", lines[1])
    }
}
