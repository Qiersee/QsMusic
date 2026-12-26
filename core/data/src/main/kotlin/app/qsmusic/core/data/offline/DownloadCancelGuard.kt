package app.qsmusic.core.data.offline

import app.qsmusic.core.model.DownloadStatus

enum class CancelDownloadResult {
    Canceled,
    AlreadyDone,
    NotFound,
}

class DownloadCancelCoordinator {
    private val lock = Any()
    private val canceledIds = HashSet<String>()
    private val finalizedIds = HashSet<String>()

    fun reset(id: String) = synchronized(lock) {
        canceledIds.remove(id)
        finalizedIds.remove(id)
    }

    fun tryMarkFinalizing(id: String): Boolean = synchronized(lock) {
        if (id in canceledIds) return@synchronized false
        finalizedIds.add(id)
        true
    }

    fun requestCancel(
        id: String,
        currentStatus: DownloadStatus?,
        onCancelActive: () -> Unit,
    ): CancelDownloadResult = synchronized(lock) {
        if (id in finalizedIds || currentStatus == DownloadStatus.Done) {
            return@synchronized CancelDownloadResult.AlreadyDone
        }
        if (currentStatus == null || id in canceledIds) {
            return@synchronized CancelDownloadResult.NotFound
        }
        canceledIds.add(id)
        onCancelActive()
        CancelDownloadResult.Canceled
    }

    fun isCanceled(id: String): Boolean = synchronized(lock) { id in canceledIds }
    fun isFinalized(id: String): Boolean = synchronized(lock) { id in finalizedIds }
}
