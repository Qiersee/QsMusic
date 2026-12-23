package app.qsmusic.soloist

import org.junit.Assert.assertEquals
import org.junit.Test

class BufferClockTest {
    @Test
    fun reportsExactDelayWithinBufferRange() {
        val clock = BufferClock()
        clock.write(48_000) // 1000ms written at 48kHz
        assertEquals(200L, clock.delayMs(head = 38_400, rate = 48_000))
    }

    @Test
    fun clampsModerateOvershootInsteadOfDroppingToZero() {
        val clock = BufferClock()
        clock.write(48_000)
        // 600ms queued (> 500ms) should clamp to 500ms instead of jumping to 0ms
        assertEquals(500L, clock.delayMs(head = 19_200, rate = 48_000))
    }

    @Test
    fun ignoresWraparoundWhenHeadExceedsWritten() {
        val clock = BufferClock()
        clock.write(1000)
        assertEquals(0L, clock.delayMs(head = 2000, rate = 48_000))
    }
}
