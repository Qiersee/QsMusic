package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReorderPolicyTest {

    @Test
    fun singleOrEmptyListExposesNoReorderActions() {
        assertFalse(reorderCapabilities(0, 0).hasAnyMove)
        assertFalse(reorderCapabilities(0, 1).hasAnyMove)
        assertNull(computeMoveTarget(0, 1, -1))
        assertNull(computeMoveTarget(0, 1, +1))
    }

    @Test
    fun headAndTailOmitOutOfBoundsDirection() {
        val head = reorderCapabilities(0, 3)
        assertFalse(head.canMoveEarlier)
        assertTrue(head.canMoveLater)
        assertNull(computeMoveTarget(0, 3, -1))
        assertEquals(1, computeMoveTarget(0, 3, +1))

        val mid = reorderCapabilities(1, 3)
        assertTrue(mid.canMoveEarlier)
        assertTrue(mid.canMoveLater)
        assertEquals(0, computeMoveTarget(1, 3, -1))
        assertEquals(2, computeMoveTarget(1, 3, +1))

        val tail = reorderCapabilities(2, 3)
        assertTrue(tail.canMoveEarlier)
        assertFalse(tail.canMoveLater)
        assertEquals(1, computeMoveTarget(2, 3, -1))
        assertNull(computeMoveTarget(2, 3, +1))
    }

    @Test
    fun focusAndPlayingInstanceTrackAccuratelyAcrossDuplicates() {
        // Queue [A(0), B(1), A(2)], playing index 1 (B), move A(2) up to 1 -> [A(0), A(1), B(2)]
        assertEquals(1, indexAfterSingleMove(trackedIndex = 2, from = 2, to = 1)) // moved A follows to 1
        assertEquals(2, indexAfterSingleMove(trackedIndex = 1, from = 2, to = 1)) // playing B shifts to 2
        assertEquals(0, indexAfterSingleMove(trackedIndex = 0, from = 2, to = 1)) // first A unaffected

        // Move playing B(2) up to 0 -> [B(0), A(1), A(2)]
        assertEquals(0, indexAfterSingleMove(trackedIndex = 2, from = 2, to = 0))
        assertEquals(1, indexAfterSingleMove(trackedIndex = 0, from = 2, to = 0))
    }
}
