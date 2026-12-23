package app.qsmusic.soloist

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Test
import org.junit.Assert.*

class FramesTest {
    private fun header(n: Int) = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        .put("SQPCH".toByteArray()).putInt(8, n).array()

    @Test fun acceptsFloatFormat() { assertEquals(12, Frames.length(header(12), 32)) }

    @Test fun rejectsInvalidFrameSizes() {
        for (n in listOf(-1, 7, Int.MAX_VALUE))
            assertThrows(IllegalArgumentException::class.java) { Frames.length(header(n), 65536) }
    }

    @Test fun rejectsInvalidMagic() {
        assertThrows(IllegalArgumentException::class.java) { Frames.length(ByteArray(12), 65536) }
    }

    @Test fun clocksAndEndOfTrack() {
        assertEquals(1200L, Frames.position(5000, 1000, 4800, 3000))
        assertEquals(1000L, Frames.position(5000, 1000, 5100, 3000))
        assertEquals(3000L, Frames.position(5000, 2990, 4900, 3000))
    }

    @Test fun formatReadsLegacyAndFloatingPointStreams() {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(44100).putInt(2).putInt(2)
        assertEquals(PcmFormat(44100, 2, 16), Frames.format(buf, 8))
        assertEquals(PcmFormat(44100, 2, 32), Frames.format(buf, 12))
        buf.putInt(4, 1).putInt(8, 1)
        assertEquals(2, Frames.format(buf, 12).frameBytes)
    }

    @Test fun invalidPcmIsRejected() {
        val buf = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(48000).putInt(2).putInt(4)
        assertThrows(IllegalStateException::class.java) { Frames.format(buf, 12) }
        buf.putInt(4, 0)
        assertThrows(IllegalArgumentException::class.java) { Frames.format(buf, 8) }
    }

    @Test fun interruptedWriteIsNotAnAudioFailure() {
        assertFalse(Frames.writeCompleted(0, false))
        assertFalse(Frames.writeCompleted(64, false))
        assertTrue(Frames.writeCompleted(64, true))
        assertThrows(IllegalStateException::class.java) { Frames.writeCompleted(0, true) }
    }
}
