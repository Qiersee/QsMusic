package app.qsmusic.core.model

/** The stored swatch is the dark-mode value. The transform is its own inverse when editing. */
data class FloatingLyricsColors(
    val text: Int,
    val shadow: Int,
    val lightBackdrop: Boolean,
    private val invertText: Boolean,
    private val invertShadow: Boolean,
) {
    fun storeText(shown: Int) = invertRgb(shown, invertText)
    fun storeShadow(shown: Int) = invertRgb(shown, invertShadow)
    val background get() = if (lightBackdrop) 0xfffafafd.toInt() else 0xff121216.toInt()
    val edge get() = if (lightBackdrop) 0xff000000.toInt() else 0xffffffff.toInt()
}

private fun invertRgb(argb: Int, invert: Boolean) = if (invert) argb xor 0x00ffffff else argb

fun AppSettings.floatingColors(systemDark: Boolean): FloatingLyricsColors {
    val light = when (themeMode) {
        ThemeMode.System -> !systemDark
        ThemeMode.Light -> true
        ThemeMode.Dark -> false
    }
    val flipText = floatingInvertText && light
    val flipShadow = floatingInvertShadow && light
    val text = invertRgb(floatingLyricColor, flipText)
    // Select a contrasting backing even when the user starts with a dark custom swatch.
    val luma = ((text ushr 16) and 255) * 299 + ((text ushr 8) and 255) * 587 + (text and 255) * 114
    return FloatingLyricsColors(text, invertRgb(floatingLyricShadowColor, flipShadow),
        floatingInvertText && luma < 128000, flipText, flipShadow)
}
