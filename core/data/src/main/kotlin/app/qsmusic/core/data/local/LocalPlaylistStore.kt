package app.qsmusic.core.data.local

import android.content.Context
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import app.qsmusic.core.data.replaceTextAtomically
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocalPlaylistStore internal constructor(directory: File) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.filesDir)
    companion object {
        const val PREFIX = "local:pl:"
        fun isUserLocalPlaylist(id: String): Boolean = id.startsWith(PREFIX)
    }

    @Serializable
    private data class StoredArtist(val id: String, val name: String)

    @Serializable
    private data class StoredTrack(
        val source: String,
        val id: String,
        val title: String,
        val artists: List<StoredArtist>,
        val album: String = "",
        val albumId: String? = null,
        val coverUrl: String? = null,
        val durationMs: Long = 0L,
    )

    @Serializable
    private data class StoredPlaylist(
        val id: String,
        val name: String,
        val coverUrl: String? = null,
        val tracks: List<StoredTrack> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(directory, "local_playlists.json")
    private val lock = Any()
    private val loadFailure: Throwable?
    @Volatile private var items: List<StoredPlaylist>
    init {
        val initial = runCatching {
            if (!file.exists()) emptyList() else json.decodeFromString<List<StoredPlaylist>>(file.readText())
        }
        loadFailure = initial.exceptionOrNull()
        items = initial.getOrDefault(emptyList())
    }

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun playlists(): List<Playlist> = items.map { it.toModel() }

    fun hasAny(): Boolean = items.isNotEmpty()

    fun create(name: String): Playlist = synchronized(lock) {
        val clean = name.trim().ifEmpty { "本地歌单" }
        val entry = StoredPlaylist(
            id = "$PREFIX${System.currentTimeMillis()}_${(100..999).random()}",
            name = clean,
        )
        saveLocked(listOf(entry) + items)
        entry.toModel()
    }

    fun rename(id: String, name: String): Playlist? = synchronized(lock) {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = items[idx].copy(name = clean)
        saveLocked(items.toMutableList().apply { set(idx, updated) })
        updated.toModel()
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val next = items.filterNot { it.id == id }
        val removed = next.size != items.size
        if (removed) saveLocked(next)
        removed
    }

    fun tracks(id: String): List<Track> =
        items.firstOrNull { it.id == id }?.tracks?.mapNotNull { it.toModel() }.orEmpty()

    fun addTrack(id: String, track: Track): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val cur = items[idx]
        if (cur.tracks.any { it.source == track.source.name && it.id == track.id }) return true
        val stored = track.toStored()
        val nextTracks = listOf(stored) + cur.tracks
        val next = cur.copy(
            coverUrl = cur.coverUrl ?: track.coverUrl,
            tracks = nextTracks,
        )
        saveLocked(items.toMutableList().apply { set(idx, next) })
        true
    }

    fun removeTrack(id: String, track: Track): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val cur = items[idx]
        val nextTracks = cur.tracks.filterNot { it.source == track.source.name && it.id == track.id }
        if (nextTracks.size == cur.tracks.size) return false
        saveLocked(items.toMutableList().apply { set(idx, cur.copy(tracks = nextTracks)) })
        true
    }

    private fun saveLocked(next: List<StoredPlaylist>) {
        // Never replace unreadable user data with an apparently empty library.
        loadFailure?.let { throw java.io.IOException("Unreadable local playlist data", it) }
        file.replaceTextAtomically(json.encodeToString(next))
        items = next
        _version.value++
    }

    private fun StoredPlaylist.toModel() = Playlist(
        source = Source.Local,
        id = id,
        name = name,
        coverUrl = coverUrl ?: tracks.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl,
        trackCount = tracks.size,
        creator = "本地歌单",
        subscribed = false,
        isLiked = false,
    )

    private fun Track.toStored() = StoredTrack(
        source = source.name,
        id = id,
        title = title,
        artists = artists.map { StoredArtist(it.id, it.name) },
        album = album,
        albumId = albumId,
        coverUrl = coverUrl,
        durationMs = durationMs,
    )

    private fun StoredTrack.toModel(): Track? {
        val src = runCatching { Source.valueOf(source) }.getOrNull() ?: return null
        return Track(
            source = src,
            id = id,
            title = title,
            artists = artists.map { Artist(it.id, it.name) },
            album = album,
            albumId = albumId,
            coverUrl = if (src == Source.Local && coverUrl?.startsWith("content://media/external/audio/albumart/") == true) localArtwork(id, coverUrl) else coverUrl,
            durationMs = durationMs,
        )
    }
}
