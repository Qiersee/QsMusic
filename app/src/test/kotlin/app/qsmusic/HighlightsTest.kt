package app.qsmusic

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class HighlightsTest {
    @Test fun fourteenPairsInEveryLanguage() {
        val dir = File("../feature/settings/src/main/res")
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = dir.walkTopDown().filter { it.name == "release_highlights.xml" }.toList()
        assertEquals(10, files.size)
        for (file in files) {
            val xml = parser.parse(file)
            val items = xml.getElementsByTagName("item")
            assertEquals(file.path, 30, items.length)
            for (i in 0 until items.length) assertTrue(file.path, items.item(i).textContent.isNotBlank())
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
        assertTrue(notes.contains("自动音质") || notes.contains("「自动」音质"))
        assertTrue(notes.contains("在「关于」中新增「更新日志」"))
        assertTrue(notes.contains("普通提示默认停留 3 秒"))
        assertTrue(notes.contains("https://github.com/cwuom/NeriPlayer"))
        assertTrue(notes.contains("https://github.com/feice11/mochi-compose"))
    }
}
