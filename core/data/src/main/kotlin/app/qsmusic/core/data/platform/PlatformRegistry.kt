package app.qsmusic.core.data.platform

import app.qsmusic.core.data.applemusic.AppleMusicApi
import app.qsmusic.core.data.bilibili.BilibiliApi
import app.qsmusic.core.data.kugou.KugouApi
import app.qsmusic.core.data.library.LibraryRepository
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.data.youtube.YouTubeMusicApi
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.supervisorScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Central extensible registry of all online music platforms.
 * Each platform exposes its authentic real-API content modules under QsMusic's unified visual language.
 */
@Singleton
class PlatformRegistry @Inject constructor(
    private val neteaseAccount: NeteaseAccount,
    private val neteaseApi: NeteaseApi,
    private val youtubeApi: YouTubeMusicApi,
    private val spotifyAuth: SpotifyAuth,
    private val spotifyApi: SpotifyApi,
    private val appleApi: AppleMusicApi,
    private val qqApi: QqMusicApi,
    private val kugouApi: KugouApi,
    private val bilibiliApi: BilibiliApi,
    private val qishuiApi: app.qsmusic.core.data.qishui.QishuiApi,
    private val library: LibraryRepository,
) {
    private val providers: Map<Source, PlatformHomeProvider> = linkedMapOf(
        Source.Netease to NeteaseHomeProvider(),
        Source.YouTube to YouTubeHomeProvider(),
        Source.Spotify to SpotifyHomeProvider(),
        Source.AppleMusic to AppleMusicHomeProvider(),
        Source.QQ to QqMusicHomeProvider(),
        Source.Kugou to KugouHomeProvider(),
        Source.Qishui to QishuiHomeProvider(),
        Source.Bilibili to BilibiliHomeProvider(),
    )

    val orderedSources: List<Source> = providers.keys.toList()

    fun provider(source: Source): PlatformHomeProvider? = providers[source]

    fun isLoggedIn(source: Source): Boolean = providers[source]?.isLoggedIn() == true

    /** Emits current login status map whenever any platform logs in or out. */
    val authStates: Flow<Map<Source, Boolean>> = combine(
        combine(
            neteaseAccount.profile,
            youtubeApi.loggedIn,
            spotifyAuth.loggedIn,
            appleApi.loggedIn,
        ) { n, y, s, a -> arrayOf(n != null, y, s, a) },
        combine(
            qqApi.profile,
            kugouApi.profile,
            bilibiliApi.profile,
            qishuiApi.loggedIn,
        ) { q, k, b, qs -> arrayOf(q != null, k != null, b != null || bilibiliApi.loggedIn, qs) },
    ) { g1, g2 ->
        linkedMapOf(
            Source.Netease to g1[0],
            Source.YouTube to g1[1],
            Source.Spotify to g1[2],
            Source.AppleMusic to g1[3],
            Source.QQ to g2[0],
            Source.Kugou to g2[1],
            Source.Qishui to g2[3],
            Source.Bilibili to g2[2],
        )
    }

    // ------------------------------------------------------------ 1. NetEase Cloud Music

    private inner class NeteaseHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.Netease,
            capabilities = PlatformCapabilities(
                hasDailySongs = true,
                hasPersonalFm = true,
                hasRecentSongs = true,
                hasRecommendations = true,
                hasPagination = true,
                hasCharts = true,
                hasNewSongs = true,
                hasAlbums = true,
                hasArtists = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = neteaseAccount.profile.value != null

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val uid = neteaseAccount.profile.value?.userId
            val loggedIn = uid != null
            val dailyJob = if (loggedIn) async { runCatching { library.dailySongs(refresh) }.getOrNull() } else null
            val fmJob = if (loggedIn) async { runCatching { neteaseApi.personalFm() }.getOrNull() } else null
            val recJob = async {
                runCatching {
                    if (refresh) library.refreshPlatformRecommendations(Source.Netease)
                    else library.cachedRecommendPlaylistsByPlatform()[Source.Netease]
                        ?: library.refreshPlatformRecommendations(Source.Netease)
                }.getOrNull()
            }
            val hqJob = async { runCatching { neteaseApi.highQualityPlaylists(16) }.getOrNull() }
            val newSongsJob = async { runCatching { neteaseApi.newSongs(16) }.getOrNull() }
            val newAlbumsJob = async { runCatching { neteaseApi.newAlbums(16) }.getOrNull() }
            val topArtistsJob = async { runCatching { neteaseApi.topArtists(16) }.getOrNull() }
            val chartsJob = async {
                runCatching { library.charts(network = refresh).filter { it.first.source == Source.Netease } }.getOrNull()
            }
            val playlistsJob = if (loggedIn) async {
                runCatching { library.allPlaylists(uid, refresh).filter { it.source == Source.Netease } }.getOrNull()
            } else null
            val recentJob = if (loggedIn) async {
                runCatching { neteaseApi.recentSongs(limit = 16) }.getOrNull()
            } else null

            val sections = mutableListOf<PlatformSection>()
            val daily = dailyJob?.await().orEmpty()
            val fm = fmJob?.await().orEmpty()
            val heroCards = buildList {
                if (daily.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "netease_hero_daily",
                            title = UiText.DailyPicks(),
                            subtitle = UiText.SongCount(daily.size),
                            coverUrl = daily.firstOrNull()?.coverUrl,
                            tracks = daily,
                            context = PlayContext(UiText.DailyPicks(), PlayContextKind.Daily),
                        ),
                    )
                }
                if (fm.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "netease_hero_fm",
                            title = UiText.PersonalFm(),
                            subtitle = fm.firstOrNull()?.title.orEmpty(),
                            coverUrl = fm.firstOrNull()?.coverUrl,
                            tracks = fm,
                            context = PlayContext(UiText.PersonalFm(), PlayContextKind.PlatformQueue),
                        ),
                    )
                }
            }
            if (heroCards.isNotEmpty()) {
                sections += PlatformSection.HeroActions("netease_hero", cards = heroCards)
            }
            val recs = recJob.await().orEmpty()
            if (recs.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("netease_recs", UiText.PlatformRecommendations(), recs, canLoadMore = true)
            }
            val newSongs = newSongsJob.await().orEmpty()
            if (newSongs.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "netease_new_songs",
                    title = UiText.NewSongs(),
                    tracks = newSongs,
                    context = PlayContext(UiText.NewSongs(), PlayContextKind.PlatformQueue),
                )
            }
            val hq = hqJob.await().orEmpty()
            if (hq.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("netease_hq", UiText.HighQualityPlaylists(), hq, canLoadMore = false)
            }
            val charts = chartsJob.await().orEmpty()
            if (charts.isNotEmpty()) {
                sections += PlatformSection.ChartShelf("netease_charts", UiText.PlatformCharts(), charts)
            }
            val albums = newAlbumsJob.await().orEmpty()
            if (albums.isNotEmpty()) {
                sections += PlatformSection.AlbumShelf("netease_albums", UiText.NewAlbums(), albums)
            }
            val artists = topArtistsJob.await().orEmpty()
            if (artists.isNotEmpty()) {
                sections += PlatformSection.ArtistShelf("netease_artists", UiText.PopularArtists(), artists)
            }
            val myPlaylists = playlistsJob?.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("netease_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            val recent = recentJob?.await().orEmpty()
            if (recent.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "netease_recent",
                    title = UiText.PlatformRecentPlayed(),
                    tracks = recent,
                    context = PlayContext(UiText.PlatformRecentPlayed(), PlayContextKind.Recent),
                )
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("netease_signin", UiText.SignInToUnlockMore(Source.Netease.label), Source.Netease)
            }
            PlatformHomeSnapshot(Source.Netease, loggedIn, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.Netease, page, existing) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ 2. YouTube Music (authentic dynamic home shelves)

    private inner class YouTubeHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.YouTube,
            capabilities = PlatformCapabilities(
                hasRecommendations = true,
                hasPagination = true,
                hasCharts = true,
                hasNewSongs = true,
                hasAlbums = true,
                hasArtists = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = youtubeApi.loggedIn.value

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val shelvesJob = async { runCatching { youtubeApi.homeShelves() }.getOrNull() }
            val chartsJob = async {
                runCatching { library.charts(network = refresh).filter { it.first.source == Source.YouTube } }.getOrNull()
            }
            val playlistsJob = if (loggedIn) async {
                runCatching { library.allPlaylists(neteaseAccount.profile.value?.userId, refresh).filter { it.source == Source.YouTube } }.getOrNull()
            } else null

            val sections = mutableListOf<PlatformSection>()
            val shelves = shelvesJob.await().orEmpty()
            var paginatedAttached = false
            shelves.forEachIndexed { idx, shelf ->
                if (shelf.tracks.isNotEmpty()) {
                    sections += PlatformSection.CompactTrackGrid(
                        id = "yt_shelf_tracks_$idx",
                        title = shelf.title,
                        tracks = shelf.tracks.take(16),
                        context = PlayContext(shelf.title, PlayContextKind.PlatformQueue),
                    )
                }
                if (shelf.playlists.isNotEmpty()) {
                    val canPaginate = !paginatedAttached
                    paginatedAttached = true
                    sections += PlatformSection.PlaylistShelf(
                        id = "yt_shelf_pl_$idx",
                        title = shelf.title,
                        playlists = shelf.playlists,
                        canLoadMore = canPaginate,
                    )
                }
                if (shelf.albums.isNotEmpty()) {
                    sections += PlatformSection.AlbumShelf(
                        id = "yt_shelf_alb_$idx",
                        title = shelf.title,
                        albums = shelf.albums,
                    )
                }
                if (shelf.artists.isNotEmpty()) {
                    sections += PlatformSection.ArtistShelf(
                        id = "yt_shelf_art_$idx",
                        title = shelf.title,
                        artists = shelf.artists,
                    )
                }
            }
            if (sections.isEmpty()) {
                val fallbackRecs = runCatching { library.refreshPlatformRecommendations(Source.YouTube) }.getOrDefault(emptyList())
                if (fallbackRecs.isNotEmpty()) {
                    sections += PlatformSection.PlaylistShelf("yt_recs", UiText.PlatformRecommendations(), fallbackRecs, canLoadMore = true)
                }
            }
            val charts = chartsJob.await().orEmpty()
            if (charts.isNotEmpty()) {
                sections += PlatformSection.ChartShelf("yt_charts", UiText.PlatformCharts(), charts)
            }
            val myPlaylists = playlistsJob?.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("yt_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("yt_signin", UiText.SignInToUnlockMore(Source.YouTube.label), Source.YouTube)
            }
            PlatformHomeSnapshot(Source.YouTube, loggedIn, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.YouTube, page, existing) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ 3. Spotify

    private inner class SpotifyHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.Spotify,
            capabilities = PlatformCapabilities(
                hasRecentSongs = true,
                hasRecommendations = true,
                hasPagination = true,
                hasAlbums = true,
                hasArtists = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = false,
            ),
        )

        override fun isLoggedIn(): Boolean = spotifyAuth.loggedIn.value

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            if (!loggedIn) {
                return@supervisorScope PlatformHomeSnapshot(
                    Source.Spotify,
                    false,
                    listOf(PlatformSection.SignInPrompt("sp_signin", UiText.SignInToUnlockMore(Source.Spotify.label), Source.Spotify)),
                )
            }
            val topTracksJob = async { runCatching { spotifyApi.topTracks(16) }.getOrNull() }
            val recentJob = async { runCatching { spotifyApi.recentlyPlayed(16) }.getOrNull() }
            val topArtistsJob = async { runCatching { spotifyApi.topArtists(16) }.getOrNull() }
            val savedAlbumsJob = async { runCatching { spotifyApi.savedAlbums(16) }.getOrNull() }
            val newReleasesJob = async { runCatching { spotifyApi.newReleases(16) }.getOrNull() }
            val recJob = async {
                runCatching {
                    if (refresh) library.refreshPlatformRecommendations(Source.Spotify)
                    else library.cachedRecommendPlaylistsByPlatform()[Source.Spotify]
                        ?: library.refreshPlatformRecommendations(Source.Spotify)
                }.getOrNull()
            }
            val playlistsJob = async {
                runCatching { library.allPlaylists(neteaseAccount.profile.value?.userId, refresh).filter { it.source == Source.Spotify } }.getOrNull()
            }

            val sections = mutableListOf<PlatformSection>()
            val topTracks = topTracksJob.await().orEmpty()
            val recent = recentJob.await().orEmpty()
            val heroCards = buildList {
                if (topTracks.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "sp_hero_top",
                            title = UiText.TopTracks(),
                            subtitle = UiText.SongCount(topTracks.size),
                            coverUrl = topTracks.firstOrNull()?.coverUrl,
                            tracks = topTracks,
                            context = PlayContext(UiText.TopTracks(), PlayContextKind.PlatformQueue),
                        ),
                    )
                }
                if (recent.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "sp_hero_recent",
                            title = UiText.PlatformRecentPlayed(),
                            subtitle = recent.firstOrNull()?.title.orEmpty(),
                            coverUrl = recent.firstOrNull()?.coverUrl,
                            tracks = recent,
                            context = PlayContext(UiText.PlatformRecentPlayed(), PlayContextKind.Recent),
                        ),
                    )
                }
            }
            if (heroCards.isNotEmpty()) {
                sections += PlatformSection.HeroActions("sp_hero", cards = heroCards)
            }
            val myPlaylists = playlistsJob.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("sp_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            if (topTracks.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid("sp_top_tracks", UiText.TopTracks(), topTracks, PlayContext(UiText.TopTracks(), PlayContextKind.PlatformQueue))
            }
            val topArtists = topArtistsJob.await().orEmpty()
            if (topArtists.isNotEmpty()) {
                sections += PlatformSection.ArtistShelf("sp_top_artists", UiText.TopArtists(), topArtists)
            }
            val savedAlbums = savedAlbumsJob.await().orEmpty()
            if (savedAlbums.isNotEmpty()) {
                sections += PlatformSection.AlbumShelf("sp_saved_albums", UiText.SavedAlbums(), savedAlbums)
            }
            val newReleases = newReleasesJob.await().orEmpty()
            if (newReleases.isNotEmpty()) {
                sections += PlatformSection.AlbumShelf("sp_new_releases", UiText.NewReleases(), newReleases)
            }
            val recs = recJob.await().orEmpty()
            if (recs.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("sp_recs", UiText.PlatformRecommendations(), recs, canLoadMore = true)
            }
            if (recent.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid("sp_recent", UiText.PlatformRecentPlayed(), recent, PlayContext(UiText.PlatformRecentPlayed(), PlayContextKind.Recent))
            }
            PlatformHomeSnapshot(Source.Spotify, true, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.Spotify, page, existing) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ 4. Apple Music

    private inner class AppleMusicHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.AppleMusic,
            capabilities = PlatformCapabilities(
                hasRecommendations = true,
                hasPagination = true,
                hasCharts = true,
                hasNewSongs = true,
                hasAlbums = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = appleApi.loggedIn.value

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val topSongsJob = async { runCatching { appleApi.topChartSongs(16) }.getOrNull() }
            val topAlbumsJob = async { runCatching { appleApi.topChartAlbums(16) }.getOrNull() }
            val recJob = async {
                runCatching {
                    if (refresh) library.refreshPlatformRecommendations(Source.AppleMusic)
                    else library.cachedRecommendPlaylistsByPlatform()[Source.AppleMusic]
                        ?: library.refreshPlatformRecommendations(Source.AppleMusic)
                }.getOrNull()
            }
            val chartsJob = async {
                runCatching { library.charts(network = refresh).filter { it.first.source == Source.AppleMusic } }.getOrNull()
            }
            val playlistsJob = if (loggedIn) async {
                runCatching { library.allPlaylists(neteaseAccount.profile.value?.userId, refresh).filter { it.source == Source.AppleMusic } }.getOrNull()
            } else null

            val sections = mutableListOf<PlatformSection>()
            val recs = recJob.await().orEmpty()
            if (recs.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("am_recs", UiText.PlatformRecommendations(), recs, canLoadMore = true)
            }
            val topSongs = topSongsJob.await().orEmpty()
            if (topSongs.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid("am_top_songs", UiText.TopSongs(), topSongs, PlayContext(UiText.TopSongs(), PlayContextKind.PlatformQueue))
            }
            val topAlbums = topAlbumsJob.await().orEmpty()
            if (topAlbums.isNotEmpty()) {
                sections += PlatformSection.AlbumShelf("am_top_albums", UiText.TopAlbums(), topAlbums)
            }
            val charts = chartsJob.await().orEmpty()
            if (charts.isNotEmpty()) {
                sections += PlatformSection.ChartShelf("am_charts", UiText.PlatformCharts(), charts)
            }
            val myPlaylists = playlistsJob?.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("am_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("am_signin", UiText.SignInToUnlockMore(Source.AppleMusic.label), Source.AppleMusic)
            }
            PlatformHomeSnapshot(Source.AppleMusic, loggedIn, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.AppleMusic, page, existing) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ 5. QQ Music

    private inner class QqMusicHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.QQ,
            capabilities = PlatformCapabilities(
                hasRecommendations = true,
                hasPagination = true,
                hasCharts = true,
                hasNewSongs = true,
                hasAlbums = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = qqApi.profile.value != null

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val recJob = async {
                runCatching {
                    if (refresh) library.refreshPlatformRecommendations(Source.QQ)
                    else library.cachedRecommendPlaylistsByPlatform()[Source.QQ]
                        ?: library.refreshPlatformRecommendations(Source.QQ)
                }.getOrNull()
            }
            val newSongsJob = async { runCatching { qqApi.newSongs(16) }.getOrNull() }
            val newAlbumsJob = async { runCatching { qqApi.newAlbums(16) }.getOrNull() }
            val chartsJob = async {
                runCatching { library.charts(network = refresh).filter { it.first.source == Source.QQ } }.getOrNull()
            }
            val playlistsJob = if (loggedIn) async {
                runCatching { library.allPlaylists(neteaseAccount.profile.value?.userId, refresh).filter { it.source == Source.QQ } }.getOrNull()
            } else null

            val sections = mutableListOf<PlatformSection>()
            val recs = recJob.await().orEmpty()
            if (recs.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("qq_recs", UiText.PlatformRecommendations(), recs, canLoadMore = true)
            }
            val newSongs = newSongsJob.await().orEmpty()
            if (newSongs.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid("qq_new_songs", UiText.NewSongs(), newSongs, PlayContext(UiText.NewSongs(), PlayContextKind.PlatformQueue))
            }
            val charts = chartsJob.await().orEmpty()
            if (charts.isNotEmpty()) {
                sections += PlatformSection.ChartShelf("qq_charts", UiText.PlatformCharts(), charts)
            }
            val newAlbums = newAlbumsJob.await().orEmpty()
            if (newAlbums.isNotEmpty()) {
                sections += PlatformSection.AlbumShelf("qq_new_albums", UiText.NewAlbums(), newAlbums)
            }
            val myPlaylists = playlistsJob?.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("qq_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("qq_signin", UiText.SignInToUnlockMore(Source.QQ.label), Source.QQ)
            }
            PlatformHomeSnapshot(Source.QQ, loggedIn, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.QQ, page, existing) }.getOrDefault(emptyList())
    }

    // ------------------------------------------------------------ 6. KuGou Music

    private inner class KugouHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.Kugou,
            capabilities = PlatformCapabilities(
                hasRecommendations = true,
                hasPagination = true,
                hasCharts = true,
                hasNewSongs = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = kugouApi.profile.value != null

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val recJob = async {
                runCatching {
                    if (refresh) library.refreshPlatformRecommendations(Source.Kugou)
                    else library.cachedRecommendPlaylistsByPlatform()[Source.Kugou]
                        ?: library.refreshPlatformRecommendations(Source.Kugou)
                }.getOrNull()
            }
            val newSongsJob = async { runCatching { kugouApi.newSongs(16) }.getOrNull() }
            val chartsJob = async {
                runCatching { library.charts(network = refresh).filter { it.first.source == Source.Kugou } }.getOrNull()
            }
            val playlistsJob = if (loggedIn) async {
                runCatching { library.allPlaylists(neteaseAccount.profile.value?.userId, refresh).filter { it.source == Source.Kugou } }.getOrNull()
            } else null

            val sections = mutableListOf<PlatformSection>()
            val recs = recJob.await().orEmpty()
            if (recs.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("kg_recs", UiText.PlatformRecommendations(), recs, canLoadMore = true)
            }
            val newSongs = newSongsJob.await().orEmpty()
            if (newSongs.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid("kg_new_songs", UiText.NewSongs(), newSongs, PlayContext(UiText.NewSongs(), PlayContextKind.PlatformQueue))
            }
            val charts = chartsJob.await().orEmpty()
            if (charts.isNotEmpty()) {
                sections += PlatformSection.ChartShelf("kg_charts", UiText.PlatformCharts(), charts)
            }
            val myPlaylists = playlistsJob?.await().orEmpty()
            if (myPlaylists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("kg_mine", UiText.PlatformMyPlaylists(), myPlaylists)
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("kg_signin", UiText.SignInToUnlockMore(Source.Kugou.label), Source.Kugou)
            }
            PlatformHomeSnapshot(Source.Kugou, loggedIn, sections)
        }

        override suspend fun loadMoreRecommendations(page: Int, existing: List<Playlist>): List<Playlist> =
            runCatching { library.moreRecommendations(Source.Kugou, page, existing) }.getOrDefault(emptyList())
    }


    private inner class QishuiHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.Qishui,
            capabilities = PlatformCapabilities(
                hasDailySongs = true,
                hasNewSongs = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = qishuiApi.loggedIn.value

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val recommendJob = async { runCatching { qishuiApi.recommendPlaylists(16) }.getOrDefault(emptyList()) }
            val radioJob = async { runCatching { qishuiApi.radioTracks(count = 16) }.getOrDefault(emptyList()) }
            val userPlaylistsJob = if (loggedIn) {
                async { runCatching { qishuiApi.userPlaylists() }.getOrDefault(emptyList()) }
            } else null

            val recommended = recommendJob.await()
            val radioTracks = radioJob.await()
            val playlists = userPlaylistsJob?.await().orEmpty()
            val sections = mutableListOf<PlatformSection>()

            val heroCards = mutableListOf<HeroActionCard>()
            val liked = playlists.firstOrNull { it.isLiked }
            if (liked != null) {
                val likedTracks = runCatching { qishuiApi.playlistTracks(liked.id).take(16) }.getOrDefault(emptyList())
                if (likedTracks.isNotEmpty()) {
                    heroCards += HeroActionCard(
                        id = "qs_hero_liked",
                        title = liked.name,
                        subtitle = UiText.SongCount(liked.trackCount.coerceAtLeast(likedTracks.size)),
                        coverUrl = liked.coverUrl ?: likedTracks.firstOrNull()?.coverUrl,
                        tracks = likedTracks,
                        context = PlayContext(liked.name, PlayContextKind.Playlist, liked.id),
                    )
                }
            }
            if (radioTracks.isNotEmpty()) {
                heroCards += HeroActionCard(
                    id = "qs_hero_radio",
                    title = UiText.PersonalFm(),
                    subtitle = radioTracks.firstOrNull()?.title.orEmpty(),
                    coverUrl = radioTracks.firstOrNull()?.coverUrl,
                    tracks = radioTracks,
                    context = PlayContext(UiText.PersonalFm(), PlayContextKind.PlatformQueue),
                )
            }
            if (heroCards.isNotEmpty()) {
                sections += PlatformSection.HeroActions("qs_hero", cards = heroCards)
            }
            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("qs_signin", UiText.SignInToUnlockMore(Source.Qishui.label), Source.Qishui)
            }
            if (radioTracks.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "qs_radio_tracks",
                    title = UiText.DailyPicks(),
                    tracks = radioTracks,
                    context = PlayContext(UiText.DailyPicks(), PlayContextKind.Daily),
                )
            }
            if (recommended.isNotEmpty()) {
                sections += PlatformSection.PlaylistShelf("qs_recommend", UiText.PlatformRecommendations(), recommended)
            }
            if (playlists.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("qs_mine", UiText.PlatformMyPlaylists(), playlists)
            }
            PlatformHomeSnapshot(Source.Qishui, loggedIn, sections)
        }
    }

    // ------------------------------------------------------------ 8. Bilibili

    private inner class BilibiliHomeProvider : PlatformHomeProvider {
        override val descriptor = PlatformDescriptor(
            source = Source.Bilibili,
            capabilities = PlatformCapabilities(
                hasRecentSongs = true,
                hasCharts = true,
                hasNewSongs = true,
                hasArtists = true,
                hasUserPlaylists = true,
                supportsGuestBrowse = true,
            ),
        )

        override fun isLoggedIn(): Boolean = bilibiliApi.loggedIn || bilibiliApi.profile.value != null

        override suspend fun loadHome(refresh: Boolean): PlatformHomeSnapshot = supervisorScope {
            val loggedIn = isLoggedIn()
            val toViewJob = if (loggedIn) async { runCatching { bilibiliApi.toViewTracks(16) }.getOrNull() } else null
            val historyJob = if (loggedIn) async { runCatching { bilibiliApi.recentHistory(16) }.getOrNull() } else null
            val favsJob = if (loggedIn) async { runCatching { bilibiliApi.selectedPlaylists() }.getOrNull() } else null
            val followedJob = if (loggedIn) async { runCatching { bilibiliApi.followedUps(20) }.getOrNull() } else null
            val rankingJob = async { runCatching { bilibiliApi.musicRanking(16) }.getOrNull() }
            val originalJob = async { runCatching { bilibiliApi.musicRegionFeed(28, 16) }.getOrNull() }
            val coverJob = async { runCatching { bilibiliApi.musicRegionFeed(31, 16) }.getOrNull() }

            val sections = mutableListOf<PlatformSection>()
            val toView = toViewJob?.await().orEmpty()
            val history = historyJob?.await().orEmpty()
            val heroCards = buildList {
                if (toView.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "bili_hero_toview",
                            title = UiText.BilibiliToView(),
                            subtitle = UiText.SongCount(toView.size),
                            coverUrl = toView.firstOrNull()?.coverUrl,
                            tracks = toView,
                            context = PlayContext(UiText.BilibiliToView(), PlayContextKind.Playlist, BilibiliApi.TOVIEW_PLAYLIST_ID),
                        ),
                    )
                }
                if (history.isNotEmpty()) {
                    add(
                        HeroActionCard(
                            id = "bili_hero_history",
                            title = UiText.BilibiliHistory(),
                            subtitle = history.firstOrNull()?.title.orEmpty(),
                            coverUrl = history.firstOrNull()?.coverUrl,
                            tracks = history,
                            context = PlayContext(UiText.BilibiliHistory(), PlayContextKind.Recent),
                        ),
                    )
                }
            }
            if (heroCards.isNotEmpty()) {
                sections += PlatformSection.HeroActions("bili_hero", cards = heroCards)
            }

            val favs = favsJob?.await().orEmpty()
            if (favs.isNotEmpty()) {
                sections += PlatformSection.UserLibraryShelf("bili_favs", UiText.PlatformMyPlaylists(), favs)
            }

            val followed = followedJob?.await().orEmpty().map { BiliUpItem(it.uid, it.name, it.avatarUrl) }
            val pinned = bilibiliApi.onlyUps.value.map { BiliUpItem(it.uid, it.name, null) }
            val mergedUps = (followed + pinned).distinctBy { it.uid }
            if (mergedUps.isNotEmpty()) {
                sections += PlatformSection.BilibiliUps(
                    id = "bili_ups",
                    title = if (followed.isNotEmpty()) UiText.BilibiliFollowingUps() else UiText.BilibiliFollowedUps(),
                    ups = mergedUps,
                )
            }

            val ranking = rankingJob.await().orEmpty()
            if (ranking.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "bili_ranking",
                    title = UiText.BilibiliMusicRanking(),
                    tracks = ranking,
                    context = PlayContext(UiText.BilibiliMusicRanking(), PlayContextKind.PlatformQueue),
                )
            }

            val originals = originalJob.await().orEmpty()
            if (originals.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "bili_original",
                    title = UiText.BilibiliOriginalMusic(),
                    tracks = originals,
                    context = PlayContext(UiText.BilibiliOriginalMusic(), PlayContextKind.PlatformQueue),
                )
            }

            val covers = coverJob.await().orEmpty()
            if (covers.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "bili_cover",
                    title = UiText.BilibiliCoverMusic(),
                    tracks = covers,
                    context = PlayContext(UiText.BilibiliCoverMusic(), PlayContextKind.PlatformQueue),
                )
            }

            if (history.isNotEmpty()) {
                sections += PlatformSection.CompactTrackGrid(
                    id = "bili_history",
                    title = UiText.BilibiliHistory(),
                    tracks = history,
                    context = PlayContext(UiText.BilibiliHistory(), PlayContextKind.Recent),
                )
            }

            if (sections.isEmpty()) {
                val fallback = runCatching { bilibiliApi.searchSongs("音乐 Hi-Res 无损", limit = 16, page = 1) }.getOrDefault(emptyList())
                if (fallback.isNotEmpty()) {
                    sections += PlatformSection.CompactTrackGrid("bili_hot", UiText.BilibiliHotMusic(), fallback, PlayContext(UiText.BilibiliHotMusic(), PlayContextKind.Search))
                }
            }

            if (!loggedIn) {
                sections += PlatformSection.SignInPrompt("bili_signin", UiText.SignInToUnlockMore(Source.Bilibili.label), Source.Bilibili)
            }
            PlatformHomeSnapshot(Source.Bilibili, loggedIn, sections)
        }
    }
}
