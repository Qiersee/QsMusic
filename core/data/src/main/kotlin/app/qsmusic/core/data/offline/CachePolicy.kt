package app.qsmusic.core.data.offline

import app.qsmusic.core.model.AudioQuality
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class CacheGroup { Audio, Images, Lyrics, Library, Temporary }
enum class CacheAge(val days: Int) { Week(7), FifteenDays(15), Month(30), Never(0) }

internal const val DAY_MS = 86_400_000L
internal const val LOW_BYTES = 512L * 1024 * 1024
internal const val GENERATED_HEADER = "{\"generated\":true,"

// Manual operations have no age filter. A pressure pass leaves recently played songs alone.
internal fun retentionCutoff(age: CacheAge, now: Long, pressure: Boolean, group: CacheGroup): Long {
    if (group == CacheGroup.Temporary) return now - DAY_MS
    if (pressure) return if (group == CacheGroup.Images) Long.MAX_VALUE else now - DAY_MS
    return if (age.days == 0) 0 else now - age.days * DAY_MS
}

internal fun cacheTier(playback: AudioQuality, followPlayer: Boolean, enabled: Boolean, cache: AudioQuality?) =
    if (followPlayer || !enabled) playback else cache ?: playback

internal fun fillResource(playbackKey: String): String = "$playbackKey.fill"

internal fun audioTrackKey(resource: String): String =
    resource.substringBeforeLast('@').replaceFirst('/', ':')

internal fun evictAudio(lastUsed: Long, cutoff: Long, manualCopy: Boolean, busy: Boolean): Boolean =
    !busy && (cutoff == Long.MAX_VALUE || (!manualCopy && lastUsed in 1 until cutoff))

internal fun isRebuildableBucket(name: String): Boolean =
    name.startsWith("recommend:") || (name.startsWith("tracks:") && !name.startsWith("tracks:Local:"))

/** Only known leftovers from a previous process are eligible. Never walk an arbitrary tree. */
internal object CacheFiles {
    private val part = Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.(part|out)")
    private val scratch = Regex("(album-?\\d+\\.tmp|soloist-?\\d+\\.gz)")
    private val sharedLog = Regex("QsMusic-log-\\d{8}-\\d{6}\\.txt")
    private val timing = Regex("[a-f0-9]{64}\\.json")

    private fun regular(file: File): Boolean = file.isFile && !Files.isSymbolicLink(file.toPath())

    fun leftovers(root: File, started: Long, active: Set<String>): List<File> = buildList {
        fun collect(dir: File, matches: (String) -> Boolean) {
            if (!dir.exists() || Files.isSymbolicLink(dir.toPath())) return
            for (file in checkNotNull(dir.listFiles())) {
                if (matches(file.name) && regular(file) && file.lastModified() in 1 until started) add(file)
            }
        }
        collect(root, scratch::matches)
        collect(File(root, "downloads")) { part.matches(it) && it.substringBefore('.') !in active }
        collect(File(root, "logs"), sharedLog::matches)
    }

    val timingVersion = MutableStateFlow(0)
    fun invalidateTimings() = timingVersion.update { it + 1 }

    fun timingBytes(dir: File, cutoff: Long?): Long {
        var removed = false
        try {
            return timingCandidates(dir).sumOf { file ->
                synchronized(this) {
                    if (!generated(file)) 0L else {
                        if (cutoff != null && file.lastModified() in 1 until cutoff && file.delete()) removed = true
                        file.length()
                    }
                }
            }
        } finally {
            if (removed) invalidateTimings()
        }
    }

    fun timingCandidates(dir: File): List<File> {
        if (!dir.exists() || Files.isSymbolicLink(dir.toPath())) return emptyList()
        return checkNotNull(dir.listFiles()).filter { timing.matches(it.name) }
    }

    fun generated(file: File): Boolean {
        if (!regular(file) || file.length() < GENERATED_HEADER.length) return false
        val bytes = ByteArray(GENERATED_HEADER.length)
        file.inputStream().use { java.io.DataInputStream(it).readFully(bytes) }
        return String(bytes, Charsets.US_ASCII) == GENERATED_HEADER
    }

    fun account(files: List<File>, cutoff: Long?): Long = files.sumOf { file ->
        if (cutoff != null && file.lastModified() in 1 until cutoff) file.delete()
        file.length()
    }
}
