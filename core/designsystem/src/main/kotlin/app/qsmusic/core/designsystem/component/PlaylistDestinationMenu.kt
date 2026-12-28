package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.UiText

/** Snapshot at menu opening. Only leaves commit an operation, even for a single destination. */
fun playlistDestinationMenu(
    current: Source,
    destinations: List<Playlist>,
    otherLabel: String,
    onSelect: (Playlist) -> Unit,
): MorphMenuItem? {
    if (destinations.isEmpty()) return null
    fun rows(lists: List<Playlist>) = lists.map { playlist ->
        MorphMenuItem(playlist.name) { onSelect(playlist) }
    }
    val groups = destinations.groupBy { it.source }
    val other = groups.filterKeys { it != current }.map { (source, lists) ->
        val label = if (source == Source.Local) UiText.LocalPlaylists() else source.label
        MorphMenuItem(label, children = rows(lists))
    }
    return MorphMenuItem(UiText.AddToPlaylist(), R.drawable.ic_plus, children = buildList {
        if (other.isNotEmpty()) add(MorphMenuItem(otherLabel, children = other))
        addAll(rows(groups[current].orEmpty()))
    })
}
