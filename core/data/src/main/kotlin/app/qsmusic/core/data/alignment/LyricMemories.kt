package app.qsmusic.core.data.alignment

import app.qsmusic.core.data.offline.CacheFiles
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class RecordingInfo(
    val title: String,
    val artists: String,
    val album: String,
    val source: Source,
    val durationMs: Long,
    val savedAt: Long,
)

internal fun Track.recordingInfo(savedAt: Long) =
    RecordingInfo(title, artistText, album, source, durationMs, savedAt)

@ConsistentCopyVisibility
data class LyricMemory internal constructor(
    val id: String,
    internal val fingerprint: String,
    val title: String,
    val artists: String,
    val album: String,
    val source: Source?,
    val durationMs: Long,
    val savedAt: Long,
    val lastUsed: Long,
    val bytes: Long,
    val lines: Int,
    val words: Int,
    val translations: Int,
    val preview: String,
) {
    fun matches(query: String): Boolean {
        val needle = query.trim()
        return needle.isEmpty() || title.contains(needle, true) || artists.contains(needle, true) ||
            album.contains(needle, true) || preview.contains(needle, true)
    }
}

internal class LyricMemories(private val root: File) {
    private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    suspend fun list(known: () -> Sequence<Track>): List<LyricMemory> {
        val legacy by lazy { known().associateBy { digest(it.key.toByteArray()) + ".json" } }
        val entries = mutableListOf<LyricMemory>()
        for (file in CacheFiles.timingCandidates(root)) {
            currentCoroutineContext().ensureActive()
            val (bytes, used) = synchronized(CacheFiles) {
                if (CacheFiles.generated(file)) file.readBytes() to file.lastModified() else null
            } ?: continue
            val data = runCatching { Json.decodeFromString<Timings>(bytes.decodeToString()) }.getOrNull()
            val info = data?.recording ?: legacy[file.name]?.recordingInfo(0)
            val rows = data?.rows.orEmpty()
            entries += LyricMemory(
                file.name, digest(bytes), info?.title.orEmpty(), info?.artists.orEmpty(),
                info?.album.orEmpty(), info?.source, info?.durationMs ?: 0L, info?.savedAt ?: 0L,
                used, bytes.size.toLong(), rows.size, rows.sumOf { it.parts.size },
                rows.count { !it.translation.isNullOrBlank() },
                rows.firstOrNull { it.text.isNotBlank() }?.text.orEmpty().take(96),
            )
        }
        return entries.sortedByDescending { it.lastUsed }
    }

    // A newly generated replacement or a user import must survive a stale selection.
    fun remove(entries: List<LyricMemory>): Set<String> {
        val files = CacheFiles.timingCandidates(root).associateBy { it.name }
        val deleted = mutableSetOf<String>()
        for (entry in entries) {
            val file = files[entry.id] ?: continue
            synchronized(CacheFiles) {
                try {
                    if (CacheFiles.generated(file) && digest(file.readBytes()) == entry.fingerprint &&
                        file.delete()) deleted.add(entry.id)
                } catch (_: java.io.IOException) { /* report partial removal to the caller */ }
            }
        }
        if (deleted.isNotEmpty()) CacheFiles.invalidateTimings()
        return deleted
    }
}
