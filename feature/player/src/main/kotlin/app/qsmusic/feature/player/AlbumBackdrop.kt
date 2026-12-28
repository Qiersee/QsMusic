package app.qsmusic.feature.player

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import app.qsmusic.core.data.player.AudioLevelMeter
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** False while the full-screen player covers the app, so hidden animations can pause. */
val LocalMusicMotionActive = staticCompositionLocalOf { true }

// The animated background needs only a color field. Filter once per cover, not on every frame.
private fun softArtwork(input: android.graphics.Bitmap): android.graphics.Bitmap {
    var level = input
    for (side in intArrayOf(96, 48, 24, 12, 6)) {
        level = android.graphics.Bitmap.createScaledBitmap(level, side, side, true)
    }
    val result = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(result)
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(level, null, android.graphics.Rect(0, 0, 64, 64), paint)
    // Feather the rotating tiles so their rectangular edges never cross the lyrics.
    paint.shader = android.graphics.RadialGradient(
        32f, 32f, 32f, intArrayOf(-1, -1, 0), floatArrayOf(0f, 0.46f, 1f),
        android.graphics.Shader.TileMode.CLAMP,
    )
    paint.blendMode = android.graphics.BlendMode.DST_IN
    canvas.drawRect(0f, 0f, 64f, 64f, paint)
    return result
}

internal data class ArtLayer(val key: String, val image: ImageBitmap, val color: Color, val weight: Float)

/** One scene per playback host. Opening the sheet reuses its preload and pending blend. */
internal class ArtworkScene {
    var layers by mutableStateOf<List<ArtLayer>>(emptyList())
    var changedAt by mutableLongStateOf(0L)
    private val BLEND_MS = 1600f

    fun blend(time: Long): Float =
        ((time - changedAt) / BLEND_MS).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    suspend fun publish(key: String, image: ImageBitmap) {
        val last = layers.lastOrNull()
        if (last?.key == key && last.image === image) return
        val color = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { averageColor(image) }
        // Another backdrop may have published the same image while pixels were read.
        val current = layers.lastOrNull()
        if (current?.key == key && current.image === image) return
        val now = SystemClock.elapsedRealtime()
        val p = blend(now)
        val old = if (p >= 0.999f) {
            listOfNotNull(current?.copy(weight = 1f))
        } else {
            layers
                .mapIndexed { i, art -> art.copy(weight = if (i == layers.lastIndex) p else art.weight * (1f - p)) }
                .filter { it.weight > .001f }
        }
        val newest = ArtLayer(key, image, color, 1f)
        // Bound offscreen passes on rapid skips. Normalize the retained light contribution.
        val retained = if (old.size <= 2) old else {
            val top = old.sortedByDescending { it.weight }.take(2)
            val total = top[0].weight + top[1].weight
            top.map { it.copy(weight = it.weight / total) }
        }
        layers = retained + newest
        changedAt = if (old.isEmpty()) now - BLEND_MS.toLong() else now
        if (old.isNotEmpty()) {
            try {
                delay(BLEND_MS.toLong())
            } finally {
                if (layers.lastOrNull() === newest && blend(SystemClock.elapsedRealtime()) >= .999f) {
                    layers = listOf(newest)
                }
            }
        }
    }

    private fun averageColor(image: ImageBitmap): Color {
        val px = image.toPixelMap()
        var r = 0f; var g = 0f; var b = 0f; var n = 0
        for (y in 0 until px.height step 8) for (x in 0 until px.width step 8) {
            val c = px[x, y]; r += c.red; g += c.green; b += c.blue; n++
        }
        n = n.coerceAtLeast(1)
        return Color(r / n, g / n, b / n)
    }
}

/** Follows the system "animator duration scale", so reduced-motion users get a still background. */
@Composable
fun rememberMotionEnabled(): Boolean {
    val context = LocalContext.current
    val motion = remember { mutableStateOf(animationsOn(context)) }
    DisposableEffect(context) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { motion.value = animationsOn(context) }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return motion.value
}

private fun animationsOn(context: android.content.Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

private suspend fun loadArtwork(context: android.content.Context, url: String): ImageBitmap? {
    val request = ImageRequest.Builder(context).data(url).size(300).allowHardware(false).build()
    val image = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image ?: return null
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val bitmap = image.toBitmap()
        (if (android.os.Build.VERSION.SDK_INT < 31) softArtwork(bitmap) else bitmap).asImageBitmap()
    }
}

/**
 * Apple Music's moving background: the cover, enlarged, saturated and heavily blurred,
 * drawn as a few slowly drifting and rotating layers.
 */
@Composable
internal fun AlbumBackdrop(scene: ArtworkScene, modifier: Modifier = Modifier, isPlaying: Boolean = true, animated: Boolean = true) {
    RenderAlbumScene(scene, modifier, isPlaying, animated, app.qsmusic.core.designsystem.theme.LocalDisplay.current)
}

@Composable
fun AlbumMotionPreview(coverUrl: String?, playing: Boolean, options: app.qsmusic.core.model.DisplayOptions, animated: Boolean) {
    val context = LocalContext.current
    val scene = remember(coverUrl) { ArtworkScene() }
    LaunchedEffect(scene) {
        val loaded = coverUrl?.let { loadArtwork(context, it) }
        if (loaded != null) scene.publish(coverUrl, loaded)
        else {
            val sample = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
            val paint = android.graphics.Paint()
            paint.shader = android.graphics.LinearGradient(0f, 0f, 58f, 52f,
                intArrayOf(0xff172747.toInt(), 0xff505ca7.toInt(), 0xffdf7769.toInt(), 0xffffc493.toInt()),
                null, android.graphics.Shader.TileMode.CLAMP)
            android.graphics.Canvas(sample).drawPaint(paint)
            scene.publish("sample", softArtwork(sample).asImageBitmap())
        }
    }
    val paused = app.qsmusic.core.designsystem.component.LocalAmbientMotionPaused.current
    RenderAlbumScene(scene, Modifier.fillMaxSize(), playing, animated && !paused.value, options, preview = true)
}

@Composable
private fun RenderAlbumScene(scene: ArtworkScene, modifier: Modifier, isPlaying: Boolean, animated: Boolean,
    options: app.qsmusic.core.model.DisplayOptions, preview: Boolean = false) {
    val motion = animated && rememberMotionEnabled()
    var frame by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var reactLevel by remember { mutableFloatStateOf(0f) }
    var reactPulse by remember { mutableFloatStateOf(0f) }
    val lifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val active = (preview || LocalMusicMotionActive.current) && lifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val sceneChangedAt = scene.changedAt
    val hasImage = scene.layers.isNotEmpty()
    LaunchedEffect(motion, active, isPlaying, sceneChangedAt, options, hasImage) {
        if (!motion || !active || !hasImage) return@LaunchedEffect
        while (isActive) {
            val now = SystemClock.elapsedRealtime()
            frame = now
            if (options.intensity == 0 && (options.speed == 0 || (!isPlaying && !preview)) && scene.blend(now) >= .999f) {
                reactLevel = 0f
                reactPulse = 0f
                break
            }
            val reactive = isPlaying && options.intensity > 0
            if (reactive) AudioLevelMeter.request()
            val demo = if (preview && !isPlaying) kotlin.math.exp(-(now % 540L) / 105.0).toFloat() else 0f
            val targetL = (if (reactive) AudioLevelMeter.level else demo * .7f) * options.gain
            val targetP = (if (reactive) AudioLevelMeter.pulse else demo) * options.gain
            reactLevel += (targetL - reactLevel) * (0.28f * options.response / 100f)
            reactPulse += (targetP - reactPulse) * (0.36f * options.response / 100f)
            if (reactive && !preview) AudioLevelMeter.decay()
            if (!preview && !isPlaying && scene.blend(now) >= 0.999f && reactLevel < 0.002f && reactPulse < 0.002f) {
                reactLevel = 0f
                reactPulse = 0f
                break
            }
            delay(33L)
        }
    }
    val filter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply {
            setToSaturation(1.85f)
            for (row in 0..2) for (column in 0..4) this[row, column] *= .72f
        })
    }
    val blendPaint = remember { Paint().apply { blendMode = BlendMode.Plus } }
    BoxWithConstraints(modifier) {
        // The flowing layer is heavily blurred. Keep the same on-screen blur radius,
        // and keep full-resolution type, video, static art and overlays outside it.
        val divisor = backdropDivisor(constraints.maxWidth, constraints.maxHeight,
            !preview && motion && android.os.Build.VERSION.SDK_INT >= 31)
        val sx = backdropScale(constraints.maxWidth, divisor)
        val sy = backdropScale(constraints.maxHeight, divisor)
        Canvas(
            Modifier
                .size(maxWidth / divisor, maxHeight / divisor)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f); scaleX = sx; scaleY = sy
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        val radius = if (preview) size.minDimension * .24f else 72.dp.toPx() / divisor
                        renderEffect = BlurEffect(radius.coerceAtLeast(1f), radius.coerceAtLeast(1f), TileMode.Mirror)
                    }
                },
        ) {
            val now = frame
            val p = if (motion) scene.blend(now) else 1f
            val layers = scene.layers
            if (layers.isEmpty()) {
                drawRect(Color(0xFF30303B))
                return@Canvas
            }
            val seconds = if (motion) now / 1000.0 * options.speed / 100.0 * (if (options.reverse) -1 else 1) else 0.0
            val level = if (motion && options.intensity > 0) reactLevel else 0f
            val pulse = if (motion && options.intensity > 0) reactPulse else 0f
            if (layers.size == 1 || p >= 0.999f) {
                val layer = layers.last()
                drawRect(lerp(layer.color, Color.Black, (.55f - pulse * .06f * options.light / 100f).coerceIn(.42f, .55f)))
                drawAlbum(layer.image, seconds, filter, level, pulse, options)
            } else {
                layers.forEachIndexed { i, layer ->
                    val weight = if (i == layers.lastIndex) p else layer.weight * (1f - p)
                    if (weight > .001f) {
                        blendPaint.alpha = weight
                        drawContext.canvas.saveLayer(Rect(Offset.Zero, size), blendPaint)
                        drawRect(lerp(layer.color, Color.Black, (.55f - pulse * .06f * options.light / 100f).coerceIn(.42f, .55f)))
                        drawAlbum(layer.image, seconds, filter, level, pulse, options)
                        drawContext.canvas.restore()
                    }
                }
            }
        }
        // Up to 0.08 lift at 200% light, quantized in steps of 1/200.
        val scrims = remember { arrayOfNulls<Brush>(33) }
        // Re-record the full-screen gradient only when its quantized opacity changes.
        val scrimStep by remember(motion, options.light, options.intensity) {
            derivedStateOf {
                if (!motion || options.intensity == 0) 0 else
                    ((options.light / 100f) * (reactPulse * .065f + reactLevel * .025f)
                        .coerceIn(0f, .08f) * 200f).roundToInt().coerceIn(scrims.indices)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val step = scrimStep
            val brush = scrims[step] ?: run {
                val lift = step / 200f
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = (.14f - lift * .7f).coerceAtLeast(.06f)),
                        Color.Black.copy(alpha = (.30f - lift).coerceAtLeast(.20f)),
                        Color.Black.copy(alpha = (.50f - lift * .8f).coerceAtLeast(.40f)),
                    ),
                ).also { scrims[step] = it }
            }
            drawRect(brush)
        }
    }
}

private fun DrawScope.drawAlbum(image: ImageBitmap, time: Double, filter: ColorFilter, level: Float, pulse: Float, options: app.qsmusic.core.model.DisplayOptions) {
    for (i in 0..3) {
        val speed = 0.24 - i * 0.042
        val a = time * speed * (if (i % 2 == 1) -1.0 else 1.0) + i * 1.65
        val cx = size.width * (.5 + .34 * options.drift / 100.0 * cos(a)).toFloat()
        val cy = size.height * (.48 + .30 * options.drift / 100.0 * sin(a * 0.85 + i * 0.6)).toFloat()
        val breathe = 1f + 0.12f * options.breathing / 100f * sin(time * 0.38 + i * 1.4).toFloat() + (level * 0.035f + pulse * 0.045f) * options.zoom / 100f
        val edge = size.maxDimension * (1.28f - i * 0.14f) * breathe
        rotate(((a * 180.0 / PI * 0.9) % 360.0).toFloat(), Offset(cx, cy)) {
            drawImage(
                image,
                dstOffset = IntOffset((cx - edge / 2).roundToInt(), (cy - edge / 2).roundToInt()),
                dstSize = IntSize(edge.roundToInt(), edge.roundToInt()),
                colorFilter = filter,
                alpha = (if (i == 0) 0.95f else 0.72f + pulse * 0.08f * options.light / 100f).coerceAtMost(1f),
            )
        }
    }
}

@Composable
internal fun rememberAlbumScene(coverUrl: String?): ArtworkScene {
    val context = LocalContext.current
    val scene = remember { ArtworkScene() }
    LaunchedEffect(coverUrl) {
        val image = coverUrl?.let { loadArtwork(context, it) }
        if (image != null) scene.publish(coverUrl, image)
        else scene.layers = emptyList()
    }
    return scene
}

internal fun backdropDivisor(width: Int, height: Int, flowingBlur: Boolean): Int =
    if (flowingBlur && minOf(width, height) >= 600) 6 else 4

internal fun backdropScale(pixels: Int, divisor: Int): Float =
    if (pixels <= 0) divisor.toFloat() else pixels.toFloat() / (pixels.toFloat() / divisor).roundToInt().coerceAtLeast(1)
