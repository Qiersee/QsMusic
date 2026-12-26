package app.qsmusic.core.data.offline

import app.qsmusic.core.model.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadCancelGuardTest {

    @Test
    fun queuedAndDownloadingTasksCancelOnceAndIgnoreDoubleCancel() {
        val coord = DownloadCancelCoordinator()
        var cancelledJobs = 0

        val first = coord.requestCancel("dl-1", DownloadStatus.Queued) { cancelledJobs++ }
        val second = coord.requestCancel("dl-1", DownloadStatus.Queued) { cancelledJobs++ }

        assertEquals(CancelDownloadResult.Canceled, first)
        assertEquals(CancelDownloadResult.NotFound, second)
        assertEquals(1, cancelledJobs)
        // Late worker reaching commit point after cancel must abort cleanly
        assertFalse(coord.tryMarkFinalizing("dl-1"))
    }

    @Test
    fun cancelRacingWithCompletionPreservesCompletedFile() {
        val coord = DownloadCancelCoordinator()
        var cancelledJobs = 0

        // Worker reaches irreversible finishOutput point first
        assertTrue(coord.tryMarkFinalizing("dl-2"))

        // Cancel arrives before status Flow updates from Downloading -> Done
        val outcome = coord.requestCancel("dl-2", DownloadStatus.Downloading) { cancelledJobs++ }

        assertEquals(CancelDownloadResult.AlreadyDone, outcome)
        assertEquals(0, cancelledJobs)
        assertTrue(coord.isFinalized("dl-2"))
    }

    @Test
    fun alreadyDoneOrUnknownIdNeverMutatesFiles() {
        val coord = DownloadCancelCoordinator()
        var cancelledJobs = 0

        assertEquals(
            CancelDownloadResult.AlreadyDone,
            coord.requestCancel("dl-done", DownloadStatus.Done) { cancelledJobs++ },
        )
        assertEquals(
            CancelDownloadResult.NotFound,
            coord.requestCancel("dl-missing", null) { cancelledJobs++ },
        )
        assertEquals(0, cancelledJobs)
    }

    @Test
    fun retryResetsPreviousCancelStateCleanly() {
        val coord = DownloadCancelCoordinator()
        assertEquals(CancelDownloadResult.Canceled, coord.requestCancel("dl-3", DownloadStatus.Failed) {})
        coord.reset("dl-3")
        assertTrue(coord.tryMarkFinalizing("dl-3"))
    }
}
