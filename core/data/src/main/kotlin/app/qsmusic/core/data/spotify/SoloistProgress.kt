package app.qsmusic.core.data.spotify

/** Only advancing samples from the selected track keep the companion alive. */
internal class SoloistProgress(private val id: String, start: Long) {
    var position = start.coerceAtLeast(0)
        private set
    var started = false
        private set
    private var paused = false
    private var closed = false
    private var seeking = start > 0
    private var seekTime = 0L
    var deadline = Long.MAX_VALUE
        private set

    fun resume(now: Long) {
        if (closed) return
        if (seeking) seekTime = now
        paused = false
        deadline = now + 9000
    }
    fun pause() { paused = true; deadline = Long.MAX_VALUE }
    fun close() { closed = true; deadline = Long.MAX_VALUE }
    fun seek(target: Long, now: Long) {
        position = target.coerceAtLeast(0)
        seeking = true
        seekTime = now
        if (!paused && !closed) deadline = now + 6000
    }
    fun sample(track: String?, at: Long, now: Long): Boolean {
        if (closed || paused || id != track || at < 0) return false
        if (seeking) {
            val delta = at - position
            if (delta < -350L || delta > (now - seekTime).coerceIn(0L, 9000L) + 500L) return false
        }
        if (started && !seeking && at <= position) return false
        started = true
        seeking = false
        position = at
        deadline = now + 6000
        return true
    }
    fun fallback(now: Long, disconnected: Boolean = false): Long? {
        if (closed || paused || (!disconnected && now < deadline)) return null
        close()
        return position
    }
}
