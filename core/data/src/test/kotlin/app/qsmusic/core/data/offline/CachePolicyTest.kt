package app.qsmusic.core.data.offline

import app.qsmusic.core.data.alignment.Timings
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CachePolicyTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 60 * DAY_MS
    private val uuid = "11345678-1234-1234-1234-123456789abc"
    private fun sample(name: String, time: Long, value: String = "abcd") =
        File(temp.root, name).apply {
            parentFile.mkdirs()
            writeText(value)
            assertTrue(setLastModified(time))
        }

    @Test fun expiryHonorsExactBoundaryAndNever() {
        assertEquals(listOf(7, 15, 30, 0), CacheAge.entries.map { it.days })
        for (age in CacheAge.entries) {
            val cutoff = retentionCutoff(age, now, false, CacheGroup.Audio)
            assertEquals(if (age.days == 0) 0L else now - age.days * DAY_MS, cutoff)
            assertFalse(evictAudio(cutoff, cutoff, false, false))
            assertFalse(evictAudio(0, cutoff, false, false))
            assertEquals(age.days != 0, evictAudio(1, cutoff, false, false))
        }
    }

    @Test fun pressurePreservesRecentAudioAndManualCopies() {
        val cutoff = retentionCutoff(CacheAge.Never, now, true, CacheGroup.Audio)
        assertEquals(now - DAY_MS, cutoff)
        assertEquals(Long.MAX_VALUE, retentionCutoff(CacheAge.Month, now, true, CacheGroup.Images))
        assertEquals(now - DAY_MS, retentionCutoff(CacheAge.Never, now, false, CacheGroup.Temporary))
        assertFalse(evictAudio(now - 3000, cutoff, false, false))
        assertFalse(evictAudio(1, cutoff, true, false))
        assertTrue(evictAudio(1, cutoff, false, false))
    }

    @Test fun explicitClearAllowsManualButNeverBusy() {
        assertTrue(evictAudio(now, Long.MAX_VALUE, true, false))
        assertFalse(evictAudio(1, Long.MAX_VALUE, false, true))
        assertFalse(evictAudio(1, Long.MAX_VALUE, true, true))
        assertEquals("qq:ab@cd/ef", audioTrackKey("qq/ab@cd/ef@Lossless"))
    }

    @Test fun keepsUserAndAccountBuckets() {
        listOf("tracks:Local:123", "likes:QQ:123", "lists:QQ:123", "recent", "unknown").forEach {
            assertFalse(isRebuildableBucket(it))
        }
        assertTrue(isRebuildableBucket("tracks:QQ:123:a"))
        assertTrue(isRebuildableBucket("recommend:QQ:123"))
    }

    @Test fun onlyGeneratedTimingFilesAreDisposable() {
        fun timing(letter: String, generated: Boolean) = sample(letter.repeat(64) + ".json", DAY_MS,
            Json.encodeToString(Timings.serializer(), Timings(generated, "signature", emptyList())))
        val automatic = timing("a", true)
        val manual = timing("b", false)
        val old = sample("c".repeat(64) + ".json", DAY_MS, """{"signature":"old","rows":[]}""")
        val bad = sample("d".repeat(64) + ".json", DAY_MS, "{}")
        val other = sample("cover.json", DAY_MS, automatic.readText())
        assertEquals(automatic.length(), CacheFiles.timingBytes(temp.root, null))
        assertEquals(0L, CacheFiles.timingBytes(temp.root, Long.MAX_VALUE))
        assertFalse(automatic.exists())
        assertTrue(listOf(manual, old, bad, other).all(File::exists))
    }

    @Test fun abandonedFilesAreRestrictedToKnownPathsAndPriorProcess() {
        val part = sample("downloads/$uuid.part", DAY_MS)
        val out = sample("downloads/$uuid.out", DAY_MS)
        val log = sample("logs/QsMusic-log-20261211-012345.txt", DAY_MS)
        val recent = sample("album-543.tmp", now - DAY_MS)
        val scratch = sample("soloist123.gz", DAY_MS)
        val keep = listOf("downloads/song.part", "downloads/$uuid.mp3", "covers/$uuid.part",
            "album.tmp", "logs/note.txt", "user.json").map { sample(it, DAY_MS) } +
            sample("album123.tmp", now)
        assertEquals(setOf(log, recent, scratch), CacheFiles.leftovers(temp.root, now, setOf(uuid)).toSet())
        val all = CacheFiles.leftovers(temp.root, now, emptySet())
        assertEquals(setOf(part, out, log, recent, scratch), all.toSet())
        assertEquals(recent.length(), CacheFiles.account(all, now - DAY_MS))
        assertEquals(listOf(recent), CacheFiles.leftovers(temp.root, now, emptySet()))
        assertTrue(keep.all(File::exists))
    }
}
