package app.qsmusic.core.data.player

import kotlin.math.sin

/** Song-to-song only. Two encodings of one recording still use complementary amplitude. */
internal object TrackFade {
    const val ALBUM_PREVIOUS = "app.qsmusic.albumPrevious"

    fun eligible(current: String?, next: String?, predecessor: String?, shuffled: Boolean): Boolean =
        current != next && mixable(current) && mixable(next) && (shuffled || predecessor != current)

    // Reserve the complete overlap plus a second on the incoming item. Never count the
    // next playlist window in this budget, or start a very short fade after a late load.
    fun ready(left: Long, requested: Long, length: Long, buffered: Long): Boolean =
        requested > 0 && left in maxOf(500L, requested / 2)..requested &&
            length > left + 1000 && buffered >= left + 1000

    fun gain(fraction: Float): Float =
        sin(fraction.coerceIn(0f, 1f) * (Math.PI / 2)).toFloat()

    fun promote(position: Long, length: Long) = length > 0 && position >= (length + 1) / 2
}
