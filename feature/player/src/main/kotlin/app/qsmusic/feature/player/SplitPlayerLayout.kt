package app.qsmusic.feature.player

/** All coordinates in px. The measured controls already include the bottom navigation inset. */
internal data class SplitPlayerLayout(
    val titleLeft: Boolean,
    val titleTop: Float,
    val contentTop: Float,
    val artworkBottom: Float,
    val paneBottom: Float,
)

internal fun splitPlayerLayout(
    height: Float,
    statusTop: Float,
    navigationBottom: Float,
    controlsHeight: Float,
    titleHeight: Float,
    compact: Boolean,
    density: Float,
): SplitPlayerLayout {
    val gap = 8f * density
    val top = statusTop + (if (compact) 22f else 58f) * density
    val bottom = height - navigationBottom
    val lastTitleTop = height - controlsHeight - gap - titleHeight
    val left = lastTitleTop < top
    // Keep the same column while switching between the cover, lyrics and queue.
    val titleTop = if (left) maxOf(top, bottom - gap - titleHeight)
        else (top + lastTitleTop) / 2f
    return SplitPlayerLayout(
        titleLeft = left,
        titleTop = titleTop,
        contentTop = top,
        artworkBottom = if (left) maxOf(top, titleTop - gap) else bottom,
        paneBottom = bottom,
    )
}
