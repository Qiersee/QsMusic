package app.qsmusic.core.data.player

import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.SavedSession
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QueueHistoryTest {
    @get:Rule val dir = TemporaryFolder()
    private val tracks = List(3) { Track(Source.Local, "$it", "Song $it", emptyList(), "", null, 180000L) }
    private fun queue(i: Int) = SavedSession(tracks, 1, 31500L, PlayContext("List $i", sourceId = "$i"))
    private fun store() = QueueHistory(dir.root).apply { open() }

    @Test fun newestEightSurviveRestartAndEvictionRemovesOldFiles() {
        val writer = store()
        val first = writer.change(QueueSnapshot(queue(0)), queue(1)).single()
        for (i in 1..11) writer.change(QueueSnapshot(queue(i)), queue(i + 1))
        val reader = QueueHistory(dir.root)
        val entries = reader.open()
        assertEquals((11 downTo 4).map { "List $it" }, entries.map { it.name })
        assertEquals(9, dir.root.listFiles()!!.size)
        assertNull(reader.read(first.id))
        entries.forEachIndexed { i, entry -> assertEquals(queue(11 - i), reader.read(entry.id)?.session) }
    }

    @Test fun rollbackSwapsCurrentWithoutDuplicatesAndRejectsStaleId() {
        val store = store()
        store.change(QueueSnapshot(queue(0)), queue(1))
        val old = store.change(QueueSnapshot(queue(1)), queue(2)).last()
        val selected = store.read(old.id)!!
        val after = store.change(QueueSnapshot(queue(2)), selected.session)
        assertEquals(listOf("List 2", "List 1"), after.map { it.name })
        assertNull(store.read(old.id))
        assertEquals(queue(2), store.read(after.first().id)?.session)
        assertEquals(listOf("List 0", "List 2"), store.change(selected, queue(1)).map { it.name })
    }

    @Test fun newSongOrMetadataDoesNotCreateAnEntry() {
        val same = queue(0).copy(index = 2, positionMs = 0, tracks = tracks.map { it.copy(title = "New") })
        assertTrue(store().change(QueueSnapshot(queue(0)), same).isEmpty())
    }

    @Test fun clearPreservesOrderDuplicatesSourceAndPosition() {
        val old = QueueSnapshot(queue(0).copy(tracks = listOf(tracks[2], tracks[0], tracks[2])), Source.Qishui, true)
        val item = store().change(old, queue(0).copy(tracks = listOf(tracks[0]), index = 0)).single()
        assertEquals("Song 0", item.song)
        assertEquals(3, item.count)
        assertEquals(old, store().read(item.id))
    }

    @Test fun badSnapshotDoesNotDamageOthers() {
        val writer = store()
        val first = writer.change(QueueSnapshot(queue(0)), queue(1)).single()
        val next = writer.change(QueueSnapshot(queue(1)), queue(2)).first()
        File(dir.root, first.id + ".json").writeText("{")
        assertNull(writer.read(first.id))
        assertEquals(queue(1), writer.read(next.id)?.session)
        assertEquals(listOf(next), QueueHistory(dir.root).open())
    }

    @Test fun largeListAndInvalidIndices() {
        val old = queue(1).copy(tracks = List(2000) { tracks[it % 3] }, index = 1999)
        val writer = store()
        assertTrue(writer.change(QueueSnapshot(old.copy(index = 2000)), queue(2)).isEmpty())
        assertTrue(writer.change(QueueSnapshot(old), queue(2).copy(index = -1)).isEmpty())
        val id = writer.change(QueueSnapshot(old), queue(2)).single().id
        assertEquals(old, store().read(id)?.session)
    }
}
