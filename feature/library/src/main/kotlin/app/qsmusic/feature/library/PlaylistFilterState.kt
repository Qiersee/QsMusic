package app.qsmusic.feature.library

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.Track

sealed interface PlaylistContentState {
    data class InitialFailed(val detail: DiagnosticDetail) : PlaylistContentState
    data object Loading : PlaylistContentState
    data object TrueEmpty : PlaylistContentState
    data class FilterEmpty(val totalCount: Int) : PlaylistContentState
    data class Ready(val refreshError: DiagnosticDetail?) : PlaylistContentState
}

fun evaluatePlaylistContentState(
    allTracks: List<Track>?,
    filteredTracks: List<Track>?,
    query: String,
    initialError: DiagnosticDetail?,
    refreshError: DiagnosticDetail?,
): PlaylistContentState = when {
    allTracks == null && initialError != null -> PlaylistContentState.InitialFailed(initialError)
    allTracks == null || filteredTracks == null -> PlaylistContentState.Loading
    allTracks.isEmpty() -> PlaylistContentState.TrueEmpty
    query.isNotBlank() && filteredTracks.isEmpty() -> PlaylistContentState.FilterEmpty(allTracks.size)
    else -> PlaylistContentState.Ready(refreshError)
}

fun filterPlaylistTracks(tracks: List<Track>?, query: String): List<Track>? {
    val q = query.trim()
    if (q.isEmpty()) return tracks
    return tracks?.filter {
        it.title.contains(q, ignoreCase = true) ||
            it.artistText.contains(q, ignoreCase = true) ||
            it.album.contains(q, ignoreCase = true)
    }
}

data class PlaylistScrollAnchor(
    val index: Int,
    val offset: Int,
    val firstVisibleTrackKey: String? = null,
    val firstVisibleTrackOffset: Int = 0,
)

data class PendingScrollRestore(
    val token: Long,
    val anchor: PlaylistScrollAnchor,
)

fun resolvePlaylistScrollAnchor(
    anchor: PlaylistScrollAnchor,
    tracks: List<Track>,
    hasHeader: Boolean,
    hasRefreshBanner: Boolean,
): Pair<Int, Int> {
    val firstTrackItemIndex = (if (hasHeader) 1 else 0) + (if (hasRefreshBanner) 1 else 0)
    val maxIndex = (firstTrackItemIndex + tracks.size).coerceAtLeast(0)
    if (anchor.index < firstTrackItemIndex) {
        return anchor.index.coerceIn(0, maxIndex) to anchor.offset.coerceAtLeast(0)
    }
    val key = anchor.firstVisibleTrackKey
    if (key != null) {
        val found = tracks.indexOfFirst { it.key == key }
        if (found >= 0) {
            return (firstTrackItemIndex + found) to anchor.firstVisibleTrackOffset.coerceAtLeast(0)
        }
    }
    return anchor.index.coerceIn(0, maxIndex) to anchor.offset.coerceAtLeast(0)
}

data class PlaylistFilterDraft(
    val playlistId: String,
    val expanded: Boolean = false,
    val query: String = "",
    val anchorIndex: Int = 0,
    val anchorOffset: Int = 0,
    val anchorTrackKey: String? = null,
    val anchorTrackOffset: Int = 0,
    val hasSavedAnchor: Boolean = false,
    val pendingRestore: PendingScrollRestore? = null,
    val nextRestoreToken: Long = 1L,
) {
    fun beginSearch(
        currentIndex: Int,
        currentOffset: Int,
        firstVisibleTrackKey: String? = null,
        firstVisibleTrackOffset: Int = 0,
    ): PlaylistFilterDraft =
        if (expanded) this else copy(
            expanded = true,
            anchorIndex = currentIndex.coerceAtLeast(0),
            anchorOffset = currentOffset.coerceAtLeast(0),
            anchorTrackKey = firstVisibleTrackKey,
            anchorTrackOffset = firstVisibleTrackOffset.coerceAtLeast(0),
            hasSavedAnchor = true,
            pendingRestore = null,
        )

    fun updateQuery(
        next: String,
        currentIndex: Int,
        currentOffset: Int,
        firstVisibleTrackKey: String? = null,
        firstVisibleTrackOffset: Int = 0,
    ): PlaylistFilterDraft {
        if (query.isNotBlank() && next.isBlank()) {
            return clearFilter(keepExpanded = true).first.copy(query = next)
        }
        val enteringFilter = query.isBlank() && next.isNotBlank()
        val saveAnchor = enteringFilter && !hasSavedAnchor
        return copy(
            query = next,
            anchorIndex = if (saveAnchor) currentIndex.coerceAtLeast(0) else anchorIndex,
            anchorOffset = if (saveAnchor) currentOffset.coerceAtLeast(0) else anchorOffset,
            anchorTrackKey = if (saveAnchor) firstVisibleTrackKey else anchorTrackKey,
            anchorTrackOffset = if (saveAnchor) firstVisibleTrackOffset.coerceAtLeast(0) else anchorTrackOffset,
            hasSavedAnchor = hasSavedAnchor || saveAnchor,
            pendingRestore = if (next.isNotBlank()) null else pendingRestore,
        )
    }

    fun clearFilter(keepExpanded: Boolean = true): Pair<PlaylistFilterDraft, Pair<Int, Int>?> {
        val shouldArmRestore = hasSavedAnchor && (query.isNotBlank() || pendingRestore != null)
        val restoreAnchor = if (hasSavedAnchor) {
            PlaylistScrollAnchor(
                index = anchorIndex,
                offset = anchorOffset,
                firstVisibleTrackKey = anchorTrackKey,
                firstVisibleTrackOffset = anchorTrackOffset,
            )
        } else null
        val armed = if (shouldArmRestore && restoreAnchor != null) {
            PendingScrollRestore(token = nextRestoreToken, anchor = restoreAnchor)
        } else {
            pendingRestore
        }
        val nextDraft = copy(
            expanded = keepExpanded,
            query = "",
            hasSavedAnchor = false,
            pendingRestore = armed,
            nextRestoreToken = if (shouldArmRestore) nextRestoreToken + 1L else nextRestoreToken,
        )
        val legacyPair = restoreAnchor?.let { it.index to it.offset }
        return nextDraft to legacyPair
    }

    fun consumePendingRestore(token: Long): PlaylistFilterDraft =
        if (pendingRestore?.token == token) copy(pendingRestore = null) else this
}
