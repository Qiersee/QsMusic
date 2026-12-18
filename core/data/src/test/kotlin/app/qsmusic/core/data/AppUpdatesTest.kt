package app.qsmusic.core.data

import org.junit.Assert.*
import org.junit.Test
import app.qsmusic.core.data.update.UpdateChecker

class AppUpdatesTest {
    @Test fun handlesPublishedVersionAndIgnoresInvalidMirrorTags() {
        assertTrue(UpdateChecker.isNewerRelease("0.1.2.b10", "0.1.2.b9"))
        assertFalse(UpdateChecker.isNewerRelease("0.1.2.b9", "0.1.2.b10"))
        assertFalse(UpdateChecker.isNewerRelease("0.1.2.b10", "0.1.2.b10"))
        assertNull(UpdateChecker.mirror("""{"tag":"0.1.2.b10/other"}"""))
        val release = UpdateChecker.mirror("""{"version":"0.1.2.b10","url":"https://example.org"}""")
        assertEquals("https://github.com/Qiersee/QsMusic/releases/tag/0.1.2.b10", release?.link)
    }

    @Test fun ranksBetaNumbersAndIgnoresDrafts() {
        val releases = """[{"tag_name":"0.1.0.b2"},{"tag_name":"v0.1.0.b10","prerelease":true,"body":"Changes"},
            {"tag_name":"0.1.0","draft":true},{"tag_name":"unknown"}]"""
        val next = AppUpdates.select(releases, "0.1.0.b3")!!
        assertEquals("Changes", next.notes)
        assertEquals("https://github.com/Qiersee/QsMusic/releases/tag/v0.1.0.b10", next.link)
        assertNull(AppUpdates.select(releases, "0.1.0.b10"))
        assertNull(AppUpdates.select(releases, "0.1.0"))
    }

    @Test fun stableOutranksBetaOfSameVersion() {
        val releases = """[{"tag_name":"0.1.0.b3"},{"tag_name":"0.1.0"}]"""
        assertEquals("0.1.0", AppUpdates.select(releases, "0.1.0.b3")?.tag)
        assertNull(AppUpdates.select(releases, "0.2.0.b1"))
    }

    @Test fun feedMatchesOnlyProjectReleases() {
        val feed = """<feed>
            <entry><link rel="alternate" href="https://github.com/Qiersee/QsMusic/releases/tag/0.1.0.b3"/></entry>
            <entry><link href="https://github.com/other/app/releases/tag/9.9.9"/></entry>
            <entry><link href="https://github.com/Qiersee/QsMusic/releases/tag/0.1.0.b2"/></entry>
        </feed>"""
        assertEquals("0.1.0.b3", AppUpdates.selectFeed(feed, "0.1.0.b2")?.tag)
        assertNull(AppUpdates.selectFeed(feed, "0.1.0.b3"))
    }

    @Test fun invalidResponseDoesNotReportUpToDate() {
        for (body in listOf("[]", "{}", "invalid", """[{"tag_name":"0.1.0.b3/other"}]""")) {
            assertTrue(runCatching { AppUpdates.select(body, "0.1.0.b2") }.isFailure)
        }
    }
}
