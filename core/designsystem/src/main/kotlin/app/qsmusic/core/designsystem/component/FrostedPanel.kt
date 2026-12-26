package app.qsmusic.core.designsystem.component

import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import android.graphics.Bitmap
import android.view.PixelCopy
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import app.qsmusic.core.designsystem.theme.Qs
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur

@Composable
private fun panelTint(base: Color): Color {
    val dark = Qs.colors.isDark
    val tone = base.copy(alpha = if (dark) .83f else .87f)
        .glassTone(LocalGlassLevel.current)
    // Protect secondary labels even when the player and the sheet have opposite themes.
    return tone.copy(alpha = tone.alpha.coerceAtLeast(if (dark) .81f else .86f))
}

// Dialog windows have a different Compose owner. Capture only the activity underneath,
// once per presentation/resize, never the dialog's own controls. No full-size bitmap.
@Composable
fun Modifier.frostedDialog(shape: Shape, base: Color): Modifier {
    val window = LocalActivity.current?.window ?: return background(base, shape)
    val host = window.decorView
    val config = LocalConfiguration.current
    val step = LocalDensity.current.density * 5f
    val size = IntSize(host.width, host.height)
    val tint = panelTint(base)
    var image by remember(window, config, size, step) { mutableStateOf<ImageBitmap?>(null) }
    var bounds by remember(window, size) { mutableStateOf(IntRect.Zero) }
    DisposableEffect(window, config, size, step) {
        var active = true
        val secure = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        if (!secure && size.width > 0 && size.height > 0 && host.isAttachedToWindow) {
            val frame = Bitmap.createBitmap((size.width / step).toInt().coerceAtLeast(1),
                (size.height / step).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(window, frame, { result ->
                    if (active && result == PixelCopy.SUCCESS) {
                        soften(frame)
                        image = frame.asImageBitmap()
                    }
                }, host.handler)
            } catch (_: IllegalArgumentException) {
                // The host may not have submitted its first frame. Keep the opaque fallback.
            }
        }
        onDispose { active = false }
    }
    val location = remember(host) { IntArray(2) }
    return onGloballyPositioned {
        host.getLocationOnScreen(location)
        // Glasmio scales its floating sheet about the top-left while animating. Map
        // both corners into sheet coordinates so the far edges remain covered too.
        val start = Offset(location[0].toFloat(), location[1].toFloat())
        val topLeft = it.screenToLocal(start)
        val bottomRight = it.screenToLocal(start + Offset(size.width.toFloat(), size.height.toFloat()))
        if (topLeft.x.isFinite() && topLeft.y.isFinite() && bottomRight.x.isFinite() && bottomRight.y.isFinite()) {
            bounds = IntRect(topLeft.round(), bottomRight.round())
        }
    }.clip(shape).drawBehind {
        drawRect(base)
        image?.let { frame ->
            if (!bounds.isEmpty) drawImage(frame, dstOffset = bounds.topLeft, dstSize = bounds.size)
            drawRect(tint)
        }
    }
}

// A separable, clamped 9 x 9 box filter on the small RGB sample (~72 x 144 on a phone).
private fun soften(frame: Bitmap) {
    val w = frame.width
    val h = frame.height
    val pixels = IntArray(w * h)
    val temp = IntArray(pixels.size)
    frame.getPixels(pixels, 0, w, 0, 0, w, h)
    fun pass(src: IntArray, dst: IntArray, width: Int, height: Int) {
        for (y in 0 until height) for (x in 0 until width) {
            var r = 0
            var g = 0
            var b = 0
            for (d in -4..4) {
                val c = src[y * width + (x + d).coerceIn(0, width - 1)]
                r += (c shr 16) and 255
                g += (c shr 8) and 255
                b += c and 255
            }
            dst[x * height + y] = android.graphics.Color.rgb(r / 9, g / 9, b / 9)
        }
    }
    pass(pixels, temp, w, h)
    pass(temp, pixels, h, w)
    frame.setPixels(pixels, 0, w, 0, 0, w, h)
}

// A Popup owns a separate window. Sample just the strip beneath the pill, never
// the Popup itself. Bound the refresh rate and permit only one request in flight.
@Composable
private fun Modifier.noticeStrip(shape: Shape, base: Color, tint: Color, active: Boolean): Modifier {
    val window = LocalActivity.current?.window ?: return background(base, shape)
    val host = window.decorView
    val step = LocalDensity.current.density * 9f
    val location = remember(host) { IntArray(2) }
    var bounds by remember(host) { mutableStateOf(IntRect.Zero) }
    var image by remember(host) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(host, step, active) {
        if (!active) return@LaunchedEffect
        var pending = false
        val owner = this
        while (isActive) {
            val secure = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
            if (secure || !host.isAttachedToWindow) {
                image = null
                return@LaunchedEffect
            }
            val region = bounds.intersect(IntRect(0, 0, host.width, host.height))
            if (!pending && !region.isEmpty) {
                val frame = Bitmap.createBitmap((region.width / step).toInt().coerceAtLeast(1),
                    (region.height / step).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                pending = true
                try {
                    PixelCopy.request(window, android.graphics.Rect(region.left, region.top, region.right, region.bottom),
                        frame, { result ->
                            pending = false
                            if (owner.isActive && result == PixelCopy.SUCCESS &&
                                window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0) {
                                soften(frame)
                                image = frame.asImageBitmap()
                            }
                        }, host.handler)
                } catch (_: IllegalArgumentException) {
                    pending = false
                    image = null
                }
            }
            delay(if (image == null) 60L else 160L)
        }
    }
    return onGloballyPositioned { coords ->
        host.getLocationOnScreen(location)
        val offset = coords.localToScreen(Offset.Zero)
        if (offset.x.isFinite() && offset.y.isFinite()) {
            bounds = IntRect((offset - Offset(location[0].toFloat(), location[1].toFloat())).round(), coords.size)
        }
    }.clip(shape).drawBehind {
        drawRect(base)
        image?.let {
            drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            drawRect(tint)
        }
    }
}

@Composable
fun Modifier.frostedNotice(source: Backdrop?, shape: Shape, base: Color, active: Boolean): Modifier {
    val tint = base.copy(alpha = .49f).glassTone(LocalGlassLevel.current)
    if (source == null) return noticeStrip(shape, base, tint, active)
    return background(base, shape).drawPlainBackdrop(
        backdrop = rememberFrostedBackdrop(source),
        shape = { shape },
        effects = { blur(36.dp.toPx()) },
        onDrawSurface = { drawRect(tint) },
    )
}

@Composable
internal fun Modifier.frostedPanel(source: Backdrop?, shape: Shape, base: Color): Modifier {
    if (source == null) return background(base, shape)
    val tint = panelTint(base)
    return drawPlainBackdrop(
        backdrop = rememberFrostedBackdrop(source),
        shape = { shape },
        effects = { blur(24.dp.toPx()) },
        onDrawSurface = { drawRect(tint) },
    )
}
