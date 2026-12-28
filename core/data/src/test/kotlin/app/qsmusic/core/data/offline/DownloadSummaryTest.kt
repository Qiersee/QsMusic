package app.qsmusic.core.data.offline

import app.qsmusic.core.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadSummaryTest {
    private val song = Track(Source.QQ, "1", "test", emptyList(), "", null, 0)
    private fun item(at: Long, state: DownloadStatus, ratio: Float = 0f) =
        DownloadItem(at.toString(), song, DownloadFormat.Original, state, ratio, createdAt = at)

    @Test fun ignoresHistoryAndCountsAllActiveStates() {
        val items = listOf(
            item(8, DownloadStatus.Done), item(3, DownloadStatus.Downloading, .5f),
            item(1, DownloadStatus.Done), item(6, DownloadStatus.Converting, 1f),
            item(5, DownloadStatus.Queued), item(7, DownloadStatus.Failed),
        )
        assertEquals(DownloadSummary(3, 1, .5f), downloadSummary(items))
        assertEquals(DownloadSummary(0, 0, 0f), downloadSummary(items.filterNot { it.status.inProgress }))
    }
}
