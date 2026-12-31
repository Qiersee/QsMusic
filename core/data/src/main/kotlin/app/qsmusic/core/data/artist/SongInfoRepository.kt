package app.qsmusic.core.data.artist

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import app.qsmusic.core.data.search.TrackMatcher
import app.qsmusic.core.data.search.sameSongAs
import app.qsmusic.core.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class SongInfo(
    val album: String,
    val artist: String,
    val year: Int? = null,
    val label: String? = null,
    val description: String? = null,
    val artistBio: Boolean = false,
    val sources: Set<Source> = emptySet(),
    val loading: Boolean = true,
) {
    internal fun withAlbum(record: Album): SongInfo {
        if (record.name.isBlank() || album.isNotBlank() && !album.sameName(record.name)) return this
        val issued = record.publishTime.takeIf { it != 0L }?.let {
            Instant.ofEpochMilli(it).atOffset(if (record.source == Source.Netease) ZoneOffset.ofHours(8) else ZoneOffset.UTC)
                .year.takeIf { y -> y in 1800..2100 }
        }
        if (year != null && issued != null && year != issued) return this
        val result = copy(
            album = album.ifBlank { record.name },
            year = year ?: issued,
            label = label ?: record.company?.trim()?.takeIf { it.isNotEmpty() },
            description = description ?: record.description?.trim()?.takeIf { it.isNotEmpty() },
        )
        return if (result == this) this else result.copy(sources = sources + record.source)
    }
}

private fun String.sameName(other: String) = trim().equals(other.trim(), ignoreCase = true)

internal fun Track.matchesEdition(other: Track): Boolean =
    title.isNotBlank() && title.sameName(other.title) &&
        artists.any { a -> a.name.isNotBlank() && other.artists.any { a.name.sameName(it.name) } } &&
        (album.isBlank() || album.sameName(other.album)) && sameSongAs(other, 4_000)

class SongInfoRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val catalog: ArtistRepository,
    private val matcher: TrackMatcher,
) {
    // Only the open detail page collects this flow. Never fetch audio or change playback metadata.
    fun details(track: Track, settings: AppSettings): Flow<SongInfo> = flow {
        var info = SongInfo(track.album, track.artistText, sources = setOf(track.source))
        emit(info)
        if (track.source == Source.Local) {
            info = attempt { local(track, info) } ?: info
            emit(info)
        }
        val sources = catalog.infoSources().filter { settings.isFeatureEnabled(it, PlatformFeature.Search) }
            .sortedByDescending { it == track.source }
        val matched = mutableListOf<Track>()
        for (source in sources) {
            if (info.year != null && info.description != null) break
            val candidate = if (track.source == source) track else {
                if (track.artists.none { it.name.isNotBlank() }) continue
                attempt { matcher.find(track, listOf(source), 2_000) }
                    ?.takeIf { track.matchesEdition(it) } ?: continue
            }
            matched += candidate
            val albumId = candidate.albumId?.takeIf { it.isNotBlank() && it != "0" && catalog.source(it) == source }
                ?: continue
            catalog.cachedAlbum(albumId)?.takeIf { it.source == source }?.let {
                info = info.withAlbum(it)
                emit(info)
            }
            if (info.year != null && info.description != null) break
            val album = attempt { catalog.album(albumId).first } ?: continue
            if (album.source == source) {
                info = info.withAlbum(album)
                emit(info)
            }
        }
        if (info.description == null) {
            for (candidate in matched) {
                val artist = candidate.artists.firstOrNull { it.name.sameName(track.artists.firstOrNull()?.name.orEmpty()) }
                    ?: continue
                if (artist.id.isBlank() || artist.id == "0" || catalog.source(artist.id) != candidate.source) continue
                val profile = catalog.cachedProfile(artist.id)?.takeIf { !it.description.isNullOrBlank() }
                    ?: attempt { catalog.profile(artist.id) } ?: continue
                if (profile.source == candidate.source && profile.name.sameName(artist.name) && !profile.description.isNullOrBlank()) {
                    info = info.copy(description = profile.description, artistBio = true, sources = info.sources + profile.source)
                    break
                }
            }
        }
        emit(info.copy(loading = false))
    }.flowOn(Dispatchers.IO)

    private suspend fun <T> attempt(read: suspend () -> T): T? = try {
        withTimeoutOrNull(2_500) { read() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun local(track: Track, base: SongInfo): SongInfo {
        val id = track.id.toLongOrNull() ?: return base
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id))
            return base.copy(
                album = base.album.ifBlank { reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty() },
                artist = base.artist.ifBlank { reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty() },
                year = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()
                    ?.takeIf { it in 1800..2100 },
            )
        } finally {
            reader.release()
        }
    }
}
