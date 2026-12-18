package app.qsmusic.core.data.offline

import org.junit.Assert.*
import org.junit.Test

class DownloadRangeTest {
    @Test fun acceptsConsecutiveChunks() {
        val first = checkedRange("bytes 0-99/150", 0, -1)
        assertEquals(100L, first.endExclusive)
        assertEquals(150L, checkedRange("bytes 100-149/150", first.endExclusive, first.total).endExclusive)
    }

    @Test fun rejectsRepeatedMissingOrInconsistentChunks() {
        for (header in listOf(null, "bytes 0-99/150", "bytes 101-149/150", "bytes 100-99/150",
            "bytes 100-150/150", "bytes 100-149/151", "bytes 100-149/*")) {
            assertTrue(runCatching { checkedRange(header, 100, 150) }.isFailure)
        }
    }
}
