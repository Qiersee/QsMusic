package app.qsmusic.core.designsystem.component

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import app.qsmusic.core.designsystem.theme.QsColorContrast
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import android.util.LruCache
import kotlin.math.pow


@Immutable
data class TintPalette(
    val background: Color,
    val label: Color = Color.White,
    val secondary: Color = Color.White.copy(alpha = 0.62f),
    val accent: Color,
    val divider: Color = Color.White.copy(alpha = 0.14f),
    val buttonFill: Color = Color.White.copy(alpha = 0.16f),
    val rowHighlight: Color = Color.White.copy(alpha = 0.09f),
    val placeholder: Color = Color.White.copy(alpha = 0.10f),
    val band: Color,
)

private val NeutralTint = Color(0xFF3A3A3E)

fun tintPalette(base: Color): TintPalette {
    val opaqueBase = base.copy(alpha = 1f)
    val band = lerp(opaqueBase, Color.Black, 0.16f)
    val label = QsColorContrast.pickReadableOnColor(opaqueBase)
    val secondaryCandidate = label.copy(alpha = 0.78f)
    val secondary = if (QsColorContrast.contrastRatio(secondaryCandidate, opaqueBase) >= QsColorContrast.MIN_TEXT_CONTRAST) {
        secondaryCandidate
    } else {
        label.copy(alpha = 0.88f)
    }
    val rawAccent = lerp(opaqueBase, label, 0.62f)
    val accent = QsColorContrast.solveReadableForeground(
        seed = rawAccent,
        surfaces = listOf(opaqueBase, band),
        isDark = label == QsColorContrast.LightInk,
        fallback = label,
        minRatio = QsColorContrast.MIN_TEXT_CONTRAST,
    )
    return TintPalette(
        background = opaqueBase,
        label = label,
        secondary = secondary,
        accent = accent,
        band = band,
    )
}

private val tintCache = LruCache<String, Int>(512)

@Composable
fun rememberCoverTint(url: String?, ownerKey: String? = url): Color? {
    val context = LocalContext.current
    if (url.isNullOrBlank()) return null
    val cached = remember(url) { tintCache[url]?.let { Color(it) } }
    val color by produceState<Color?>(initialValue = cached, key1 = url, key2 = ownerKey) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = null
        val result = try {
            val request = ImageRequest.Builder(context).data(sizedCover(url, 96)).size(96).allowHardware(false).build()
            val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            if (bitmap != null) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { dominantTint(bitmap) }
            } else null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (result != null) {
            tintCache.put(url, result)
            value = Color(result)
        }
    }
    return color
}

@Composable
fun rememberTintPalette(url: String?): TintPalette {
    val tint = rememberCoverTint(url)
    val animated by animateColorAsState(tint ?: NeutralTint, tween(600), label = "coverTint")
    return remember(animated) { tintPalette(animated) }
}

private fun dominantTint(bitmap: Bitmap): Int {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val hsl = FloatArray(3)
    var r = 0.0; var g = 0.0; var b = 0.0; var total = 0.0
    var pr = 0.0; var pg = 0.0; var pb = 0.0
    for (p in pixels) {
        val cr = (p shr 16) and 0xFF
        val cg = (p shr 8) and 0xFF
        val cb = p and 0xFF
        pr += cr; pg += cg; pb += cb
        ColorUtils.RGBToHSL(cr, cg, cb, hsl)
        val l = hsl[2]
        if (l < 0.12f || l > 0.92f) continue
        val weight = (hsl[1].toDouble().pow(1.6) + 0.04) * (1.0 - kotlin.math.abs(l - 0.5) * 0.8)
        r += cr * weight; g += cg * weight; b += cb * weight; total += weight
    }
    val (fr, fg, fb) = if (total > 1e-3) Triple(r / total, g / total, b / total)
    else Triple(pr / pixels.size, pg / pixels.size, pb / pixels.size)
    ColorUtils.RGBToHSL(fr.toInt(), fg.toInt(), fb.toInt(), hsl)
    hsl[1] = hsl[1].coerceAtMost(0.72f)
    hsl[2] = hsl[2].coerceIn(0.24f, 0.40f)
    return ColorUtils.HSLToColor(hsl)
}
