package app.qsmusic.core.data.library

import app.qsmusic.core.data.local.LocalPlaylistStore
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryStorageTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun corruptPlaylistCannotBeOverwritten() {
        val file = temp.newFile("local_playlists.json")
        file.writeText("[broken")
        val store = LocalPlaylistStore(temp.root)
        assertTrue(runCatching { store.create("next") }.exceptionOrNull() is IOException)
        assertEquals("[broken", file.readText())
        assertEquals(0, store.version.value)
    }

    @Test fun failedWritePreservesLastCommittedSnapshot() {
        val store = LocalPlaylistStore(temp.root)
        val playlist = store.create("original")
        val file = File(temp.root, "local_playlists.json")
        assertTrue(file.renameTo(File(temp.root, "saved")))
        assertTrue(file.mkdir())
        File(file, "block").writeText("occupied")
        assertTrue(runCatching { store.rename(playlist.id, "changed") }.isFailure)
        assertEquals(listOf(playlist), store.playlists())
        assertEquals(1, store.version.value)
    }

    @Test fun localEditsSurviveReloadAndDeduplicateBySource() {
        val store = LocalPlaylistStore(temp.root)
        val id = store.create("a").id
        val song = Track(Source.Local, "1", "a", emptyList(), "", null, 100)
        store.addTrack(id, song)
        store.addTrack(id, song)
        val other = song.copy(source = Source.QQ)
        store.addTrack(id, other)
        store.rename(id, "b")
        val reloaded = LocalPlaylistStore(temp.root)
        assertEquals(listOf(other, song), reloaded.tracks(id))
        assertNotEquals(other.key, song.key)
        assertEquals("b", reloaded.playlists().single().name)
        assertTrue(reloaded.removeTrack(id, song))
        assertEquals(listOf(other), LocalPlaylistStore(temp.root).tracks(id))
        assertTrue(reloaded.delete(id))
        assertFalse(LocalPlaylistStore(temp.root).hasAny())
    }

    @Test fun brokenInputAndInvalidCoverLeaveOldFileIntact() = runBlocking {
        val old = temp.newFile("old.jpg").apply { writeText("keep") }
        val stream = object : InputStream() {
            var remaining = 100000
            override fun read(): Int = if (remaining-- > 0) 1 else throw IOException("interrupted")
        }
        assertTrue(runCatching { stageCover(temp.root, { stream }) {} }.isFailure)
        assertTrue(runCatching { stageCover(temp.root, { byteArrayOf(1).inputStream() }) { error("invalid") } }.isFailure)
        assertEquals(listOf(old), temp.root.listFiles()!!.toList())
        assertEquals("keep", old.readText())
    }

    @Test fun samplingBoundsTheLongestEdgeEvenForPanoramas() {
        for (edge in listOf(1, 639, 640, 1279, 1280, 8000, 65536, Int.MAX_VALUE)) {
            val sample = coverSampleSize(edge, 1, 640)
            assertTrue(edge / sample < 1280)
            if (edge >= 640) assertTrue(edge / sample >= 640)
            assertEquals(sample, coverSampleSize(1, edge, 640))
        }
    }
}
