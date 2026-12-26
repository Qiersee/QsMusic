package app.qsmusic.core.data.platform

import app.qsmusic.core.model.Album
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track

/** Declares what independent browse modules a platform actually supports. */
data class PlatformCapabilities(
    val hasDailySongs: Boolean = false,
    val hasPersonalFm: Boolean = false,
    val hasRecentSongs: Boolean = false,
    val hasRecommendations: Boolean = false,
    val hasPagination: Boolean = false,
    val hasCharts: Boolean = false,
    val hasNewSongs: Boolean = false,
    val hasAlbums: Boolean = false,
    val hasArtists: Boolean = false,
    val hasUserPlaylists: Boolean = false,
    val supportsGuestBrowse: Boolean = true,
)

data class PlatformDescriptor(
    val source: Source,
    val capabilities: PlatformCapabilities,
)

data class HeroActionCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val coverUrl: String?,
    val tracks: List<Track>,
    val context: PlayContext,
)

/** Reusable, UI-decoupled content sections for a platform's independent browse page. */
sealed interface PlatformSection {
    val id: String
    val title: String

    /** 2-column compact hero quick-launch cards (e.g. Daily Mix + Personal FM, Top Tracks + Recent). */
    data class HeroActions(
        override val id: String,
        override val title: String = "",
        val cards: List<HeroActionCard>,
    ) : PlatformSection

    /** Compact horizontally-paged 4-row track shelf (Apple Music / YT Music Quick Picks style). */
    data class CompactTrackGrid(
        override val id: String,
        override val title: String,
        val tracks: List<Track>,
        val context: PlayContext,
    ) : PlatformSection

    /** Vertical quick-play track list. */
    data class QuickTracks(
        override val id: String,
        override val title: String,
        val tracks: List<Track>,
        val context: PlayContext,
    ) : PlatformSection

    /** Horizontal 152dp playlist cards with optional pagination. */
    data class PlaylistShelf(
        override val id: String,
        override val title: String,
        val playlists: List<Playlist>,
        val canLoadMore: Boolean = false,
    ) : PlatformSection

    /** Horizontal 148dp album cards (tap opens AlbumScreen). */
    data class AlbumShelf(
        override val id: String,
        override val title: String,
        val albums: List<Album>,
    ) : PlatformSection

    /** Horizontal 88dp circular artist avatars (tap opens ArtistScreen). */
    data class ArtistShelf(
        override val id: String,
        override val title: String,
        val artists: List<ArtistProfile>,
    ) : PlatformSection

    /** Compact chart cards showing top 3 playable tracks + full chart navigation. */
    data class ChartShelf(
        override val id: String,
        override val title: String,
        val charts: List<Pair<Playlist, List<Track>>>,
    ) : PlatformSection

    /** User's own playlists on this platform. */
    data class UserLibraryShelf(
        override val id: String,
        override val title: String,
        val playlists: List<Playlist>,
    ) : PlatformSection

    /** Bilibili followed / pinned UP creators with optional avatars. */
    data class BilibiliUps(
        override val id: String,
        override val title: String,
        val ups: List<BiliUpItem>,
    ) : PlatformSection

    /** Non-blocking inline sign-in prompt. */
    data class SignInPrompt(
        override val id: String,
        override val title: String,
        val source: Source,
    ) : PlatformSection
}

data class BiliUpItem(
    val uid: Long,
    val name: String,
    val avatarUrl: String? = null,
)

data class PlatformHomeSnapshot(
    val source: Source,
    val loggedIn: Boolean,
    val sections: List<PlatformSection>,
    val loadedAtMs: Long = System.currentTimeMillis(),
    val error: String? = null,
    val errorDetail: app.qsmusic.core.model.DiagnosticDetail? = null,
)

interface PlatformHomeProvider {
    val descriptor: PlatformDescriptor
    fun isLoggedIn(): Boolean
    suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot
    suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> = emptyList()
}
