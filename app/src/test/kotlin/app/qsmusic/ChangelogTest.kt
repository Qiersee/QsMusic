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

    private val lastDay = java.time.LocalDate.of(2027, 1, 7)

    @Test fun afterJanuarySeventhOnlyNormalNotesRemain() {
        run {
            val version = 79L
            for (skip in listOf(true, false)) {
                val config = app.qsmusic.core.model.AppSettings(skipReleaseNotes = skip)
                val route = app.qsmusic.navigation.launchEdition(version, version - 1, config, lastDay.plusDays(1))
                assertFalse(route.special || route.poster)
                assertEquals(!skip, route.notes)
                assertEquals(skip, route.skipped)
                assertFalse(app.qsmusic.navigation.yearEdition(version, lastDay.plusYears(1)))
            }
        }
    }

    @Test fun independentStartupChoicesApplyOnlyToUnseenEditions() {
        for (skipNotes in listOf(false, true)) for (skipPoster in listOf(false, true)) {
            val config = app.qsmusic.core.model.AppSettings(skipReleaseNotes = skipNotes, skipWelcome = skipPoster)
            val first = app.qsmusic.navigation.launchEdition(79L, 78L, config, lastDay)
            assertEquals(!skipNotes, first.notes)
            assertEquals(!skipPoster, first.poster)
            assertEquals(skipPoster && skipNotes, first.skipped)
            val seen = app.qsmusic.navigation.launchEdition(79L, 79L, config, lastDay)
            assertFalse(seen.notes || seen.poster)
            val ordinary = app.qsmusic.navigation.launchEdition(80L, 79L, config, lastDay)
            assertFalse(ordinary.poster)
            assertEquals(!skipNotes, ordinary.notes)
        }
    }

    @Test fun welcomeOnlyAccompaniesTheDesignatedEdition() {
        assertTrue(app.qsmusic.navigation.yearEdition(79, lastDay))
        assertFalse(app.qsmusic.navigation.yearEdition(80, lastDay))
        assertFalse(app.qsmusic.navigation.yearEdition(78, lastDay))
    }

    @Test fun newYearHasTranslatedActionAndCurrentOfflineNotes() {
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val files = File("../feature/settings/src/main/res").walkTopDown().filter { it.name == "new_year.xml" }.toList()
        assertEquals(10, files.size)
        for (file in files) {
            val items = parser.parse(file).getElementsByTagName("string")
            val label = (0 until items.length).map { items.item(it) }
                .single { it.attributes.getNamedItem("name").nodeValue == "celebrate_2027" }.textContent
            assertTrue(file.path, label.isNotBlank())
            if (file.parentFile?.name == "values-zh") assertEquals("出发！", label)
        }
        val notes = File("src/main/res/raw/release_notes.txt").readText()
        assertEquals("新年快乐！🎉", notes.lineSequence().first())
        assertFalse(notes.contains("庆祝！"))
        for (label in listOf("Hi-Res", "玻璃透明度", "显示内容", "手动搜索")) {
            assertTrue(label, notes.contains(label))
        }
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
        assertTrue(notes.contains("待播清单"))
        assertTrue(notes.contains("逐字歌词记忆"))
        assertTrue(notes.contains("酷狗音乐"))
        assertTrue(notes.contains("悬浮歌词"))
        assertTrue(notes.contains("歌词设置"))
        assertEquals(28, notes.lineSequence().count { it.startsWith("- ") })
    }
}
