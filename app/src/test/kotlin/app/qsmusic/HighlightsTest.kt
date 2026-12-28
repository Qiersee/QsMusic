package app.qsmusic

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class HighlightsTest {
    @Test fun sixHighlightsWithOnlyOneSubtitleInEveryLanguage() {
        val dir = File("../feature/settings/src/main/res")
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = dir.walkTopDown().filter { it.name == "release_highlights.xml" }.toList()
        assertEquals(10, files.size)
        for (file in files) {
            val xml = parser.parse(file)
            val items = xml.getElementsByTagName("item")
            assertEquals(file.path, 9, items.length)
            for (i in 0 until items.length) assertTrue(file.path, items.item(i).textContent.isNotBlank())
            if (file.parentFile.name == "values-zh") {
                assertEquals(listOf(
                    "更多可选音效，音效强度加强", "支持倍速播放与变调", "添加音乐到歌单时可选更多平台",
                    "缓存管理", "全方位性能优化", "更多细节优化与问题修复", "点击前往查看完整更新日志",
                ), (1..7).map { items.item(it).textContent })
            }
            val strings = xml.getElementsByTagName("string")
            val keys = (0 until strings.length).map { i ->
                val element = strings.item(i)
                assertTrue(file.path, element.textContent.isNotBlank())
                element.attributes.getNamedItem("name").nodeValue
            }
            assertEquals(file.path, setOf("dim_single_track", "full_changelog", "about_changelog"), keys.toSet())
            assertEquals(file.path, keys.size, keys.distinct().size)
        }
    }

    @Test fun changelogIsAvailableOffline() {
        val notes = File("src/main/res/raw/release_notes.txt").readText()
        assertTrue(notes.contains("音效与原声试听"))
        assertTrue(notes.contains("随倍速变调"))
        assertTrue(notes.contains("其他平台"))
        assertTrue(notes.contains("缓存管理"))
        assertTrue(notes.contains("动态封面与持续播放"))
        assertEquals(72, notes.lineSequence().count { it.startsWith("- ") })
    }
}
