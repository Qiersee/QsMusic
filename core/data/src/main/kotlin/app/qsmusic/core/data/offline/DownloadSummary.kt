package app.qsmusic.core.data.offline

import app.qsmusic.core.model.DownloadItem
import app.qsmusic.core.model.DownloadStatus

internal val DownloadStatus.inProgress: Boolean
    get() = this == DownloadStatus.Queued || this == DownloadStatus.Downloading || this == DownloadStatus.Converting

internal data class DownloadSummary(val active: Int, val done: Int, val progress: Float)

internal fun downloadSummary(items: List<DownloadItem>): DownloadSummary {
    var active = 0
    var earliest = Long.MAX_VALUE
    var sum = 0.0
    for (item in items) {
        if (!item.status.inProgress) continue
        active++
        earliest = minOf(earliest, item.createdAt)
        sum += item.progress
    }
    if (active == 0) return DownloadSummary(0, 0, 0f)
    val done = items.count { it.status == DownloadStatus.Done && it.createdAt >= earliest }
    return DownloadSummary(active, done, (sum / active).toFloat().coerceIn(0f, 1f))
}
