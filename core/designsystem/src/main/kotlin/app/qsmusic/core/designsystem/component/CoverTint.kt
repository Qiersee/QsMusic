package app.qsmusic.core.designsystem.component

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import app.qsmusic.core.designsystem.theme.Qs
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

fun tintPalette(base: Color): TintPalette = TintPalette(
    background = base,
    accent = lerp(base, Color.White, 0.58f),
    band = lerp(base, Color.Black, 0.16f),
)

private val tintCache = LruCache<String, Int>(512)

@Composable
fun rememberCoverTint(url: String?): Color? {
    val context = LocalContext.current
    if (url == null) return null
    val cached = remember(url) { tintCache[url]?.let { Color(it) } }
    val color by produceState(cached, url) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        val request = ImageRequest.Builder(context).data(sizedCover(url, 96)).size(96).allowHardware(false).build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@produceState
        val argb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { dominantTint(bitmap) }
        tintCache.put(url, argb)
        value = Color(argb)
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

@Composable
fun LightStatusBarIcons(enabled: Boolean = true) {
    val view = LocalView.current
    val dark = Qs.colors.isDark
    DisposableEffect(enabled, dark) {
        val token = Any()
        if (enabled) StatusBarRequests.tokens.add(token)
        StatusBarRequests.apply(view, dark)
        onDispose {
            StatusBarRequests.tokens.remove(token)
            StatusBarRequests.apply(view, dark)
        }
    }
}

fun reapplyStatusBarIconRequests(window: android.view.Window) {
    if (StatusBarRequests.tokens.isNotEmpty()) {
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
    }
}

private object StatusBarRequests {
    val tokens = mutableStateListOf<Any>()
    fun apply(view: android.view.View, dark: Boolean) {
        val window = (view.context as? Activity)?.window ?: return
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = tokens.isEmpty() && !dark
    }
}
