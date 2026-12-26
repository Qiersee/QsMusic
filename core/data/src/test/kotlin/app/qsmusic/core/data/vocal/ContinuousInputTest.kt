package app.qsmusic.core.data.vocal

import androidx.media3.common.C
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class ContinuousInputTest {
    private fun stream() = VocalStream(VocalPcmFormat(48000, 2, C.ENCODING_PCM_16BIT, 4), 0, 0)
    private val dry = VocalMixTarget(false, MixGains.Unity, 0)
    private val wet = VocalMixTarget(true, MixGains(0f, 1f), 1800)

    @Test fun contiguousExternalPacketsStayOnSampleClockUntilFlush() {
        val s = stream()
        repeat(3) { assertTrue(s.offerContinuous(ByteBuffer.allocate(1024 * 4))) }
        repeat(3) { i ->
            assertNotNull(s.nextOutput(dry, 0))
            assertEquals(i * 1024L * 1000000L / 48000, s.outputTimeUs)
            s.commitOutput()
        }
        assertEquals(0L, s.bufferedInputFrames())
        s.flush(false)
        s.offerContinuous(ByteBuffer.allocate(512 * 4))
        assertNotNull(s.nextOutput(dry, 0))
        assertEquals(0L, s.outputTimeUs)
    }

    @Test fun runningMixDoesNotWaitForModelAndColdStartHasDeadline() {
        val s = stream()
        s.flush(false)
        s.offerContinuous(ByteBuffer.allocate(1024))
        assertNotNull(s.nextOutput(wet, 0))
        s.commitOutput()
        s.flush(true)
        s.offerContinuous(ByteBuffer.allocate(1024))
        assertNull(s.nextOutput(wet, 20))
        assertNull(s.nextOutput(wet, 1819))
        assertNotNull(s.nextOutput(wet, 1820))
    }
}
