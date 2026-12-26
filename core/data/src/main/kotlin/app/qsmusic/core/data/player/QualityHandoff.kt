package app.qsmusic.core.data.player

import kotlin.math.abs

/** Positions and buffers refer to the current item only, never the next queue entry. */
internal object QualityHandoff {
    const val leadMs = 2200L
    const val bufferMs = 1800L
    const val timeoutMs = 12000L
    const val fadeMs = 150L

    fun supported(key: String): Boolean = canPreload(key) || key.startsWith("bilibili:", true)

    fun room(leftMs: Long, crossfadeMs: Long): Boolean =
        leftMs > maxOf(leadMs + bufferMs + 500, crossfadeMs + 6000L)

    fun compatible(oldDuration: Long, newDuration: Long): Boolean =
        oldDuration > 0 && newDuration > 0 && abs(oldDuration - newDuration) <= 250

    // Correct small clock differences only while silent. Never seek or retime the audible stream.
    fun mutedSpeed(skewMs: Long): Float = when {
        skewMs > 18 -> .94f
        skewMs < -18 -> 1.06f
        else -> 1f
    }

    fun gain(elapsedMs: Long) = fadeFraction(elapsedMs, fadeMs)
}
