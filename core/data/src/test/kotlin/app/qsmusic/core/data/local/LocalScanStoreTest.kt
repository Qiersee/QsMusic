package app.qsmusic.core.data.local

import app.qsmusic.core.data.Failure
import app.qsmusic.core.data.ProviderException
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScanStoreTest {
    private fun localTrack(id: String, title: String) =
        Track(Source.Local, id, title, listOf(Artist("", "Local")), "Alb", null, 180_000L)

    @Test
    fun f6_deniedPermissionAndSettingsReturnWorkWithoutShowingUnauthorizedTracks() = runBlocking {
        val store = LocalScanStore()
        var granted = false
        val first = store.scan(hasPermission = { granted }) { listOf(localTrack("1", "A")) }
        assertEquals(LocalScanOutcome.PermissionDenied, first)
        assertTrue(store.tracks.value.isEmpty())
        assertTrue(store.status.value is LocalScanStatus.PermissionRequired)

        // Permanently denied
        store.onPermissionDeniedByUser(permanentlyDenied = true)
        assertEquals(LocalScanStatus.PermissionRequired(permanentlyDenied = true), store.status.value)

        // Return from Settings with permission granted -> newlyGranted = true, transitions to Idle
        granted = true
        assertTrue(store.syncPermission(granted))
        assertEquals(LocalScanStatus.Idle, store.status.value)

        val second = store.scan(hasPermission = { granted }) { listOf(localTrack("1", "A"), localTrack("2", "B")) }
        assertTrue(second is LocalScanOutcome.Success)
        assertEquals(2, store.tracks.value.size)
        assertEquals(LocalScanStatus.Ready(2), store.status.value)
    }

    @Test
    fun f6_nullCursorAndScanFailurePreservePreviousSnapshotWhileAuthorized() = runBlocking {
        val store = LocalScanStore()
        val initial = listOf(localTrack("1", "Quiet"), localTrack("2", "Alpha"))
        val ok = store.scan(hasPermission = { true }) { initial }
        assertTrue(ok is LocalScanOutcome.Success)
        assertEquals(2, store.tracks.value.size)

        // Null cursor / volume detached maps to ProviderException(Failure.Unavailable)
        val nullCursor = store.scan(hasPermission = { true }) { throw ProviderException(Failure.Unavailable) }
        assertTrue(nullCursor is LocalScanOutcome.Failed)
        assertEquals(FailureKind.ServerUnavailable, (nullCursor as LocalScanOutcome.Failed).detail.kind)
        // Must preserve prior successful snapshot!
        assertEquals(initial, store.tracks.value)
        val status = store.status.value as LocalScanStatus.Failed
        assertTrue(status.hasCachedTracks)

        // Runtime failure also preserves snapshot
        val runtimeErr = store.scan(hasPermission = { true }) { throw IllegalStateException("cursor error") }
        assertTrue(runtimeErr is LocalScanOutcome.Failed)
        assertEquals(initial, store.tracks.value)

        // Genuine verified empty scan transitions to Empty
        val emptyOk = store.scan(hasPermission = { true }) { emptyList() }
        assertTrue(emptyOk is LocalScanOutcome.Success)
        assertTrue(store.tracks.value.isEmpty())
        assertEquals(LocalScanStatus.Empty, store.status.value)
    }

    @Test
    fun f6_revokingPermissionMidScanOrOnResumeImmediatelyClearsUnauthorizedContent() = runBlocking {
        val store = LocalScanStore()
        val initial = listOf(localTrack("1", "Quiet"))
        store.scan(hasPermission = { true }) { initial }
        assertEquals(1, store.tracks.value.size)

        // Mid-scan SecurityException clears immediately
        val midRevoke = store.scan(hasPermission = { true }) { throw SecurityException("revoked") }
        assertEquals(LocalScanOutcome.PermissionDenied, midRevoke)
        assertTrue(store.tracks.value.isEmpty())
        assertTrue(store.status.value is LocalScanStatus.PermissionRequired)

        // Re-grant & populate, then revoke while in background
        store.scan(hasPermission = { true }) { initial }
        assertEquals(1, store.tracks.value.size)
        assertFalse(store.syncPermission(granted = false))
        assertTrue(store.tracks.value.isEmpty())
        assertTrue(store.status.value is LocalScanStatus.PermissionRequired)
    }
}
