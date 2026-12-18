package app.qsmusic.core.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import app.qsmusic.core.model.Artist
import app.qsmusic.core.model.Playlist
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Scans device audio files via MediaStore so local music can be browsed and mixed freely
 * into the same playback queue alongside online streaming sources.
 */
@Singleton
class LocalMusicRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE,
        ) == PackageManager.PERMISSION_GRANTED

    suspend fun scan(): List<Track> = withContext(Dispatchers.IO) {
        if (!hasPermission()) {
            _tracks.value = emptyList()
            return@withContext emptyList()
        }
        val out = ArrayList<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 10000"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder,
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                while (c.moveToNext()) {
                    val id = c.getLong(idCol)
                    val title = c.getString(titleCol)?.takeIf { it.isNotBlank() } ?: continue
                    val rawArtist = c.getString(artistCol).orEmpty()
                    val artistName = if (rawArtist.isBlank() || rawArtist == "<unknown>") UiText.LocalMusic() else rawArtist
                    val rawAlbum = c.getString(albumCol).orEmpty()
                    val album = if (rawAlbum == "<unknown>") "" else rawAlbum
                    val albumId = c.getLong(albumIdCol)
                    val dur = c.getLong(durCol).coerceAtLeast(0L)
                    val coverUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                    } else null
                    out += Track(
                        source = Source.Local,
                        id = id.toString(),
                        title = title,
                        artists = listOf(Artist("", artistName)),
                        album = album,
                        coverUrl = coverUri,
                        durationMs = dur,
                    )
                }
            }
        }
        _tracks.value = out
        out
    }

    suspend fun playlistOrNull(): Playlist? {
        if (!hasPermission()) return null
        val list = _tracks.value.ifEmpty { scan() }
        if (list.isEmpty()) return null
        return Playlist(
            source = Source.Local,
            id = LOCAL_PLAYLIST_ID,
            name = UiText.LocalMusic(),
            coverUrl = list.firstNotNullOfOrNull { it.coverUrl },
            trackCount = list.size,
            creator = null,
        )
    }

    companion object {
        const val LOCAL_PLAYLIST_ID = "local:all"
        private val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")

        fun contentUri(id: String): Uri? = id.toLongOrNull()?.let {
            ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it)
        }
    }
}
