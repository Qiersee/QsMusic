package app.qsmusic.feature.home

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.sizedCover
import app.qsmusic.core.designsystem.theme.DarkQsColors
import app.qsmusic.core.designsystem.theme.LightQsColors
import app.qsmusic.core.designsystem.theme.LocalQsColors
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.launch
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.SingletonImageLoader
import coil3.toBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.roundToInt
import coil3.compose.AsyncImage
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal val NightBase = Color(0xFF060912)
internal val DayBase = Color.White

internal val NightColors = DarkQsColors.copy(
    background = NightBase,
    secondaryBackground = Color(0xFF111725),
    groupedBackground = NightBase,
    glassTint = Color(0x1A141A28),
)

internal val DayHomeColors = LightQsColors.copy(
    background = DayBase,
    secondaryBackground = Color(0xFFF5F5F7),
    groupedBackground = DayBase,
)

@Composable
internal fun heroHeight(): Dp {
    val px = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { px.toDp() } * 0.4f
}

@Composable
internal fun rememberHomeDate(): LocalDate {
    val context = LocalContext.current
    var date by remember { mutableStateOf(homeDate()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { date = homeDate() }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { date = homeDate() }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return date
}

@Composable
internal fun todayLabel(date: LocalDate = rememberHomeDate()): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, date) {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMMdEEEE")
        date.format(DateTimeFormatter.ofPattern(pattern, locale))
    }
}

@Composable
internal fun TodayHero(
    date: LocalDate,
    covers: List<String>,
    height: Dp,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
    dark: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dim by animateFloatAsState(if (pressed) (if (dark) 0.14f else 0.06f) else 0f, tween(if (pressed) 90 else 260), label = "heroPress")
    val surfaceBase = if (dark) NightBase else DayBase
    val titleColor = if (dark) Color.White else Color(0xFF111318)
    val dateColor = if (dark) Color.White.copy(alpha = 0.55f) else Color(0xFF5A6070)
    val colors = app.qsmusic.core.designsystem.theme.qsColorsForPalette(if (dark) NightColors else DayHomeColors)
    CompositionLocalProvider(LocalQsColors provides colors) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen),
        ) {
            CoverWall(covers, Modifier.fillMaxSize().bleedTop(HeroBleed).blurredEdges(HeroBleed))
            Box(Modifier.fillMaxWidth().height(HeroBleed).offset(y = -HeroBleed).background(surfaceBase.copy(alpha = if (dark) 0.55f else 0.72f)))
            Box(
                Modifier.fillMaxSize().background(
                    if (dark) {
                        Brush.verticalGradient(
                            0f to NightBase.copy(alpha = 0.55f),
                            0.22f to NightBase.copy(alpha = 0.24f),
                            0.5f to NightBase.copy(alpha = 0.3f),
                            0.72f to NightBase.copy(alpha = 0.62f),
                            0.86f to NightBase.copy(alpha = 0.66f),
                            0.94f to NightBase.copy(alpha = 0.34f),
                            1f to Color.Transparent,
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to DayBase.copy(alpha = 0.78f),
                            0.22f to DayBase.copy(alpha = 0.32f),
                            0.48f to DayBase.copy(alpha = 0.36f),
                            0.72f to DayBase.copy(alpha = 0.78f),
                            0.88f to DayBase.copy(alpha = 0.94f),
                            1f to DayBase,
                        )
                    },
                ),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = dim }
                    .background(Brush.verticalGradient(0f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent)),
            )
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 20.dp, bottom = 30.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        todayLabel(date),
                        color = dateColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.1.sp,
                        maxLines = 1,
                    )
                    Text(
                        UiText.PicksForYouToday(),
                        pageTitle = true,
                        color = titleColor,
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = if (dark) FontWeight.Medium else FontWeight.SemiBold,
                        letterSpacing = (-0.6).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                HeroPlayButton(canPlay, onPlay, dark = dark, accent = colors.action, Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable
private fun HeroPlayButton(enabled: Boolean, onClick: () -> Unit, dark: Boolean, accent: Color, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, spring(dampingRatio = 0.6f, stiffness = 520f), label = "heroPlayPress")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f, tween(260), label = "heroPlayEnabled")
    Box(
        modifier
            .size(52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
            .shadow(
                if (dark) 14.dp else 12.dp,
                CircleShape,
                ambientColor = if (dark) Color.Black else accent.copy(alpha = 0.35f),
                spotColor = if (dark) Color.Black else accent.copy(alpha = 0.45f),
            )
            .clip(CircleShape)
            .background(if (dark) Color.White else accent)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_play),
            UiText.Play(),
            tint = if (dark) NightBase else Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
internal fun FlowingDay(modifier: Modifier, base: Boolean = true) {
    Box(
        modifier.drawBehind {
            if (base) drawRect(DayBase)
            val w = size.width
            val h = size.height
            val r = maxOf(w, h)
            fun glow(color: Color, x: Float, y: Float, radius: Float) {
                drawCircle(
                    Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(x, y), radius),
                    radius, Offset(x, y),
                )
            }
            glow(Color(0x285690F5), w * 0.20f, h * 0.18f, r * 0.72f)
            glow(Color(0x208C6AF5), w * 0.84f, h * 0.28f, r * 0.64f)
            glow(Color(0x1C34B3E4), w * 0.52f, h * 0.56f, r * 0.58f)
        },
    )
}

@Composable
internal fun FlowingNight(modifier: Modifier, base: Boolean = true) {
    val time = ambientTime()
    Box(
        modifier.drawBehind {
            if (base) drawRect(NightBase)
            val t = (time.floatValue / 48f) % 1f
            val a = 2f * PI.toFloat() * t
            val w = size.width
            val h = size.height
            val r = maxOf(w, h)
            fun glow(color: Color, x: Float, y: Float, radius: Float) {
                drawCircle(
                    Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(x, y), radius),
                    radius, Offset(x, y),
                )
            }
            glow(Color(0x8C24407E), w * (0.22f + 0.16f * sin(a)), h * (0.30f + 0.14f * cos(a)), r * 0.72f)
            glow(Color(0x800E4A5E), w * (0.82f + 0.12f * cos(2 * a)), h * (0.42f + 0.18f * sin(a)), r * 0.64f)
            glow(Color(0x7334245E), w * (0.55f + 0.20f * sin(2 * a + 1.3f)), h * (0.78f + 0.10f * cos(a + 0.6f)), r * 0.58f)
            glow(Color(0x4D1C5A8C), w * (0.40f + 0.22f * cos(a + 2.1f)), h * (0.10f + 0.10f * sin(3 * a)), r * 0.46f)
        },
    )
}

@Composable
private fun CoverWall(covers: List<String>, modifier: Modifier) {
    val time = ambientTime()
    val context = LocalContext.current
    val tilePx = with(LocalDensity.current) { WallTile.roundToPx() }
    val unique = remember(covers) { covers.distinct() }
    val images = remember { mutableStateMapOf<String, WallImage>() }
    LaunchedEffect(unique, tilePx) {
        unique.filter { it !in images }.forEach { url ->
            launch {
                val request = ImageRequest.Builder(context).data(sizedCover(url, tilePx)).size(tilePx).allowHardware(false).build()
                val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
                if (bitmap != null) images[url] = WallImage(bitmap, time.floatValue)
            }
        }
    }
    val slots = remember { WallSlots() }
    SideEffect { slots.update(covers, time.floatValue) }
    val placeholder = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(13, 255, 255, 255) } }
    Box(
        modifier.clipToBounds().drawBehind {
            if (covers.isEmpty()) return@drawBehind
            val now = time.floatValue
            val t = (now / 150f) % 1f
            val stepPx = (WallTile + WallGap).toPx()
            val tile = WallTile.toPx()
            val radius = 9.dp.toPx()
            val diagonal = sqrt(size.width * size.width + size.height * size.height)
            val rows = ceil(diagonal / stepPx).toInt() + 1
            val perRow = ceil(diagonal / stepPx).toInt() + 2
            val loopPx = stepPx * perRow
            val ox = center.x - diagonal / 2f
            val oy = center.y - stepPx * rows / 2f
            val canvas = drawContext.canvas.nativeCanvas
            rotate(-17f, center) {
                for (row in 0 until rows) {
                    val direction = if (row % 2 == 0) -1f else 1f
                    val laps = 2 + row % 3
                    val stagger = if (row % 2 == 0) 0f else 0.5f
                    val y = oy + row * stepPx
                    for (slot in 0 until perRow) {
                        val moved = (slot + stagger) * stepPx + direction * t * laps * loopPx
                        val x = ox + (moved % loopPx + loopPx) % loopPx - stepPx
                        if (x > ox + diagonal || x + tile < ox) continue
                        canvas.drawRoundRect(x, y, x + tile, y + tile, radius, radius, placeholder)
                        val index = slot + row * 7
                        val fade = slots.fade(now)
                        slots.previous(index)?.let { old ->
                            if (fade < 1f) images[old]?.draw(canvas, x, y, tile, radius, (1f - fade) * images[old]!!.alpha(now))
                        }
                        images[slots.current(index)]?.let { it.draw(canvas, x, y, tile, radius, fade * it.alpha(now)) }
                    }
                }
            }
        },
    )
}

private val WallTile = 76.dp
private val WallGap = 10.dp

private class WallImage(bitmap: android.graphics.Bitmap, private val loadedAt: Float) {
    private val side = minOf(bitmap.width, bitmap.height).toFloat()
    private val left = (bitmap.width - side) / 2f
    private val top = (bitmap.height - side) / 2f
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        shader = android.graphics.BitmapShader(bitmap, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
    }

    fun alpha(now: Float): Float = ((now - loadedAt) / 0.7f).coerceIn(0f, 1f)

    fun draw(canvas: android.graphics.Canvas, x: Float, y: Float, tile: Float, radius: Float, alpha: Float) {
        if (alpha <= 0.004f) return
        val s = tile / side
        paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(s, s)
        canvas.translate(-left, -top)
        canvas.drawRoundRect(left, top, left + side, top + side, radius / s, radius / s, paint)
        canvas.restore()
    }
}

private class WallSlots {
    private var current: List<String> = emptyList()
    private var previous: List<String> = emptyList()
    private var changedAt = -10f

    fun update(covers: List<String>, now: Float) {
        if (covers == current) return
        if (current.isNotEmpty()) {
            previous = current
            changedAt = now
        }
        current = covers
    }

    fun fade(now: Float): Float = if (previous.isEmpty()) 1f else ((now - changedAt) / 0.6f).coerceIn(0f, 1f)
    fun current(index: Int): String = current[index % current.size]
    fun previous(index: Int): String? = previous.takeIf { it.isNotEmpty() }?.let { it[index % it.size] }
}

private val HeroBleed = 140.dp

private fun Modifier.bleedTop(bleed: Dp): Modifier = layout { measurable, c ->
    val b = bleed.roundToPx()
    val h = c.maxHeight + b
    val p = measurable.measure(c.copy(minHeight = h, maxHeight = h))
    layout(c.maxWidth, c.maxHeight) { p.place(0, -b) }
}

@Composable
private fun Modifier.blurredEdges(topBleed: Dp = 0.dp): Modifier {
    val content = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    val sharp = rememberGraphicsLayer()
    val outerMask = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    return drawWithContent {
        val radius = 20.dp.toPx()
        val b = topBleed.toPx()
        val hh = (size.height - b).coerceAtLeast(1f)
        fun at(y: Float) = ((b + y * hh) / size.height).coerceIn(0f, 1f)
        val vertical = Brush.verticalGradient(
            0f to Color.Transparent, (b * 0.7f / size.height) to Color.White, at(0.56f) to Color.White, at(0.86f) to Color.Transparent,
        )
        val horizontal = Brush.horizontalGradient(
            0f to Color.Transparent, 0.18f to Color.White, 0.82f to Color.White, 1f to Color.Transparent,
        )
        val bottomFade = Brush.verticalGradient(0f to Color.White, at(0.62f) to Color.White, at(0.93f) to Color.Transparent)
        content.record { this@drawWithContent.drawContent() }
        val down = 4f
        blurred.renderEffect = BlurEffect(radius / down, radius / down, TileMode.Decal)
        blurred.record(androidx.compose.ui.unit.IntSize((size.width / down).toInt().coerceAtLeast(1), (size.height / down).toInt().coerceAtLeast(1))) {
            scale(1f / down, 1f / down, Offset.Zero) { drawLayer(content) }
        }
        sharp.compositingStrategy = CompositingStrategy.Offscreen
        sharp.record {
            drawLayer(content)
            drawRect(vertical, blendMode = BlendMode.DstIn)
            drawRect(horizontal, blendMode = BlendMode.DstIn)
            drawRect(bottomFade, blendMode = BlendMode.DstIn)
        }
        outerMask.compositingStrategy = CompositingStrategy.Offscreen
        outerMask.blendMode = BlendMode.DstOut
        outerMask.record {
            drawRect(vertical)
            drawRect(horizontal, blendMode = BlendMode.DstIn)
        }
        soft.compositingStrategy = CompositingStrategy.Offscreen
        soft.record {
            scale(down, down, Offset.Zero) { drawLayer(blurred) }
            drawLayer(outerMask)
            drawRect(bottomFade, blendMode = BlendMode.DstIn)
        }
        drawLayer(soft)
        drawLayer(sharp)
    }
}

@Composable
internal fun NightTypography(enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val base = androidx.compose.material3.MaterialTheme.typography
    fun TextStyle.lighter(spacing: Float): TextStyle {
        val w = fontWeight ?: FontWeight.Normal
        val lighter = when {
            w.weight >= 700 -> FontWeight.Medium
            w.weight >= 600 -> FontWeight.Normal
            w.weight >= 500 -> FontWeight.Normal
            else -> FontWeight.Light
        }
        return copy(fontWeight = lighter, letterSpacing = spacing.sp)
    }
    val light = base.copy(
        displaySmall = base.displaySmall.lighter(-0.6f),
        headlineMedium = base.headlineMedium.lighter(-0.5f).copy(fontWeight = FontWeight.Normal),
        headlineSmall = base.headlineSmall.lighter(-0.4f).copy(fontWeight = FontWeight.Normal),
        titleLarge = base.titleLarge.lighter(-0.3f),
        titleMedium = base.titleMedium.lighter(-0.2f),
        bodyLarge = base.bodyLarge.lighter(-0.15f),
        bodyMedium = base.bodyMedium.lighter(-0.1f),
        bodySmall = base.bodySmall.lighter(-0.05f),
        labelSmall = base.labelSmall.lighter(0f),
    )
    androidx.compose.material3.MaterialTheme(
        colorScheme = androidx.compose.material3.MaterialTheme.colorScheme,
        shapes = androidx.compose.material3.MaterialTheme.shapes,
        typography = light,
        content = content,
    )
}
