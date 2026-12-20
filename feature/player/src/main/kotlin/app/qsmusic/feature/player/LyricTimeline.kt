package app.qsmusic.feature.player

/** Last row at or before the playhead, including instrumental gaps and simultaneous lines. */
internal fun LongArray.lyricIndexAt(positionMs: Long): Int {
    var low = 0
    var high = size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (this[mid] <= positionMs) low = mid + 1 else high = mid
    }
    return low - 1
}
