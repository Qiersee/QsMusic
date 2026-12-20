package app.qsmusic.core.data.player

internal data class PlaybackMix(
    val simultaneous: Boolean = false,
    val percent: Int = 100,
    val external: Boolean = false,
) {
    val requestFocus get() = !simultaneous && !external
    val gain get() = percent.coerceIn(0, 100) / 100f
    fun nativeGain(envelope: Float, share: Float = 1f): Float =
        if (external) 0f else gain * envelope.coerceIn(0f, 1f) * share.coerceIn(0f, 1f)
}
