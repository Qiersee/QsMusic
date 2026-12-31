package app.qsmusic.core.designsystem.component

import org.junit.Assert.*
import org.junit.Test

class TransportMotionTest {
    @Test fun skipMovesOneSlotAndRestoresBothTriangles() {
        for (slot in 0..1) {
            assertEquals(triangleCenter(slot, 0f), triangleCenter(slot - 1, 1f), .001f)
            assertEquals(1f, triangleScale(slot, 0f), .001f)
            assertEquals(1f, triangleScale(slot - 1, 1f), .001f)
        }
        assertEquals(0f, triangleScale(1, 1f), .001f)
        assertEquals(0f, triangleScale(-1, 0f), .001f)
        assertTrue(triangleCenter(0, .5f) in 12f..14f)
    }

    @Test fun playAndPauseMeetAtMinimumThenSettle() {
        assertEquals(1f, playbackScale(0f), .001f)
        assertTrue(playbackScale(.26f) < .15f)
        assertTrue(playbackScale(.73f) > 1f)
        assertEquals(1f, playbackScale(1f), .001f)
    }


    @Test fun arrowsOvershootOnceAndSettle() {
        assertTrue(triangleCenter(0, .74f) > 17f)
        assertTrue(triangleScale(-1, .78f) > 1f)
        assertTrue(playbackScale(.88f) < 1f)
    }
}
