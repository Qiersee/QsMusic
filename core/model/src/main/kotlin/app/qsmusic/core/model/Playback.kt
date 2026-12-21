package app.qsmusic.core.model

enum class RepeatMode { Off, All, One }

fun monotonicMs(): Long = System.nanoTime() / 1_000_000

data class PlaybackState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,

    val sampledAt: Long = 0,
    val durationMs: Long = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val previousIndex: Int = -1,
    val nextIndex: Int = -1,
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val shuffle: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.Off,
    val error: String? = null,
    val context: PlayContext? = null,
) {
    val upNext: List<Track> get() = if (index in queue.indices) queue.drop(index + 1) else emptyList()
    val loading: Boolean get() = isBuffering && !isPlaying

    fun positionNow(now: Long = monotonicMs()): Long {
        if (!isPlaying) return positionMs
        val p = positionMs + (now - sampledAt)
        return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }
}

@kotlinx.serialization.Serializable
data class PlayContext(val label: String, val kind: PlayContextKind = PlayContextKind.Other, val sourceId: String? = null)

@kotlinx.serialization.Serializable
enum class PlayContextKind { Search, Playlist, Album, Artist, Daily, Recent, Liked, HeartMode, SmartDaily, SeaShuffle, PlatformDaily, PlatformQueue, Other }

@kotlinx.serialization.Serializable
data class SavedSession(
    val tracks: List<Track>,
    val index: Int,
    val positionMs: Long,
    val context: PlayContext? = null,
)
