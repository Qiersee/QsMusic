package app.qsmusic.core.data.player

import app.qsmusic.core.model.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SessionStoreTest {
    @get:Rule val dir = TemporaryFolder()
    private val tracks = List(1000) { Track(Source.Local, it.toString(), "Title $it", emptyList(), "Album", null, 200000L) }
    private val initial = SavedSession(tracks, 2, 1000, PlayContext("Test"))
    private fun store() = SessionStore(dir.root)

    @Test fun readsPreviousFormatAndIgnoresUnrelatedProgress() {
        val writer = store()
        writer.save(initial)
        writer.save(initial.copy(index = 42))
        File(dir.root, "last_session.json").writeText(Json.encodeToString(SavedSession.serializer(), initial))
        assertEquals(initial, store().load())
    }

    @Test fun progressChangesDoNotRewriteQueue() {
        val writer = store()
        writer.save(initial)
        val queue = File(dir.root, "last_session.json")
        val saved = queue.readText()
        val moved = initial.copy(index = 3, positionMs = 4000)
        writer.save(moved)
        assertEquals(saved, queue.readText())
        assertTrue(File(dir.root, "last_progress.json").length() in 1L..256L)
        assertEquals(moved, store().load())
        val next = initial.copy(tracks = tracks.reversed())
        writer.save(next)
        assertEquals(next, store().load())
    }

    @Test fun damagedProgressFallsBackToQueue() {
        val writer = store()
        writer.save(initial)
        writer.save(initial.copy(positionMs = 24000))
        File(dir.root, "last_progress.json").writeText("{")
        assertEquals(initial, store().load())
    }
}
