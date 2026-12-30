package app.qsmusic.core.data.alignment

import app.qsmusic.core.data.offline.CacheFiles
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LyricMemoriesTest {
    @get:Rule val folder = TemporaryFolder()
    private val track = Track(Source.Local, "2", "春日", listOf(Artist("1", "Cloud")), "Morning", null, 30100L)
    private val timing = Timings(true, "v1", listOf(
        TimedRow(120, 200, "春", listOf(TimedPart(120, 200, "春")), "Spring", null)
    ), track.recordingInfo(1000))
    private fun save(name: Char, value: Timings) = File(folder.root, name.toString().repeat(64) + ".json").apply {
        writeText(Json.encodeToString(value))
    }

    @Test fun countsMatchCacheWithoutImportedLyrics() = runBlocking {
        val song = save('a', timing)
        val manual = save('b', timing.copy(generated = false, recording = null))
        val row = LyricMemories(folder.root).list { emptySequence() }.single()
        assertEquals(song.length(), row.bytes)
        assertEquals(row.bytes, CacheFiles.timingBytes(folder.root, null))
        assertEquals(1, row.words)
        assertEquals(1, row.translations)
        assertTrue(row.matches("春日"))
        assertTrue(row.matches(" cloud "))
        assertTrue(row.matches("morn"))
        assertFalse(row.matches("missing"))
        assertTrue(manual.exists())
    }

    @Test fun selectedSnapshotCannotDeleteNewerTimingOrImport() = runBlocking {
        val store = LyricMemories(folder.root)
        val keep = save('a', timing)
        val remove = save('b', timing)
        val changed = save('c', timing)
        val imported = save('d', timing)
        val chosen = store.list { emptySequence() }.filter { it.id != keep.name }
        save('c', timing.copy(signature = "v2"))
        save('d', timing.copy(generated = false))
        assertEquals(setOf(remove.name), store.remove(chosen))
        assertFalse(remove.exists())
        assertTrue(keep.exists() && changed.exists() && imported.exists())
        assertEquals(2, store.list { emptySequence() }.size)
    }

    @Test fun legacyResolvesFromLocalHistoryWithoutWritingFile() = runBlocking {
        val hash = MessageDigest.getInstance("SHA-256").digest(track.key.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(folder.root, hash + ".json")
        val data = Json.encodeToString(timing.copy(recording = null))
        file.writeText(data)
        val store = LyricMemories(folder.root)
        val unknown = store.list { emptySequence() }.single()
        assertTrue(unknown.matches("春"))
        val known = store.list { sequenceOf(track) }.single()
        assertEquals(track.title, known.title)
        assertEquals(0L, known.savedAt)
        assertEquals(data, file.readText())
    }

    @Test fun bulkClearRefreshesVersionAndPreservesImports() {
        val version = CacheFiles.timingVersion.value
        save('e', timing)
        val imported = save('f', timing.copy(generated = false))
        assertEquals(0L, CacheFiles.timingBytes(folder.root, Long.MAX_VALUE))
        assertTrue(CacheFiles.timingVersion.value > version)
        assertTrue(imported.exists())
    }
}
