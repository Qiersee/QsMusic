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
        Source.Kugou -> acceptsTracks && id.startsWith("kg:cloud:") && id.length > 9
        Source.Bilibili -> acceptsTracks && id.startsWith("bili:fav:") && (id.removePrefix("bili:fav:").toLongOrNull() ?: 0) > 0
        Source.YouTube -> acceptsTracks && id.startsWith("yt:PL") && id.length > 5
        Source.AppleMusic -> acceptsTracks && id.startsWith("am:p.") && id.length > 5
        Source.Qishui -> false
    }
