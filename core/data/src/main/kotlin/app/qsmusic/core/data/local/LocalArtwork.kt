package app.qsmusic.core.data.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore

// Leave the album URI valid for non-Coil clients. Different tracks of one album
// must not share the same image cache key when they carry their own artwork.
internal fun localArtwork(id: String, album: String?): String? {
    if (id.toLongOrNull() == null) return album
    if (album != null && !album.startsWith("content://media/external/audio/albumart/")) return album
    val fallback = album?.substringBefore("?qsTrack=")?.takeIf { it.startsWith("content://media/external/audio/albumart/") }
        ?: "content://media/external/audio/media/$id/albumart"
    return "$fallback?qsTrack=$id"
}

fun embeddedArtwork(context: Context, uri: String): ByteArray? {
    if (!uri.startsWith("content://media/external/audio/")) return null
    val id = uri.substringAfter("?qsTrack=", "").toLongOrNull() ?: return null
    val audio = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    return try {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, audio)
            reader.embeddedPicture?.takeIf { it.isNotEmpty() && it.size <= 12 * 1024 * 1024 }
        } finally { reader.release() }
    } catch (_: Exception) { null }
}
