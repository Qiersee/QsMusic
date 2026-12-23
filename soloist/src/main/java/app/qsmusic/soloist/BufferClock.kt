package app.qsmusic.soloist

internal class BufferClock {
    private var written = 0L
    fun write(frames: Int) { written += frames }
    fun reset() { written = 0L }
    fun delayMs(head: Int, rate: Int): Long {
        if (rate <= 0) return 0
        val queued = (written - head.toLong()) and 0xffffffffL
        if (queued > rate.toLong() * 4L) return 0
        return (queued * 1000L / rate).coerceIn(0L, 500L)
    }
}
