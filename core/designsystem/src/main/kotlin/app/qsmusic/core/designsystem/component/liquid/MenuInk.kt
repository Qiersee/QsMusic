package app.qsmusic.core.designsystem.component.liquid

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.PixelCopy
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntRect
import app.qsmusic.core.designsystem.theme.QsColorContrast
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal data class MenuInk(val icon: Color, val label: Color, val mixedLabel: Boolean = false)

/** Preserve the preferred ink when possible, including a custom selected hue. */
internal fun menuInk(seed: Color, background: Color): Color {
    val fallback = QsColorContrast.pickReadableOnColor(background, Color.White, Color.Black)
    if (QsColorContrast.contrastRatio(seed, background) >= 5.0) return seed
    if (maxOf(seed.red, seed.green, seed.blue) - minOf(seed.red, seed.green, seed.blue) < .06f) return fallback
    return QsColorContrast.solveReadableForeground(
        seed, listOf(background), isDark = fallback == Color.White, fallback = fallback, minRatio = 5.0,
    )
}

// Sample in visual order, then map back to the menu's bottom-up indices. Keep the
// glyphs and the curved outer edge from dominating the estimate by taking a median.
private const val Width = 25
private const val Row = 32
internal fun readMenuInks(
    count: Int, selected: Int, label: Color, accent: Color, pixel: (Int, Int) -> Color,
): List<MenuInk> = List(count) { index ->
    val top = (count - 1 - index) * Row
    val seed = if (index == selected) accent else label
    // Reuse the row buffer. Read the two shoulders of the text instead of
    // including the glyphs themselves in the estimate of the underlying glass.
    val samples = DoubleArray(57)
    val tones = LongArray(57)
    fun sample(vararg rows: Int): Color {
        var n = 0
        for (y in rows) for (x in 3..21) {
            val tone = pixel(x, top + y)
            tones[n] = tone.value.toLong()
            samples[n++] = QsColorContrast.relativeLuminance(tone)
        }
        // Sort this small fixed sample in place, without boxing every pixel.
        for (i in 1 until n) {
            val value = samples[i]
            val argb = tones[i]
            var j = i
            while (j > 0 && samples[j - 1] > value) {
                samples[j] = samples[j - 1]
                tones[j] = tones[j - 1]
                j--
            }
            samples[j] = value
            tones[j] = argb
        }
        val median = n / 2
        val light = samples[median] < .179
        val edge = if (light) n - 1 - n / 10 else n / 10
        val reference = if ((samples[edge] < .179) == light) edge else median
        return menuInk(seed, Color(tones[reference].toULong()))
    }
    val icon = sample(8, 10, 12)
    val text = sample(20, 28)
    val ink = QsColorContrast.relativeLuminance(text)
    // A narrow dark stripe can affect a whole letter. Exclude only one
    // outlier on either side of the 38 samples, not three adjacent columns.
    val low = samples[1]
    val high = samples[36]
    val weakest = if (ink > .18) (ink + .05) / (high + .05) else (low + .05) / (ink + .05)
    MenuInk(icon, text, mixedLabel = weakest < 4.8)
}

/** One small, window-local read per settled liquid menu. No polling or stored artwork. */
@Composable
internal fun rememberMenuInks(
    area: IntRect?, count: Int, selected: Int, label: Color, accent: Color,
): List<MenuInk>? {
    val window = LocalActivity.current?.window ?: return null
    val host = window.decorView
    var inks by remember(window, area, count, selected, label, accent) { mutableStateOf<List<MenuInk>?>(null) }
    LaunchedEffect(window, area, count, selected, label, accent) {
        if (area == null || area.width <= 0 || area.height <= 0 || count <= 0) return@LaunchedEffect
        withFrameNanos { }
        if (!host.isAttachedToWindow || window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 ||
            area.left < 0 || area.top < 0 || area.right > host.width || area.bottom > host.height) return@LaunchedEffect
        val rect = Rect(area.left, area.top, area.right, area.bottom)
        val image = Bitmap.createBitmap(Width, Row * count, Bitmap.Config.ARGB_8888)
        val result = suspendCancellableCoroutine { continuation ->
            try {
                PixelCopy.request(window, rect, image, { status ->
                    if (continuation.isActive) continuation.resume(status) else image.recycle()
                }, host.handler)
            } catch (_: IllegalArgumentException) {
                continuation.resume(PixelCopy.ERROR_SOURCE_INVALID)
            }
        }
        try {
            if (isActive && result == PixelCopy.SUCCESS) {
                val pixels = IntArray(image.width * image.height)
                image.getPixels(pixels, 0, Width, 0, 0, Width, image.height)
                inks = readMenuInks(count, selected, label, accent) { x, y -> Color(pixels[y * Width + x]) }
            }
        } finally {
            image.recycle()
        }
    }
    return inks
}

