package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.staticCompositionLocalOf
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.DownloadFormat
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText

interface TrackActions {
    fun canDownload(track: Track): Boolean
    fun downloadSources(track: Track? = null): List<Source>
    fun download(tracks: List<Track>, format: DownloadFormat? = null)
    fun downloadFrom(tracks: List<Track>, target: Source? = null)
    fun likeTargets(): List<Source>
    fun ownPlaylists(source: Source): List<Playlist>
    fun likeAll(tracks: List<Track>, target: Source)
    fun addAllToPlaylist(tracks: List<Track>, playlist: Playlist)
}

val LocalTrackActions = staticCompositionLocalOf<TrackActions?> { null }

fun TrackActions.downloadPickerAction() = PickerAction(
    UiText.Download(), R.drawable.ic_download,
    primary = false,
    children = downloadSources().map { source ->
        PickerAction(source.label, R.drawable.ic_download, run = { downloadFrom(it, source) })
    },
    accepts = { downloadSources(it).isNotEmpty() },
    run = { downloadFrom(it, null) },
)

fun TrackActions.likePickerAction() = PickerAction(
    label = UiText.AddToFavorites(),
    icon = R.drawable.ic_star_outline,
    primary = true,
    children = likeTargets().map { source ->
        val playlists = ownPlaylists(source)
        val subActions = buildList {
            add(PickerAction(UiText.LikedSongs(), R.drawable.ic_star_outline, run = { likeAll(it, source) }))
            if (playlists.isNotEmpty()) {
                add(
                    PickerAction(
                        label = UiText.Playlist() + "…",
                        icon = R.drawable.ic_library,
                        children = playlists.map { pl ->
                            PickerAction(pl.name, null, run = { addAllToPlaylist(it, pl) })
                        },
                    ),
                )
            }
        }
        PickerAction(source.label, null, children = subActions)
    },
)

fun TrackActions.downloadMenuItem(track: Track): MorphMenuItem? {
    val sources = downloadSources(track)
    if (sources.isEmpty()) return null
    return MorphMenuItem(
        UiText.Download(),
        R.drawable.ic_download,
        children = sources.map { src -> MorphMenuItem(src.label) { downloadFrom(listOf(track), src) } },
    )
}

fun SheetState.pickToDownload(actions: TrackActions, title: String, tracks: List<Track>) =
    pickTracks(title, tracks, listOf(actions.downloadPickerAction().copy(primary = true)))

fun batchMenuItems(actions: TrackActions, sheet: SheetState, title: String, tracks: List<Track>): List<MorphMenuItem> {
    if (tracks.isEmpty()) return emptyList()
    val targets = actions.likeTargets()
    val local = actions.ownPlaylists(Source.Local)
    val canAnyDownload = actions.downloadSources().isNotEmpty()
    val pickerActions = buildList {
        if (local.isNotEmpty()) add(PickerAction(UiText.LocalPlaylists(), R.drawable.ic_library,
            children = local.map { playlist ->
                PickerAction(playlist.name, null, run = { actions.addAllToPlaylist(it, playlist) })
            }))
        if (canAnyDownload) add(actions.downloadPickerAction())
        if (targets.isNotEmpty()) add(actions.likePickerAction())
    }
    return buildList {
        if (pickerActions.isNotEmpty()) add(MorphMenuItem(UiText.SelectSongs(), R.drawable.ic_select) { sheet.pickTracks(title, tracks, pickerActions) })
        if (canAnyDownload) add(MorphMenuItem(UiText.DownloadAll(), R.drawable.ic_download,
            children = actions.downloadSources().map { source ->
                MorphMenuItem(source.label) { actions.downloadFrom(tracks, source) }
            }))
        if (targets.isNotEmpty()) add(
            MorphMenuItem(
                UiText.FavoriteAllTo(), R.drawable.ic_star_outline,
                children = targets.map { s -> MorphMenuItem(s.label) { actions.likeAll(tracks, s) } },
            ),
        )
    }
}

@androidx.compose.runtime.Composable
fun PlainMenuButton(
    tint: androidx.compose.ui.graphics.Color,
    items: () -> List<MorphMenuItem>,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    icon: Int = R.drawable.ic_more,
    size: androidx.compose.ui.unit.Dp = 36.dp,
) {
    val anchor = rememberMorphAnchor()
    val glyph: @androidx.compose.runtime.Composable () -> Unit = {
        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(icon), UiText.More(), tint = tint, modifier = androidx.compose.ui.Modifier.size(size * 0.6f))
    }
    androidx.compose.foundation.layout.Box(
        modifier
            .then(anchor.modifier)
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable { items().takeIf { it.isNotEmpty() }?.let { anchor.open(it, bare = true, keyContent = glyph) } },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) { glyph() }
}
