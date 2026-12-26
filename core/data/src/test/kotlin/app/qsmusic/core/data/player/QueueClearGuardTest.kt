package app.qsmusic.core.data.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class QueueClearGuardTest {

    private data class FakeItem(val instanceId: Int, val key: String, val title: String)

    private class FakeQueueController(
        initial: List<FakeItem>,
        startIndex: Int,
        var isPlaying: Boolean = false,
        var positionMs: Long = 42_000L,
        var lyricOffsetMs: Long = 350L,
        override var isConnected: Boolean = true,
        override var canEditQueue: Boolean = true,
    ) : QueueEditTarget {
        val items = initial.toMutableList()
        override var currentIndex: Int = startIndex
        override var queueVersion: Long = 1L
        var removeRangeCalls = 0
        var removeAtCalls = 0
        var refreshCalls = 0
        var throwOnSecondRange = false
        var onBeforeRemove: (() -> Unit)? = null

        val currentItem: FakeItem? get() = items.getOrNull(currentIndex)

        override fun currentItemKeys(): List<String> = items.map { it.key }

        fun snapshot(): QueueClearSnapshot {
            val cur = items.getOrNull(currentIndex)
            return QueueClearSnapshot(
                itemKeys = currentItemKeys(),
                currentIndex = currentIndex,
                currentItemKey = cur?.key.orEmpty(),
                currentTitle = cur?.title.orEmpty(),
                queueVersion = queueVersion,
            )
        }

        fun advancePosition(ms: Long) {
            positionMs += ms
        }

        fun switchTo(index: Int) {
            currentIndex = index
            queueVersion++
        }

        fun insertAt(index: Int, item: FakeItem) {
            items.add(index, item)
            if (index <= currentIndex) currentIndex++
            queueVersion++
        }

        fun move(from: Int, to: Int) {
            val moved = items.removeAt(from)
            items.add(to, moved)
            currentIndex = when {
                currentIndex == from -> to
                from < currentIndex && to >= currentIndex -> currentIndex - 1
                from > currentIndex && to <= currentIndex -> currentIndex + 1
                else -> currentIndex
            }
            queueVersion++
        }

        fun replaceCurrent(item: FakeItem) {
            items[currentIndex] = item
            queueVersion++
        }

        override fun removeRange(fromIndex: Int, toIndexExclusive: Int) {
            onBeforeRemove?.invoke()
            removeRangeCalls++
            if (throwOnSecondRange && removeRangeCalls == 2) {
                throw IllegalStateException("Simulated IPC failure")
            }
            for (i in (toIndexExclusive - 1) downTo fromIndex) {
                removeAt(i)
            }
        }

        override fun removeAt(index: Int) {
            removeAtCalls++
            items.removeAt(index)
            if (index < currentIndex) currentIndex--
            else if (index == currentIndex) currentIndex = -1
            queueVersion++
        }

        override fun refreshState() {
            refreshCalls++
        }
    }

    @Test
    fun pausedMiddleTrackPreservesExactInstancePositionAndPauseState() {
        val a = FakeItem(1, "netease:1", "Alpha")
        val b = FakeItem(2, "netease:2", "Quiet")
        val c = FakeItem(3, "netease:3", "Gamma")
        val controller = FakeQueueController(listOf(a, b, c), startIndex = 1, isPlaying = false, positionMs = 73_500L)
        val snap = controller.snapshot()

        val outcome = QueueClearExecutor().execute(snap, controller)

        assertEquals(QueueClearOutcome.Cleared(removedCount = 2), outcome)
        assertEquals(1, controller.items.size)
        assertEquals(0, controller.currentIndex)
        assertSame(b, controller.currentItem)
        assertFalse(controller.isPlaying)
        assertEquals(73_500L, controller.positionMs)
        assertEquals(350L, controller.lyricOffsetMs)
        assertEquals(1, controller.refreshCalls)
    }

    @Test
    fun headAndTailPositionsRetainCorrectTrack() {
        val a = FakeItem(1, "k:a", "A")
        val b = FakeItem(2, "k:b", "B")
        val c = FakeItem(3, "k:c", "C")

        val head = FakeQueueController(listOf(a, b, c), startIndex = 0)
        assertEquals(QueueClearOutcome.Cleared(2), QueueClearExecutor().execute(head.snapshot(), head))
        assertSame(a, head.currentItem)
        assertEquals(1, head.removeRangeCalls) // only tail range needed

        val tail = FakeQueueController(listOf(a, b, c), startIndex = 2)
        assertEquals(QueueClearOutcome.Cleared(2), QueueClearExecutor().execute(tail.snapshot(), tail))
        assertSame(c, tail.currentItem)
        assertEquals(1, tail.removeRangeCalls) // only head range needed
    }

    @Test
    fun duplicateTracksRetainOnlyCurrentInstance() {
        val a1 = FakeItem(10, "netease:same", "Same")
        val b = FakeItem(20, "netease:other", "Other")
        val a2 = FakeItem(30, "netease:same", "Same")

        // Current is the SECOND instance of "Same" (index 2)
        val controller = FakeQueueController(listOf(a1, b, a2), startIndex = 2)
        val outcome = QueueClearExecutor().execute(controller.snapshot(), controller)

        assertEquals(QueueClearOutcome.Cleared(2), outcome)
        assertEquals(1, controller.items.size)
        assertSame(a2, controller.currentItem)
    }

    @Test
    fun emptyOrSingleItemQueueDoesNothing() {
        val empty = FakeQueueController(emptyList(), startIndex = -1)
        assertEquals(QueueClearOutcome.NothingToClear, QueueClearExecutor().execute(empty.snapshot(), empty))
        assertEquals(0, empty.removeAtCalls)

        val single = FakeQueueController(listOf(FakeItem(1, "k:1", "Only")), startIndex = 0)
        assertEquals(QueueClearOutcome.NothingToClear, QueueClearExecutor().execute(single.snapshot(), single))
        assertEquals(0, single.removeAtCalls)
    }

    @Test
    fun normalPositionProgressDoesNotInvalidateSnapshot() {
        val controller = FakeQueueController(
            listOf(FakeItem(1, "k:1", "A"), FakeItem(2, "k:2", "B")),
            startIndex = 0,
            isPlaying = true,
        )
        val snap = controller.snapshot()
        controller.advancePosition(15_000L)

        assertTrue(snap.isStillValid(controller.currentItemKeys(), controller.currentIndex, controller.queueVersion))
        assertEquals(QueueClearOutcome.Cleared(1), QueueClearExecutor().execute(snap, controller))
    }

    @Test
    fun switchInsertReorderReplaceOrDuplicateSwapInvalidatesSnapshot() {
        val base = {
            FakeQueueController(
                listOf(FakeItem(1, "k:a", "A"), FakeItem(2, "k:b", "B"), FakeItem(3, "k:a", "A")),
                startIndex = 1,
            )
        }

        // Switch
        val c1 = base(); val s1 = c1.snapshot(); c1.switchTo(2)
        assertEquals(QueueClearOutcome.Stale, QueueClearExecutor().execute(s1, c1))
        assertEquals(0, c1.removeAtCalls)

        // Insert
        val c2 = base(); val s2 = c2.snapshot(); c2.insertAt(0, FakeItem(4, "k:d", "D"))
        assertEquals(QueueClearOutcome.Stale, QueueClearExecutor().execute(s2, c2))
        assertEquals(0, c2.removeAtCalls)

        // Reorder
        val c3 = base(); val s3 = c3.snapshot(); c3.move(0, 1)
        assertEquals(QueueClearOutcome.Stale, QueueClearExecutor().execute(s3, c3))
        assertEquals(0, c3.removeAtCalls)

        // Duplicate swap preserving key list ["k:a","k:b","k:a"] and currentIndex=1, still caught by queueVersion!
        val c4 = base(); val s4 = c4.snapshot(); c4.move(0, 2); c4.move(1, 0)
        assertEquals(QueueClearOutcome.Stale, QueueClearExecutor().execute(s4, c4))
        assertEquals(0, c4.removeAtCalls)

        // Replace current track
        val c5 = base(); val s5 = c5.snapshot(); c5.replaceCurrent(FakeItem(9, "k:z", "Z"))
        assertEquals(QueueClearOutcome.Stale, QueueClearExecutor().execute(s5, c5))
        assertEquals(0, c5.removeAtCalls)
    }

    @Test
    fun rapidDoubleSubmitOnlyInvokesControllerOnce() {
        val inFlight = AtomicBoolean(false)
        val executor = QueueClearExecutor(inFlight)
        val controller = FakeQueueController(
            listOf(FakeItem(1, "k:1", "A"), FakeItem(2, "k:2", "B"), FakeItem(3, "k:3", "C")),
            startIndex = 1,
        )
        val snap = controller.snapshot()
        var secondOutcome: QueueClearOutcome? = null
        controller.onBeforeRemove = {
            if (secondOutcome == null) {
                secondOutcome = executor.execute(snap, controller)
            }
        }

        val firstOutcome = executor.execute(snap, controller)

        assertEquals(QueueClearOutcome.Cleared(2), firstOutcome)
        assertEquals(QueueClearOutcome.AlreadyInFlight, secondOutcome)
        assertEquals(2, controller.removeAtCalls)
    }

    @Test
    fun disconnectedOrNonEditableControllerIsUnavailableWithoutMutation() {
        val disconnected = FakeQueueController(
            listOf(FakeItem(1, "k:1", "A"), FakeItem(2, "k:2", "B")),
            startIndex = 0,
            isConnected = false,
        )
        assertEquals(QueueClearOutcome.Unavailable, QueueClearExecutor().execute(disconnected.snapshot(), disconnected))
        assertEquals(0, disconnected.removeAtCalls)

        val locked = FakeQueueController(
            listOf(FakeItem(1, "k:1", "A"), FakeItem(2, "k:2", "B")),
            startIndex = 0,
            canEditQueue = false,
        )
        assertEquals(QueueClearOutcome.Unavailable, QueueClearExecutor().execute(locked.snapshot(), locked))
        assertEquals(0, locked.removeAtCalls)
    }

    @Test
    fun midRemovalFailureRefreshesRealQueueAndReportsRemaining() {
        val controller = FakeQueueController(
            listOf(FakeItem(1, "k:1", "A"), FakeItem(2, "k:2", "B"), FakeItem(3, "k:3", "C")),
            startIndex = 1,
        ).apply { throwOnSecondRange = true }
        val snap = controller.snapshot()

        val outcome = QueueClearExecutor().execute(snap, controller)

        assertEquals(QueueClearOutcome.Failed(remainingCount = 2), outcome)
        assertEquals(1, controller.refreshCalls)
        assertEquals(listOf("k:1", "k:2"), controller.currentItemKeys())
    }
}
