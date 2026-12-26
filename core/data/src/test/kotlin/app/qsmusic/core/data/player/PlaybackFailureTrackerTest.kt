package app.qsmusic.core.data.player

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.PlaybackFailureScope
import app.qsmusic.core.model.PlaybackNoticeKind
import app.qsmusic.core.model.PlaybackRecoveryAction
import app.qsmusic.core.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFailureTrackerTest {
    @Test
    fun g1_attemptingUnauthenticatedBWhileAPlaysNeverReloadsAAndStaleBIsDroppedOnC() {
        val tracker = PlaybackFailureTracker()
        tracker.beginTrackOperation("netease:A")

        // A is playing; user taps unauthenticated Spotify track B
        val failB = tracker.recordAttemptedSelectionFailure(
            trackKey = "spotify:B",
            trackTitle = "Track B",
            source = Source.Spotify,
            detail = DiagnosticDetail(Source.Spotify, FailureKind.AuthRequired),
            signInAvailable = true,
        )
        assertEquals(PlaybackFailureScope.AttemptedSelection, failB.scope)
        assertEquals("Track B", failB.trackTitle)
        assertEquals(PlaybackRecoveryAction.SignInSource, failB.action)
        // Track A stays active untouched
        assertEquals("netease:A", tracker.activeTrackKey)
        // Attempting to call current-track retry using B's failure MUST be rejected (never reloads A!)
        assertFalse(tracker.canRetryCurrent(failB.operationId, "spotify:B", currentTrackKey = "netease:A"))
        assertFalse(tracker.canRetryCurrent(failB.operationId, "netease:A", currentTrackKey = "netease:A"))

        // User switches to track C -> B's failure clears and any late error from B is rejected
        tracker.beginTrackOperation("qq:C")
        assertNull(tracker.currentFailure)
        val staleB = tracker.recordCurrentTrackFailure(
            trackKey = "spotify:B",
            trackTitle = "Track B",
            source = Source.Spotify,
            detail = DiagnosticDetail(Source.Spotify, FailureKind.Timeout),
        )
        assertNull(staleB)
        assertNull(tracker.currentFailure)
    }

    @Test
    fun g2_currentTrackFailurePersistsUntilRetryOrRecoveryAndOrdinaryNoticeNeverCreatesFailure() {
        val tracker = PlaybackFailureTracker()
        val opA = tracker.beginTrackOperation("netease:A")

        // Ordinary SponsorBlock skip notice must NOT produce a persistent PlaybackFailure
        val notice = tracker.emitNotice(PlaybackNoticeKind.SkippedNonMusicSegment)
        assertEquals(PlaybackNoticeKind.SkippedNonMusicSegment, notice.kind)
        assertNull(tracker.currentFailure)
        assertTrue(tracker.consumeNotice(notice.id))
        assertNull(tracker.latestNotice)

        // Current track exhausts auto-recovery -> persistent failure
        val failA = tracker.recordCurrentTrackFailure(
            trackKey = "netease:A",
            trackTitle = "Quiet",
            source = Source.Netease,
            detail = DiagnosticDetail(Source.Netease, FailureKind.Network),
            expectedOperationId = opA,
            canReload = true,
        )
        assertNotNull(failA)
        assertEquals(PlaybackFailureScope.CurrentTrack, failA!!.scope)
        assertEquals(PlaybackRecoveryAction.ReloadCurrent, failA.action)

        // Valid retry succeeds once; duplicate retry with same operationId is rejected
        assertTrue(tracker.canRetryCurrent(failA.operationId, "netease:A", currentTrackKey = "netease:A"))
        assertFalse(tracker.canRetryCurrent(failA.operationId, "netease:A", currentTrackKey = "netease:A"))
        assertNull(tracker.currentFailure)

        // If another error happens and then playback recovers, failure auto-clears
        val failAgain = tracker.recordCurrentTrackFailure(
            trackKey = "netease:A",
            trackTitle = "Quiet",
            source = Source.Netease,
            detail = DiagnosticDetail(Source.Netease, FailureKind.Timeout),
        )
        assertNotNull(failAgain)
        assertTrue(tracker.onCurrentTrackPlaying("netease:A"))
        assertNull(tracker.currentFailure)
    }
}
