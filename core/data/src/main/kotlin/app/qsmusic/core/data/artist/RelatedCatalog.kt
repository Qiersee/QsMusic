package app.qsmusic.core.data.artist

import app.qsmusic.core.model.UiText

import app.qsmusic.core.model.*
import java.util.Base64

internal object RelatedCatalog {
    fun key(src: Source, name: String, artist: String = "", native: String = ""): String {
        val raw = listOf(name, artist, native).joinToString("\u0000")
        return "related:${src.name}:" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray())
    }
    fun fields(id: String) = Base64.getUrlDecoder().decode(id.substringAfterLast(':')).decodeToString().split('\u0000')
    fun album(t: Track) = Album(t.source, t.albumId!!, t.album, t.coverUrl, t.artists,
        description = UiText.SearchResultsMayNotIncludeAllSongs())
}

internal fun Track.withCatalog(nativeAlbum: String = ""): Track = copy(
    artists = artists.map { if (it.name.isBlank() || it.name == UiText.UnknownArtist()) it else
        Artist(RelatedCatalog.key(source, it.name, native = it.id), it.name) },
    albumId = album.takeIf { it.isNotBlank() }?.let {
        RelatedCatalog.key(source, it, if (nativeAlbum.isBlank()) artists.firstOrNull()?.name.orEmpty() else "", nativeAlbum)
    }
)
