package app.qsmusic.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class Source(private val titleKey: UiText) {
    Netease(UiText.NetEase),
    Spotify(UiText.Spotify),
    Kugou(UiText.Kugou),
    QQ(UiText.QqMusic),

    AppleMusic(UiText.AppleMusic),

    YouTube(UiText.YoutubeMusic);

    val label: String get() = titleKey()
}

@Serializable
data class Artist(
    val id: String,
    val name: String,
)

@Serializable
data class Track(
    val source: Source,
    val id: String,
    val title: String,
    val artists: List<Artist>,
    val album: String,
    val coverUrl: String?,
    val durationMs: Long,

    val albumId: String? = null,
) {

    val key: String get() = "${source.name.lowercase()}:$id"

    val artistText: String get() = artists.joinToString(" / ") { it.name }
}

@Serializable
data class Playlist(
    val source: Source,
    val id: String,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creator: String?,

    val isLiked: Boolean = false,

    val creatorId: Long? = null,

    val subscribed: Boolean = false,
    val description: String? = null,
)

data class SearchHit(
    val primary: Track,
    val alternatives: List<Track> = emptyList(),
) {
    val all: List<Track> get() = listOf(primary) + alternatives
    val sources: List<Source> get() = all.map { it.source }.distinct()
}

data class ArtistProfile(
    val source: Source,
    val id: String,
    val name: String,

    val avatarUrl: String?,

    val coverUrl: String?,
    val description: String? = null,
    val songCount: Int = 0,
    val albumCount: Int = 0,
)

enum class ArtistSongOrder(private val titleKey: UiText) { Hot(UiText.Popular), Time(UiText.Latest);

    val label: String get() = titleKey()
}

data class TrackPage(val tracks: List<Track>, val total: Int, val hasMore: Boolean)

data class Album(
    val source: Source,
    val id: String,
    val name: String,
    val coverUrl: String?,
    val artists: List<Artist>,

    val publishTime: Long = 0,
    val trackCount: Int = 0,

    val type: String? = null,
    val description: String? = null,
    val company: String? = null,
) {
    val artistText: String get() = artists.joinToString(" / ") { it.name }
    val isSingleOrEp: Boolean get() = type?.let { it.contains("Single", true) || it.contains("EP", true) } == true
}
