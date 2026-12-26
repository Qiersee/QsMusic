package app.qsmusic.core.designsystem.component

/** Phone content measurements in dp. Full-screen artwork and player chrome are independent. */
object PhoneContentLayout {
    // Reserve 14dp on each side and 12dp between adjacent covers.
    fun libraryColumns(width: Int): Int = ((width - 16) / 112).coerceIn(1, 6)

    fun shelfRows(height: Int): Int = when {
        height < 560 -> 2
        height < 700 -> 3
        else -> 4
    }

    fun shelfCover(width: Int): Int = ((width - 52) / 2).coerceIn(96, 164)

    // Keep a 48dp source switch and leave room for the first result or permission action.
    fun recognitionSize(width: Int, availableHeight: Int, results: Boolean): Int {
        val reserve = if (results) 196 else 162
        val preferred = if (results) 168 else 284
        return minOf(width - 40, availableHeight - reserve, preferred).coerceAtLeast(64)
    }
}
