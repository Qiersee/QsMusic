package app.qsmusic.core.data.player

import java.util.concurrent.atomic.AtomicBoolean

data class QueueClearSnapshot(
    val itemKeys: List<String>,
    val currentIndex: Int,
    val currentItemKey: String,
    val currentTitle: String,
    val queueVersion: Long,
) {
    val removeCount: Int get() = (itemKeys.size - 1).coerceAtLeast(0)

    fun isStillValid(
        liveKeys: List<String>,
        liveIndex: Int,
        liveVersion: Long,
    ): Boolean {
        if (itemKeys.size < 2) return false
        if (currentIndex !in itemKeys.indices) return false
        if (liveVersion != queueVersion) return false
        if (liveIndex != currentIndex) return false
        if (liveKeys.size != itemKeys.size) return false
        if (liveKeys != itemKeys) return false
        return liveKeys.getOrNull(liveIndex) == currentItemKey
    }
}

sealed interface QueueClearOutcome {
    data class Cleared(val removedCount: Int) : QueueClearOutcome
    data object Stale : QueueClearOutcome
    data object Unavailable : QueueClearOutcome
    data object NothingToClear : QueueClearOutcome
    data object AlreadyInFlight : QueueClearOutcome
    data class Failed(val remainingCount: Int) : QueueClearOutcome
}

interface QueueEditTarget {
    val isConnected: Boolean
    val canEditQueue: Boolean
    val queueVersion: Long
    val currentIndex: Int
    fun currentItemKeys(): List<String>

    fun removeRange(fromIndex: Int, toIndexExclusive: Int) {
        for (i in (toIndexExclusive - 1) downTo fromIndex) {
            removeAt(i)
        }
    }

    fun removeAt(index: Int)

    fun refreshState() {}
}

class QueueClearExecutor(
    private val inFlight: AtomicBoolean = AtomicBoolean(false),
) {
    fun tryAcquire(): Boolean = inFlight.compareAndSet(false, true)
    fun release() { inFlight.set(false) }

    fun executeLocked(
        snapshot: QueueClearSnapshot,
        target: QueueEditTarget,
    ): QueueClearOutcome {
        if (!target.isConnected || !target.canEditQueue) return QueueClearOutcome.Unavailable
        val liveKeys = target.currentItemKeys()
        val liveIndex = target.currentIndex
        val liveVersion = target.queueVersion
        if (liveKeys.size < 2 || liveIndex !in liveKeys.indices) {
            return if (snapshot.itemKeys.size < 2 || snapshot.currentIndex !in snapshot.itemKeys.indices) {
                QueueClearOutcome.NothingToClear
            } else {
                QueueClearOutcome.Stale
            }
        }
        if (!snapshot.isStillValid(liveKeys, liveIndex, liveVersion)) {
            return QueueClearOutcome.Stale
        }

        val count = liveKeys.size
        val keepIndex = liveIndex
        return try {
            if (keepIndex + 1 < count) {
                target.removeRange(keepIndex + 1, count)
            }
            if (keepIndex > 0) {
                target.removeRange(0, keepIndex)
            }
            target.refreshState()
            val afterKeys = target.currentItemKeys()
            val afterIndex = target.currentIndex
            if (afterKeys.size == 1 && afterIndex == 0 && afterKeys[0] == snapshot.currentItemKey) {
                QueueClearOutcome.Cleared(removedCount = count - 1)
            } else {
                QueueClearOutcome.Failed(remainingCount = afterKeys.size)
            }
        } catch (_: Throwable) {
            runCatching { target.refreshState() }
            val remaining = runCatching { target.currentItemKeys().size }.getOrDefault(-1)
            QueueClearOutcome.Failed(remainingCount = remaining)
        }
    }

    fun execute(
        snapshot: QueueClearSnapshot,
        target: QueueEditTarget,
    ): QueueClearOutcome {
        if (!tryAcquire()) return QueueClearOutcome.AlreadyInFlight
        return try {
            executeLocked(snapshot, target)
        } finally {
            release()
        }
    }
}
