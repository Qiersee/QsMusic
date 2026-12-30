package app.qsmusic.core.data.alignment

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TemporaryAudioTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun billedWifiDoesNotInheritWifiPermission() {
        val defaults = AlignmentNetwork()
        assertTrue(defaults.allows(isWifi = true, billed = false))
        assertFalse(defaults.allows(isWifi = true, billed = true))
        assertFalse(defaults.allows(isWifi = false, billed = true))
        assertFalse(defaults.allows(isWifi = false, billed = false))
        val metered = AlignmentNetwork(wifi = false, metered = true)
        assertTrue(metered.allows(true, true))
        assertTrue(metered.allows(false, true))
        assertFalse(metered.allows(true, false))
    }

    @Test fun completeBytesAreRewoundAndRemoved() = runBlocking {
        val data = ByteArray(198321) { (it % 231).toByte() }
        val input = data.inputStream()
        TemporaryAudio.use(folder.root) { temp ->
            TemporaryAudio.copy(temp, data.size.toLong(), { true }, {}) { input.read(it) }
            val copy = ByteArray(data.size)
            temp.readFully(copy)
            assertArrayEquals(data, copy)
        }
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun switchingNetworkPreventsSecondRead() = runBlocking {
        var reads = 0
        try {
            TemporaryAudio.use(folder.root) { temp ->
                TemporaryAudio.copy(temp, -1, { reads == 0 }, {}) { reads++; 10 }
            }
            fail()
        } catch (_: AlignmentNetworkDenied) {}
        assertEquals(1, reads)
        assertTrue(folder.root.listFiles()!!.isEmpty())
    }

    @Test fun partialOversizeAndCancelledDoNotPersist() = runBlocking {
        for (size in listOf(0L, 1024L, TemporaryAudio.LIMIT + 1, -1L)) {
            try {
                TemporaryAudio.use(folder.root) { temp ->
                    TemporaryAudio.copy(temp, size, { true }, {}) {
                        if (size == -1L) throw CancellationException()
                        -1
                    }
                }
                fail()
            } catch (_: IOException) {} catch (_: CancellationException) {}
            assertTrue(folder.root.listFiles()!!.isEmpty())
        }
    }

    @Test fun rejectPreviewEvenWithCompleteContentLength() {
        assertFalse(TemporaryAudio.matchesDuration(180000, 30000))
        assertTrue(TemporaryAudio.matchesDuration(180000, 179820))
    }
}
