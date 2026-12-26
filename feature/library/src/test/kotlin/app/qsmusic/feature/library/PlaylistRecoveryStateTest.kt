package app.qsmusic.feature.library

import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistRecoveryStateTest {
    private fun song(id: String, title: String, artist: String = "Jay") =
        Track(Source.Netease, id, title, listOf(Artist("a", artist)), "Alb", null, 200_000L)

    @Test
    fun f5_distinguishesFilterEmptyTrueEmptyInitialFailAndCachedRefreshFail() {
        val tracks = listOf(song("1", "Quiet"), song("2", "Alpha"))

        val trueEmpty = evaluatePlaylistContentState(emptyList(), emptyList(), "", null, null)
        assertEquals(PlaylistContentState.TrueEmpty, trueEmpty)

        val filtered = filterPlaylistTracks(tracks, "zzz")
        val filterEmpty = evaluatePlaylistContentState(tracks, filtered, "zzz", null, null)
        assertEquals(PlaylistContentState.FilterEmpty(totalCount = 2), filterEmpty)

        val netErr = DiagnosticDetail(Source.Netease, FailureKind.Network)
        val initialFail = evaluatePlaylistContentState(null, null, "", netErr, null)
        assertEquals(PlaylistContentState.InitialFailed(netErr), initialFail)

        val cachedFail = evaluatePlaylistContentState(tracks, tracks, "", null, netErr)
        assertEquals(PlaylistContentState.Ready(refreshError = netErr), cachedFail)
    }

    @Test
    fun f5_preservesScrollAnchorAndIsolatesQueriesAcrossPlaylists() {
        var draftA = PlaylistFilterDraft(playlistId = "pl_a")
        draftA = draftA.beginSearch(currentIndex = 14, currentOffset = 320, firstVisibleTrackKey = "Netease:14", firstVisibleTrackOffset = 24)
        draftA = draftA.updateQuery("nomatch", currentIndex = 0, currentOffset = 0)
        assertTrue(draftA.expanded)
        assertEquals("nomatch", draftA.query)
        assertNull(draftA.pendingRestore)

        // Clearing filter arms a pending post-layout scroll restore and preserves expanded state
        val (clearedA, anchor) = draftA.clearFilter(keepExpanded = true)
        assertEquals("", clearedA.query)
        assertTrue(clearedA.expanded)
        assertEquals(14 to 320, anchor)
        assertNotNull(clearedA.pendingRestore)
        assertEquals(14, clearedA.pendingRestore!!.anchor.index)
        assertEquals(320, clearedA.pendingRestore!!.anchor.offset)
        assertEquals("Netease:14", clearedA.pendingRestore!!.anchor.firstVisibleTrackKey)
        assertFalse(clearedA.hasSavedAnchor)

        // Consuming restore with matching token clears pendingRestore
        val consumed = clearedA.consumePendingRestore(clearedA.pendingRestore!!.token)
        assertNull(consumed.pendingRestore)

        // Different playlist ID starts clean with no leaked query or pending restore
        val draftB = PlaylistFilterDraft(playlistId = "pl_b")
        assertEquals("", draftB.query)
        assertFalse(draftB.expanded)
        val (clearedB, anchorB) = draftB.clearFilter()
        assertNull(anchorB)
        assertNull(clearedB.pendingRestore)
    }

    @Test
    fun t6_backspaceToEmptyAndDirectCollapseBothArmPendingRestore() {
        // 1. Short 4-track playlist scrolled into header (index=0, offset=564) -> keyboard backspace to empty
        var draft = PlaylistFilterDraft(playlistId = "local:music")
        draft = draft.beginSearch(currentIndex = 0, currentOffset = 564)
        draft = draft.updateQuery("zzznomatch", currentIndex = 0, currentOffset = 0)
        draft = draft.updateQuery("", currentIndex = 0, currentOffset = 0)
        assertTrue(draft.expanded)
        assertEquals("", draft.query)
        assertNotNull("Backspace to empty must arm pending restore", draft.pendingRestore)
        assertEquals(0, draft.pendingRestore!!.anchor.index)
        assertEquals(564, draft.pendingRestore!!.anchor.offset)

        // Collapsing while restore is still pending retains pending restore until layout settles
        val (collapsedPending, _) = draft.clearFilter(keepExpanded = false)
        assertFalse(collapsedPending.expanded)
        assertNotNull(collapsedPending.pendingRestore)

        // 2. Direct collapse while query is non-empty arms pending restore
        var direct = PlaylistFilterDraft(playlistId = "pl_long")
        direct = direct.beginSearch(currentIndex = 22, currentOffset = 88, firstVisibleTrackKey = "Netease:21", firstVisibleTrackOffset = 88)
        direct = direct.updateQuery("abc", currentIndex = 0, currentOffset = 0)
        val (collapsedDirect, _) = direct.clearFilter(keepExpanded = false)
        assertFalse(collapsedDirect.expanded)
        assertEquals("", collapsedDirect.query)
        assertNotNull(collapsedDirect.pendingRestore)
        assertEquals(22, collapsedDirect.pendingRestore!!.anchor.index)
        assertEquals(88, collapsedDirect.pendingRestore!!.anchor.offset)
    }

    @Test
    fun t6_resolvePlaylistScrollAnchorTracksHeaderOffsetAndStableTrackKey() {
        val tracks = (1..40).map { song(it.toString(), "Track $it") }

        // Header partially scrolled (index=0, offset=564) preserves exact header offset
        val headerTarget = resolvePlaylistScrollAnchor(
            anchor = PlaylistScrollAnchor(index = 0, offset = 564, firstVisibleTrackKey = tracks[0].key, firstVisibleTrackOffset = 0),
            tracks = tracks,
            hasHeader = true,
            hasRefreshBanner = false,
        )
        assertEquals(0 to 564, headerTarget)

        // Deep track anchor resolves by stable Track.key even if a refresh banner shifts indices by +1
        val deepAnchor = PlaylistScrollAnchor(index = 18, offset = 42, firstVisibleTrackKey = tracks[17].key, firstVisibleTrackOffset = 42)
        val resolvedNoBanner = resolvePlaylistScrollAnchor(deepAnchor, tracks, hasHeader = true, hasRefreshBanner = false)
        assertEquals(18 to 42, resolvedNoBanner)
        val resolvedWithBanner = resolvePlaylistScrollAnchor(deepAnchor, tracks, hasHeader = true, hasRefreshBanner = true)
        assertEquals(19 to 42, resolvedWithBanner)
    }
}
