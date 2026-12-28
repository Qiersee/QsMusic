package app.qsmusic.core.data.player

// Keep full cadence during a fade. A discontinuity wakes a distant check immediately.
internal fun transitionPollMs(fadeMs: Long, lengthMs: Long, positionMs: Long, preparing: Boolean, mixing: Boolean): Long {
    if (mixing) return 30L
    if (fadeMs <= 0 || lengthMs <= 12_000) return 1000L
    val untilFade = lengthMs - positionMs - fadeMs
    return when {
        preparing && untilFade <= 500 -> 30L
        preparing -> 200L
        untilFade <= 7_500 -> 250L
        else -> 1000L
    }
}
