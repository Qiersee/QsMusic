package app.qsmusic.core.data.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleShuffleTest {
    @Test fun outputFallbackDoesNotRetryStreamFailures() {
        assertEquals(true, isOutputFailure(5001))
        assertEquals(true, isOutputFailure(5002))
        assertEquals(false, isOutputFailure(2000))
        assertEquals(false, isOutputFailure(4003))
    }

    @Test fun keepsCurrentOccurrenceAndEveryOtherQueueSlotExactlyOnce() {
        for (size in listOf(1, 2, 10, 1950)) for (current in listOf(0, size / 2, size - 1)) {
            val indices = listOf(current) + shuffledTail(size, current, kotlin.random.Random(4))
            assertEquals(current, indices.first())
            assertEquals((0 until size).toList(), indices.sorted())
        }
    }
}
