package app.qsmusic.soloist

import org.junit.Test
import org.junit.Assert.*

class QueueBridgeTest {
    @Test fun onlyExplicitHandoffCanAdmitTheNextTrack() {
        assertTrue(acceptsPlaybackUri("spotify:track:A", "A", null))
        assertFalse(acceptsPlaybackUri("spotify:track:B", "A", null))
        assertTrue(acceptsPlaybackUri("spotify:track:B", "A", "B"))
        assertFalse(acceptsPlaybackUri("spotify:track:C", "A", "B"))
        assertFalse(acceptsPlaybackUri(null, "A", null))
    }

    @Test fun stagesOneTrackNearEnd() {
        val q = QueueBridge()
        assertFalse(q.inspect("b", 12000, true))
        assertTrue(q.inspect("b", 7900, true))
        assertEquals("b", q.response("b", null, false))
        assertNull(q.expected)
        assertNull(q.response("b", "spotify:track:b", false))
        assertEquals("b", q.expected)
        assertNull(q.response("b", null, false))
        assertFalse(q.inspect("b", 1000, true))
    }
    @Test fun respectsManualQueueAndChangedPlan() {
        val q = QueueBridge()
        q.inspect("b", 4000, true)
        assertNull(q.response("b", "spotify:track:other", false))
        assertNull(q.expected)
        assertNull(q.response("b", null, false))
        assertNull(q.response("c", null, false))
        assertNull(q.response("b", "spotify:track:b", false))
        assertEquals("b", q.expected)
    }
    @Test fun noWriteWithoutAction() {
        val q = QueueBridge()
        q.inspect("b", 4000, false)
        assertNull(q.response("b", null, true))
        assertNull(q.expected)
    }
    @Test fun queueClockRejectsFlushAndHandlesWrap() {
        val clock = BufferClock()
        clock.write(9600)
        assertEquals(100L, clock.delayMs(4800, 48000))
        clock.reset()
        assertEquals(0L, clock.delayMs(4800, 48000))
        clock.write(Int.MAX_VALUE)
        clock.write(4801)
        assertEquals(100L, clock.delayMs(Int.MIN_VALUE, 48000))
    }
}
