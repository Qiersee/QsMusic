package app.qsmusic

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class ChangelogTest {
    @Test fun newInstallAndUpgradeShowNotesOncePerVersion() {
        assertEquals(78L, app.qsmusic.navigation.pendingChangelog(78, 0))
        assertEquals(78L, app.qsmusic.navigation.pendingChangelog(78, 77))
        assertEquals(0L, app.qsmusic.navigation.pendingChangelog(78, 78))
        assertEquals(0L, app.qsmusic.navigation.pendingChangelog(77, 78))
    }

    @Test fun standaloneChangelogLabelsInEveryLanguage() {
        val dir = File("../feature/settings/src/main/res")
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = dir.walkTopDown().filter { it.name == "release_highlights.xml" }.toList()
        assertEquals(10, files.size)
        for (file in files) {
            val xml = parser.parse(file)
            assertEquals(0, xml.getElementsByTagName("string-array").length)
            val strings = xml.getElementsByTagName("string")
            val keys = (0 until strings.length).map { i ->
                val element = strings.item(i)
                assertTrue(file.path, element.textContent.isNotBlank())
                element.attributes.getNamedItem("name").nodeValue
            }
            assertEquals(file.path, setOf("close_changelog", "dim_single_track", "full_changelog", "about_changelog"), keys.toSet())
            assertEquals(file.path, keys.size, keys.distinct().size)
        }
    }

    @Test fun changelogIsAvailableOffline() {
        val notes = File("src/main/res/raw/release_notes.txt").readText()
        assertTrue(notes.contains("播放列表回退"))
        assertTrue(notes.contains("记忆逐字歌词配置"))
        assertTrue(notes.contains("日语注音"))
        assertTrue(notes.contains("悬浮歌词"))
        assertTrue(notes.contains("设置搜索"))
        assertEquals(39, notes.lineSequence().count { it.startsWith("- ") })
    }
}
