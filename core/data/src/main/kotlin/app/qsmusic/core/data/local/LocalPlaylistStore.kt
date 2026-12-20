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
class LocalPlaylistStore @Inject constructor(
    @ApplicationContext context: Context,
) {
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
    private val file = File(context.filesDir, "local_playlists.json")
    private val lock = Any()
    private val items: MutableList<StoredPlaylist> = load().toMutableList()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun playlists(): List<Playlist> = synchronized(lock) {
        items.map { it.toModel() }
    }

    fun hasAny(): Boolean = synchronized(lock) { items.isNotEmpty() }

    fun create(name: String): Playlist = synchronized(lock) {
        val clean = name.trim().ifEmpty { "本地歌单" }
        val entry = StoredPlaylist(
            id = "$PREFIX${System.currentTimeMillis()}_${(100..999).random()}",
            name = clean,
        )
        items.add(0, entry)
        saveLocked()
        entry.toModel()
    }

    fun rename(id: String, name: String): Playlist? = synchronized(lock) {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return null
        val updated = items[idx].copy(name = clean)
        items[idx] = updated
        saveLocked()
        updated.toModel()
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val removed = items.removeAll { it.id == id }
        if (removed) saveLocked()
        removed
    }

    fun tracks(id: String): List<Track> = synchronized(lock) {
        items.firstOrNull { it.id == id }?.tracks?.mapNotNull { it.toModel() }.orEmpty()
    }

    fun addTrack(id: String, track: Track): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val cur = items[idx]
        if (cur.tracks.any { it.source == track.source.name && it.id == track.id }) return true
        val stored = track.toStored()
        val nextTracks = listOf(stored) + cur.tracks
        items[idx] = cur.copy(
            coverUrl = cur.coverUrl ?: track.coverUrl,
            tracks = nextTracks,
        )
        saveLocked()
        true
    }

    fun removeTrack(id: String, track: Track): Boolean = synchronized(lock) {
        val idx = items.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val cur = items[idx]
        val nextTracks = cur.tracks.filterNot { it.source == track.source.name && it.id == track.id }
        if (nextTracks.size == cur.tracks.size) return false
        items[idx] = cur.copy(tracks = nextTracks)
        saveLocked()
        true
    }

    private fun load(): List<StoredPlaylist> = runCatching {
        if (!file.exists()) emptyList()
        else json.decodeFromString<List<StoredPlaylist>>(file.readText())
    }.getOrDefault(emptyList())

    private fun saveLocked() {
        try {
            file.replaceTextAtomically(json.encodeToString(items))
        } catch (failure: Exception) {
            items.clear()
            items.addAll(load())
            throw failure
        }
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
            coverUrl = coverUrl,
            durationMs = durationMs,
        )
    }
}
