package app.qsmusic.core.data.player

import kotlinx.coroutines.flow.MutableSharedFlow

object WebPlaybackWake {
    internal val returns = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun foreground() { returns.tryEmit(Unit) }

    internal fun stalled(before: Long, after: Long, elapsed: Long, duration: Long): Boolean =
        before >= 0 && before == after && elapsed >= 2400 &&
            (duration <= 0 || duration - after > 1800)
}
