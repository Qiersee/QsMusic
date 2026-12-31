package app.qsmusic.core.model

enum class RepeatMode { Off, All, One }

/** Monotonic clock in ms, the time base of [PlaybackState.sampledAt]. */
fun monotonicMs(): Long = System.nanoTime() / 1_000_000

data class PlaybackState(
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    /** [monotonicMs] when [positionMs] was sampled, for smooth interpolation. */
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
    val failure: PlaybackFailure? = null,
    val notice: PlaybackNotice? = null,
    val context: PlayContext? = null,
    val playbackSpeed: Float = 1f,
    /** Presentation only. Never use a pending play request to advance lyrics or the clock. */
    val playRequested: Boolean = false,
) {
    fun singleTrackLocked(settings: AppSettings) = settings.dimSingleTrack && queue.size == 1

    fun miniControls(settings: AppSettings) = if (singleTrackLocked(settings) && (hasNext || hasPrevious))
        copy(hasNext = false, hasPrevious = false) else this

    val upNext: List<Track> get() = if (index in queue.indices) queue.drop(index + 1) else emptyList()
    val loading: Boolean get() = isBuffering && !isPlaying
    val transportPlaying: Boolean get() = isPlaying || playRequested

    /** Best estimate of the current position, advancing between samples while playing. */
    fun positionNow(now: Long = monotonicMs()): Long {
        if (!isPlaying) return positionMs
        val elapsed = (now - sampledAt).coerceAtLeast(0)
        val p = positionMs + Math.round(elapsed * playbackSpeed.toDouble())
        return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }
}

@kotlinx.serialization.Serializable
data class PlayContext(
    val label: String,
    val kind: PlayContextKind = PlayContextKind.Other,
    val sourceId: String? = null,
    val albumOrder: Boolean = false,
)

@kotlinx.serialization.Serializable
enum class PlayContextKind { Search, Playlist, Album, Artist, Daily, Recent, Liked, HeartMode, SmartDaily, SeaShuffle, PlatformDaily, PlatformQueue, Other }

@kotlinx.serialization.Serializable
data class SavedSession(
    val tracks: List<Track>,
    val index: Int,
    val positionMs: Long,
    val context: PlayContext? = null,
)
