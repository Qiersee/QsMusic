package app.qsmusic.feature.player

import app.qsmusic.core.data.local.LocalPlaylistStore
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source

/** Keep this in sync with LibraryRepository.addToPlaylist, which routes writes by ID. */
internal fun Playlist.isWritableDestination(): Boolean =
    !subscribed && !isLiked && name.isNotBlank() && when (source) {
        Source.Local -> LocalPlaylistStore.isUserLocalPlaylist(id)
        Source.Netease -> (id.toLongOrNull() ?: 0) > 0
        Source.QQ -> id.startsWith(QqMusicApi.PLAYLIST_PREFIX) &&
            (id.removePrefix(QqMusicApi.PLAYLIST_PREFIX).toLongOrNull() ?: 0) > 0
        Source.Spotify -> SpotifyApi.isSpotifyId(id) && id.length > SpotifyApi.PREFIX.length
        else -> false
    }
