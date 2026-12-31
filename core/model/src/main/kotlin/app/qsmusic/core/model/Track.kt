package app.qsmusic.core.model

import kotlinx.serialization.Serializable

/** Which streaming service a track comes from. */
@Serializable
enum class Source(private val titleKey: UiText) {
    Netease(UiText.NetEase),
    Spotify(UiText.Spotify),
    Kugou(UiText.Kugou),
    QQ(UiText.QqMusic),
    AppleMusic(UiText.AppleMusic),
    YouTube(UiText.YoutubeMusic),
    Bilibili(UiText.Bilibili),
    Qishui(UiText.Qishui),
    Local(UiText.LocalMusic);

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
    /** Original uploader for video-based sources (e.g. Bilibili), kept when metadata is enriched. */
    val uploader: Artist? = null,
    /** Original video title before cross-platform metadata enrichment. */
    val rawTitle: String? = null,
    /** Original video cover URL before cross-platform metadata enrichment. */
    val rawCoverUrl: String? = null,
    val lxId: String? = null,
) {
    /** Stable key that is unique across both services. */
    @kotlinx.serialization.Transient
    val key: String = "${source.name.lowercase()}:$id"

    val artistText: String get() = artists.joinToString(" / ") { it.name }

    /** All navigable artist / uploader targets (matched artists first, plus original uploader if distinct). */
    val clickableArtists: List<Artist>
        get() {
            val base = artists.filter { it.id.isNotBlank() }
            val up = uploader?.takeIf { u -> u.id.isNotBlank() && base.none { it.id == u.id } }
            return if (up != null) base + up else base
        }

    /** Whether this track has enriched metadata different from its raw video title/cover. */
    val isEnriched: Boolean
        get() = rawTitle != null && (title != rawTitle || (rawCoverUrl != null && coverUrl != rawCoverUrl))

    /** View showing original video title, uploader, and cover (for Bilibili "Show original info"). */
    fun asRawVideo(): Track = if (rawTitle == null && rawCoverUrl == null) this else copy(
        title = rawTitle ?: title,
        artists = uploader?.let { listOf(it) } ?: artists,
        coverUrl = rawCoverUrl ?: coverUrl,
    )
}

@Serializable
data class Playlist(
    val source: Source,
    val id: String,
    val name: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creator: String?,
    /** The account's "liked songs" playlist (NetEase specialType 5). */
    val isLiked: Boolean = false,
    /** NetEase user id of the owner; differs from the account for collected playlists. */
    val creatorId: Long? = null,
    /** Collected from someone else (can be removed from the library, not deleted or renamed). */
    val subscribed: Boolean = false,
    val description: String? = null,
    val acceptsTracks: Boolean = false,
)

/**
 * One row in the unified search results. When the same song exists on both services,
 * both versions are kept so the user can pick where to play it.
 */
data class SearchHit(
    val primary: Track,
    val alternatives: List<Track> = emptyList(),
) {
    val all: List<Track> get() = listOf(primary) + alternatives
    val sources: List<Source> get() = all.map { it.source }.distinct()
}

/** An artist's page header. */
data class ArtistProfile(
    val source: Source,
    val id: String,
    val name: String,
    /** Square portrait. */
    val avatarUrl: String?,
    /** Wide header image; falls back to the avatar. */
    val coverUrl: String?,
    val description: String? = null,
    val songCount: Int = 0,
    val albumCount: Int = 0,
)

/** How an artist's full song list is ordered. */
enum class ArtistSongOrder(private val titleKey: UiText) { Hot(UiText.Popular), Time(UiText.Latest);

    val label: String get() = titleKey()
}

/** One page of a long track list. */
data class TrackPage(val tracks: List<Track>, val total: Int, val hasMore: Boolean)

data class Album(
    val source: Source,
    val id: String,
    val name: String,
    val coverUrl: String?,
    val artists: List<Artist>,
    /** Release time in epoch millis, 0 when unknown. */
    val publishTime: Long = 0,
    val trackCount: Int = 0,
    val type: String? = null,
    val description: String? = null,
    val company: String? = null,
) {
    val artistText: String get() = artists.joinToString(" / ") { it.name }
    val isSingleOrEp: Boolean get() = type?.let { it.contains("Single", true) || it.contains("EP", true) } == true
}
