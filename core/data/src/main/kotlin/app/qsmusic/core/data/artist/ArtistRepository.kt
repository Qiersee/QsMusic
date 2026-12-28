package app.qsmusic.core.data.artist

import app.qsmusic.core.model.UiText

import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.data.classifyDataError
import app.qsmusic.core.model.Album
import app.qsmusic.core.model.ArtistProfile
import app.qsmusic.core.model.ArtistSongOrder
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.TrackPage
import app.qsmusic.core.model.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import app.qsmusic.core.data.MemoryLru
import javax.inject.Inject
import javax.inject.Singleton

data class CatalogSearchOutcome(
    val artists: List<ArtistProfile>,
    val albums: List<Album>,
    val attemptedSources: List<Source>,
    val succeededSources: Set<Source>,
    val failedSources: Map<Source, DiagnosticDetail>,
)

/** Artist pages: header info plus the complete song list (both NetEase and Spotify). */
@Singleton
class ArtistRepository @Inject constructor(
    private val netease: NeteaseApi,
    private val spotify: SpotifyApi,
    private val apple: app.qsmusic.core.data.applemusic.AppleMusicApi,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeMusicApi,
    private val spotifyAuth: SpotifyAuth,
) {
    private val profiles = MemoryLru<ArtistProfile>(512).reclaimable()
    private val albums = MemoryLru<List<Album>>(64, 3000) { it.size }.reclaimable()
    private val albumDetails = MemoryLru<Pair<Album, List<Track>>>(96, 3000) { it.second.size }.reclaimable()

    private val records = MemoryLru<Album>(1024)
    fun source(id: String) = when {
        id.startsWith("am:") -> Source.AppleMusic
        id.startsWith("related:") -> Source.valueOf(id.split(':')[1])
        SpotifyApi.isSpotifyId(id) -> Source.Spotify
        else -> Source.Netease
    }
    fun writable(id: String) = source(id) in listOf(Source.Netease, Source.Spotify)

    private suspend fun related(id: String, album: Boolean): List<Track> {
        val (name, artist, native) = RelatedCatalog.fields(id)
        val query = "$name $artist".trim()
        val tracks = when (source(id)) {
            Source.QQ -> {
                if (native.isNotBlank()) {
                    val page = runCatching { qq.catalogSongs(native, album) }.getOrNull().orEmpty()
                    if (page.isNotEmpty()) return page
                }
                qq.searchSongs(query, 60)
            }
            Source.Kugou -> kugou.searchSongs(query, 60)
            Source.YouTube -> {
                if (native.isNotEmpty()) {
                    val page = runCatching { youtube.catalogSongs(native) }.getOrNull().orEmpty()
                    if (page.isNotEmpty()) return page.map { if (album) it.copy(albumId = id, album = name) else it }
                }
                youtube.searchSongs(query)
            }
            else -> emptyList()
        }
        return tracks.filter { t -> if (album) t.albumId == id else t.artists.any { it.id == id } }.distinctBy { it.id }
    }

    suspend fun catalog(query: String, sources: List<Source>): Pair<List<ArtistProfile>, List<Album>> {
        val out = catalogWithStatus(query, sources)
        return out.artists to out.albums
    }

    suspend fun catalogWithStatus(query: String, sources: List<Source>): CatalogSearchOutcome = coroutineScope {
        val catalogCapable = sources.filter {
            it in setOf(Source.Netease, Source.Spotify, Source.AppleMusic, Source.QQ, Source.YouTube) &&
                (it != Source.Spotify || spotifyAuth.loggedIn.value)
        }.distinct()
        data class PerSource(
            val source: Source,
            val artists: List<ArtistProfile> = emptyList(),
            val albums: List<Album> = emptyList(),
            val failure: DiagnosticDetail? = null,
        )
        val perSource = catalogCapable.map { src ->
            async {
                try {
                    when (src) {
                        Source.Netease -> {
                            val a = async { netease.searchArtists(query) }
                            val b = async { netease.searchAlbums(query) }
                            PerSource(src, a.await(), b.await())
                        }
                        Source.Spotify -> {
                            val a = async { spotify.searchArtists(query) }
                            val b = async { spotify.searchAlbums(query) }
                            PerSource(src, a.await(), b.await())
                        }
                        Source.AppleMusic -> {
                            val (people, discs) = apple.searchCatalog(query)
                            PerSource(src, people, discs)
                        }
                        Source.QQ -> {
                            val a = async { qq.searchArtists(query) }
                            val b = async { qq.searchAlbums(query) }
                            PerSource(src, a.await(), b.await())
                        }
                        Source.YouTube -> {
                            val discs = youtube.searchAlbums(query)
                            PerSource(src, emptyList(), discs)
                        }
                        else -> PerSource(src)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PerSource(src, failure = classifyDataError(e, src))
                }
            }
        }.map { it.await() }
        val people = perSource.flatMap { it.artists }.distinctBy { it.id }.onEach(::remember)
        val discs = perSource.flatMap { it.albums }.distinctBy { it.id }.onEach { records[it.id] = it }
        val succeeded = perSource.filter { it.failure == null }.map { it.source }.toSet()
        val failed = perSource.mapNotNull { r -> r.failure?.let { r.source to it } }.toMap()
        CatalogSearchOutcome(
            artists = people,
            albums = discs,
            attemptedSources = catalogCapable,
            succeededSources = succeeded,
            failedSources = failed,
        )
    }

    fun relatedResults(songs: List<Track>): Pair<List<ArtistProfile>, List<Album>> {
        val rows = songs.filter { it.source in setOf(Source.QQ, Source.Kugou, Source.YouTube) }
        val people = rows.flatMap { t -> t.artists.filter { it.id.startsWith("related:") }.map {
            ArtistProfile(t.source, it.id, it.name, null, t.coverUrl, UiText.BasedOnServiceSearchResults())
        } }.distinctBy { it.id }.onEach(::remember)
        val discs = rows.filter { it.albumId != null }.map(RelatedCatalog::album).distinctBy { it.id }
            .onEach { records.putIfAbsent(it.id, it) }
        return people to discs
    }

    fun remember(profile: ArtistProfile) { profiles[profile.id] = profile }

    fun cachedProfile(id: String): ArtistProfile? = profiles[id]

    suspend fun profile(id: String): ArtistProfile =
        (when (val src = source(id)) {
            Source.AppleMusic -> apple.artist(id.substringAfter(':'))
            Source.Spotify -> spotify.artistProfile(id)
            Source.Netease -> netease.artistProfile(id)
            Source.QQ -> {
                val (name, _, mid) = RelatedCatalog.fields(id)
                if (mid.isBlank()) profiles[id] ?: ArtistProfile(src, id, name, null, null)
                else runCatching { qq.artist(id, mid, name) }.getOrElse { profiles[id] ?: ArtistProfile(src, id, name, null, null) }
            }
            else -> profiles[id] ?: ArtistProfile(src, id, RelatedCatalog.fields(id)[0], null, null, UiText.BasedOnServiceSearchResults())
        })
            .also { profiles[id] = it }

    suspend fun songs(id: String, order: ArtistSongOrder, offset: Int): TrackPage =
        if (source(id) == Source.QQ && RelatedCatalog.fields(id)[2].isNotBlank()) {
            qq.singerPage(RelatedCatalog.fields(id)[2], offset, order == ArtistSongOrder.Hot)
        } else if (!writable(id)) {
            val tracks = if (source(id) == Source.AppleMusic) {
                val top = if (order == ArtistSongOrder.Hot) runCatching { apple.topSongs(id.substringAfter(':')) }.getOrNull() else null
                top?.takeIf { it.isNotEmpty() } ?: albums(id).take(5).flatMap { album(it.id).second }
            } else related(id, false)
            TrackPage(tracks.drop(offset), tracks.size, false)
        } else if (SpotifyApi.isSpotifyId(id)) {
            val list = albums(id)
            spotify.artistSongs(id, list, order, offset, artistName = profiles[id]?.name)
        } else {
            netease.artistSongs(id, order, offset, PAGE_SIZE)
        }

    suspend fun albums(artistId: String): List<Album> =
        albums[artistId] ?: (when (source(artistId)) {
            Source.AppleMusic -> apple.artistAlbums(artistId.substringAfter(':'))
            Source.Spotify -> spotify.artistAlbums(artistId)
            Source.Netease -> netease.artistAlbums(artistId)
            Source.QQ -> {
                val mid = RelatedCatalog.fields(artistId)[2]
                val direct = if (mid.isBlank()) emptyList() else runCatching { qq.artistAlbums(mid) }.getOrDefault(emptyList())
                direct.ifEmpty { related(artistId, false).filter { it.albumId != null }.map(RelatedCatalog::album).distinctBy { it.id } }
            }
            else -> related(artistId, false).filter { it.albumId != null }.map(RelatedCatalog::album).distinctBy { it.id }
        })
            .also { albums[artistId] = it }

    fun cachedAlbum(id: String): Album? = albumDetails[id]?.first ?: records[id] ?: albums.snapshot().firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }

    suspend fun album(id: String): Pair<Album, List<Track>> =
        albumDetails[id] ?: (when (source(id)) {
            Source.AppleMusic -> apple.album(id.substringAfter(':'))
            Source.Spotify -> spotify.album(id)
            Source.Netease -> netease.album(id)
            else -> {
                val tracks = related(id, true)
                if (tracks.isEmpty()) error(UiText.NoAlbumTracksReturnedByThisService())
                val metadata = cachedAlbum(id) ?: tracks.firstOrNull()?.let(RelatedCatalog::album) ?: error(UiText.NoAlbumTracksFound())
                metadata.copy(trackCount = tracks.size) to tracks
            }
        })
            .also { albumDetails[id] = it }

    suspend fun followed(artistId: String): Boolean =
        if (SpotifyApi.isSpotifyId(artistId)) spotify.artistFollowed(artistId) else netease.artistFollowed(artistId)

    suspend fun setFollowed(artistId: String, follow: Boolean) =
        if (SpotifyApi.isSpotifyId(artistId)) spotify.setArtistFollowed(artistId, follow) else netease.setArtistFollowed(artistId, follow)

    suspend fun albumSubscribed(albumId: String): Boolean =
        if (SpotifyApi.isSpotifyId(albumId)) spotify.albumSubscribed(albumId) else netease.albumSubscribed(albumId)

    suspend fun setAlbumSubscribed(albumId: String, subscribe: Boolean) =
        if (SpotifyApi.isSpotifyId(albumId)) spotify.setAlbumSubscribed(albumId, subscribe) else netease.setAlbumSubscribed(albumId, subscribe)

    fun infoSources(): List<app.qsmusic.core.model.Source> = buildList {
        add(app.qsmusic.core.model.Source.Netease)
        add(Source.AppleMusic)
        if (spotifyAuth.loggedIn.value) add(app.qsmusic.core.model.Source.Spotify)
    }

    suspend fun findArtistOn(target: app.qsmusic.core.model.Source, name: String): String? {
        val found = when (target) {
            app.qsmusic.core.model.Source.Spotify -> spotify.searchArtists(name)
            Source.AppleMusic -> apple.searchCatalog(name).first
            else -> netease.searchArtists(name, limit = 5)
        }
        val pick = found.firstOrNull { norm(it.name) == norm(name) } ?: found.firstOrNull() ?: return null
        profiles[pick.id] = pick
        return pick.id
    }

    suspend fun findAlbumOn(target: app.qsmusic.core.model.Source, album: Album): String? {
        val artist = album.artists.firstOrNull()?.name.orEmpty()
        val q = "${album.name} $artist".trim()
        val found = when (target) {
            app.qsmusic.core.model.Source.Spotify -> spotify.searchAlbums(q)
            Source.AppleMusic -> apple.searchCatalog(q).second
            else -> netease.searchAlbums(q)
        }
        val sameName = found.filter { norm(it.name) == norm(album.name) }
        val pick = sameName.firstOrNull { a -> a.artists.any { norm(it.name) == norm(artist) } }
            ?: sameName.firstOrNull()
            ?: found.firstOrNull { a -> a.artists.any { norm(it.name) == norm(artist) } }
            ?: return null
        return pick.id
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[\\s\\p{Punct}（）【】「」·]"), "")

    companion object { const val PAGE_SIZE = 100 }
}
