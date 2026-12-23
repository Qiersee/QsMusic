package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.glass.GlasmioMenuAnchorState
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

/** 展开菜单的一行。[children] 不为空时点开是从这一行长出的二级卡片。 */
@Immutable
data class MorphMenuItem(
    val label: String,
    val icon: Int? = null,
    val checked: Boolean = false,
    val destructive: Boolean = false,
    val children: List<MorphMenuItem> = emptyList(),
    /** 点了不收菜单（例如逐个平台收藏 / 取消收藏）。 */
    val keepOpen: Boolean = false,
    /** 行尾自定义内容（会随状态变化，如实心 / 空心星）；有它时不画 [icon]。 */
    val trailing: (@Composable () -> Unit)? = null,
    val onClick: () -> Unit = {},
)

class MorphMenuState internal constructor() {
    internal var request by mutableStateOf<Request?>(null)
    internal var hiddenKey by mutableStateOf<Any?>(null)

    internal class Request(
        val key: Any,
        val anchor: Rect,
        val items: List<MorphMenuItem>,
        val width: Dp,
        val keyContent: @Composable () -> Unit,
        /** 按键本身没有玻璃底（只有图标），菜单的玻璃从全透明淡入，收回时淡出。 */
        val bare: Boolean = false,
        /** 来源按键的 Glasmio 锚点，菜单从按键本身变形长出、收回按键（Glasmio 原生 source-preview morph）。 */
        val glasmioAnchor: GlasmioMenuAnchorState? = null,
    )

    /** 从 [anchor]（根坐标）长出菜单；[keyContent] 是按键原来的内容，展开时淡出、收回时重现。 */
    fun open(key: Any, anchor: Rect, items: List<MorphMenuItem>, width: Dp = 230.dp, bare: Boolean = false, glasmioAnchor: GlasmioMenuAnchorState? = null, keyContent: @Composable () -> Unit) {
        if (request == null && items.isNotEmpty()) request = Request(key, anchor, items, width, keyContent, bare, glasmioAnchor)
    }

    /** 菜单展开期间藏起原按键（菜单本身就是长大的按键）。 */
    fun isHidden(key: Any) = hiddenKey == key
}

val LocalMorphMenu = staticCompositionLocalOf { MorphMenuState() }

/** 供 [ContextMenuHost] 复用的根部 Glasmio 录制层（API 31+ 非空，免去重复录制 RenderNode）。 */
internal val LocalRootGlasmioBackdrop =
    staticCompositionLocalOf<io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop?> { null }

/**
 * iOS 26 Liquid Glass 下拉菜单：按键本身横向、纵向错开两条弹簧长成菜单，收起时缩回按键原位。
 * 放在应用最外层：整个界面记录成 backdrop，菜单的玻璃取样它做模糊。
 */
@Composable
fun MorphMenuHost(content: @Composable () -> Unit) {
    val state = remember { MorphMenuState() }
    val backdrop = rememberLayerBackdrop()
    CompositionLocalProvider(LocalMorphMenu provides state) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().qsBackdropSource(backdrop)) {
                CompositionLocalProvider(LocalRootGlasmioBackdrop provides glasmioBackdropOf(backdrop)) {
                    content()
                }
            }
            state.request?.let { req ->
                val glasmio = glasmioBackdropOf(backdrop)
                key(req) {
                    // 菜单用 Glasmio 的 iOS 27 液态菜单（本地副本已支持点了不收与行尾内容）；没有桥接背景时退回原来的。
                    if (glasmio != null) {
                        GlasmioMorphMenu(req, glasmio, onClosed = { state.request = null })
                    } else MorphMenuOverlay(
                        req, backdrop,
                        onShown = { state.hiddenKey = req.key },
                        onHidden = { state.hiddenKey = null },
                        onClosed = { state.request = null },
                    )
                }
            }
        }
    }
}

/** 圆形玻璃菜单键：点开后按键长成菜单。 */
@Composable
fun GlassMenuButton(
    backdrop: Backdrop,
    icon: Int,
    contentDescription: String,
    items: () -> List<MorphMenuItem>,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = Qs.colors.label,
    menuWidth: Dp = 230.dp,
) {
    val anchor = rememberMorphAnchor()
    GlassIconButton(
        backdrop, icon, contentDescription,
        onClick = {
            anchor.open(items(), menuWidth) {
                Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(size * 0.5f))
            }
        },
        modifier = modifier.then(anchor.modifier),
        size = size,
        tint = tint,
    )
}

/** 任意按键接入展开菜单：返回给按键用的 Modifier 和打开函数。 */
class MorphAnchor internal constructor(
    private val menu: MorphMenuState,
    private val key: Any,
    private val glasmioAnchor: GlasmioMenuAnchorState,
) {
    internal var bounds by mutableStateOf<Rect?>(null)
    internal var glasmioModifier: Modifier = Modifier
    private val base: Modifier = Modifier
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .graphicsLayer { alpha = if (menu.isHidden(key)) 0f else 1f }
    val modifier: Modifier get() = base.then(glasmioModifier)

    fun open(items: List<MorphMenuItem>, width: Dp = 230.dp, bare: Boolean = false, keyContent: @Composable () -> Unit) {
        bounds?.let { menu.open(key, it, items, width, bare, glasmioAnchor, keyContent) }
    }
}

@Composable
fun rememberMorphAnchor(): MorphAnchor {
    val menu = LocalMorphMenu.current
    val glasmio = rememberGlasmioMenuAnchorState()
    val anchor = remember(menu, glasmio) { MorphAnchor(menu, Any(), glasmio) }
    // 把按键登记成 Glasmio 菜单的来源，菜单展开时从按键本身变形长出。
    anchor.glasmioModifier = Modifier.glasmioMenuAnchor(glasmio)
    return anchor
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

@Composable
private fun MorphMenuOverlay(
    request: MorphMenuState.Request,
    backdrop: Backdrop,
    onShown: () -> Unit,
    onHidden: () -> Unit,
    onClosed: () -> Unit,
) {
    val density = LocalDensity.current
    val colors = Qs.colors
    val scope = rememberCoroutineScope()
    val grow = remember { Animatable(0f) }
    val drop = remember { Animatable(0f) }
    val subProgress = remember { Animatable(0f) }
    val stretch = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var closing by remember { mutableStateOf(false) }
    var sub by remember { mutableStateOf<MorphMenuItem?>(null) }
    var subTop by remember { mutableFloatStateOf(0f) }
    var subRowHeight by remember { mutableFloatStateOf(0f) }
    var origin by remember { mutableStateOf<Offset?>(null) }
    var contentH by remember { mutableIntStateOf(0) }
    var subH by remember { mutableIntStateOf(0) }

    LaunchedEffect(origin != null) {
        if (origin == null) return@LaunchedEffect
        withFrameNanos { }; withFrameNanos { }
        onShown()
        if (closing) return@LaunchedEffect
        launch { grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 520f)) }
        launch { delay(40); drop.animateTo(1f, spring(dampingRatio = 0.74f, stiffness = 340f)) }
    }

    fun close(after: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        scope.launch {
            listOf(
                launch { subProgress.animateTo(0f, spring(dampingRatio = 1f, stiffness = 900f)) },
                // 照 iOS 录屏，收起时先收窄成一颗竖胶囊、再缩回按键（原来是先压扁）。
                launch { grow.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f)) },
                launch { delay(60); drop.animateTo(0f, spring(dampingRatio = 1f, stiffness = 420f)) },
            ).joinAll()
            onHidden()
            withFrameNanos { }; withFrameNanos { }
            onClosed()
        }
        after?.let { action -> scope.launch { delay(110); action() } }
    }

    fun openSub(item: MorphMenuItem, top: Float, rowHeight: Float) {
        sub = item; subTop = top; subRowHeight = rowHeight
        scope.launch { subProgress.animateTo(1f, spring(dampingRatio = 0.76f, stiffness = 460f)) }
    }

    fun closeSub() {
        scope.launch { subProgress.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 620f)); if (!closing) sub = null }
    }

    val onStretch: (Offset?) -> Unit = { d ->
        scope.launch {
            if (d == null) stretch.animateTo(Offset.Zero, spring(dampingRatio = 0.5f, stiffness = 320f))
            else with(density) {
                val reach = 9.dp.toPx(); val soft = 160.dp.toPx()
                stretch.snapTo(Offset(reach * tanh(d.x / soft), reach * tanh(d.y / soft)))
            }
        }
    }

    BackHandler(enabled = !closing) { if (sub != null && subProgress.value > 0.5f) closeSub() else close() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    down.consume()
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach {
                            if ((it.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            it.consume()
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                    if (!moved) {
                        if (sub != null && subProgress.value > 0.5f) closeSub() else close()
                    }
                }
            },
    ) {
        val o = origin ?: return@BoxWithConstraints
        with(density) {
            val a = request.anchor.translate(-o)
            val margin = 8.dp.toPx()
            val wMax = constraints.maxWidth.toFloat()
            val hMax = constraints.maxHeight.toFloat()
            val targetW = request.width.toPx().coerceAtMost(wMax - margin * 2)
            val mainScroll = rememberScrollState()
            val targetH = contentH.toFloat().coerceAtLeast(a.height)
            val fromRight = a.center.x > wMax / 2
            val fromBottom = a.center.y > hMax * 0.62f
            val endLeft = (if (fromRight) a.right - targetW else a.left).coerceIn(margin, (wMax - margin - targetW).coerceAtLeast(margin))
            val endTop = (if (fromBottom) a.bottom - targetH else a.top).coerceIn(margin, (hMax - margin - targetH).coerceAtLeast(margin))
            val gw = grow.value
            val dh = drop.value
            val s = stretch.value
            val width = lerp(a.width, targetW, gw).coerceAtLeast(a.width * 0.7f)
            val height = lerp(a.height, targetH, dh).coerceAtLeast(a.height * 0.7f)
            val left = if (fromRight) lerp(a.right, endLeft + targetW, gw) - width else lerp(a.left, endLeft, gw)
            val top = if (fromBottom) lerp(a.bottom, endTop + targetH, dh) - height else lerp(a.top, endTop, dh)
            val open = min(gw, dh).coerceIn(0f, 1f)
            // 变形途中一直是胶囊（圆角 = 短边一半），快到位才收成 26dp 圆角。
            val radius = lerp(min(width, height) / 2f, 26.dp.toPx(), open * open * open).coerceAtMost(min(width, height) / 2f)
            // 内容很早就出现，跟着外形一起被挤压、带模糊（iOS 录屏里菜单文字在胶囊里是压扁、糊的）。
            val reveal = ((open - 0.06f) / 0.34f).coerceIn(0f, 1f)
            val squeezeX = (width / targetW).coerceIn(0.05f, 1f)
            val squeezeY = (height / targetH.coerceAtLeast(1f)).coerceIn(0.05f, 1f)
            val back = subProgress.value.coerceIn(0f, 1f)
            val base = if (colors.isDark) Color(0xFF2C2C2E) else Color.White
            // 起点与按键的玻璃（GlassSurface：blur 2dp、lens 12/24、glassTint 底色、边缘高光、阴影）完全一致，
            // 再随展开过渡到菜单的厚磨砂；交接那一帧看不出变化。没有玻璃底的按键（bare）则玻璃从全透明淡入。
            // Keep the source button's material through the hand-off, then ease into the menu.
            val material = ((open - .35f) / .65f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val surface = (if (android.os.Build.VERSION.SDK_INT < 31) base.copy(alpha = 0.81f) else androidx.compose.ui.graphics.lerp(colors.glassTint, base.copy(alpha = if (colors.isDark) 0.62f else 0.72f), material)).glassTone(LocalGlassLevel.current)
            val rim = if (colors.isDark) 0.14f else 0.45f
            val glassAlpha = if (request.bare) (open / 0.35f).coerceIn(0f, 1f) else 1f
            val edge = (if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)).let { it.copy(alpha = it.alpha * material) }
            val shape = RoundedCornerShape(radius.toDp())
            val place = Modifier
                .offset { IntOffset((left + s.x).roundToInt(), (top + s.y).roundToInt()) }
                .size(width.toDp(), height.toDp())
                .graphicsLayer {
                    val k = 1f + 0.012f * (abs(s.x) + abs(s.y)) / 9.dp.toPx()
                    scaleX = k; scaleY = k
                }
            Box(
                place
                    .graphicsLayer { alpha = glassAlpha }
                    .drawBackdrop(
                        backdrop = rememberFrostedBackdrop(backdrop),
                        shape = { RoundedRectangle(radius.toDp()) },
                        effects = {
                            vibrancy()
                            blur(lerp(2f, 24f, material).dp.toPx())
                            lens(lerp(12f, 6f, material).dp.toPx(), lerp(24f, 12f, material).dp.toPx())
                        },
                        highlight = { com.kyant.backdrop.highlight.Highlight.Default.copy(alpha = rim * (1f - material)) },
                        shadow = { com.kyant.backdrop.shadow.Shadow(alpha = 0.35f * (1f - material)) },
                        onDrawSurface = { drawRect(surface) },
                    )
                    .border(0.5.dp, edge, shape),
            )
            Box(
                place
                    .clip(shape)
                    .pointerInput(Unit) { detectTapGestures { if (sub != null) closeSub() } },
            ) {
                Box(
                    Modifier
                        .offset { IntOffset((a.left - left).roundToInt(), (a.top - top).roundToInt()) }
                        .size(a.width.toDp(), a.height.toDp())
                        .graphicsLayer { alpha = (1f - gw * 3f).coerceIn(0f, 1f) },
                    contentAlignment = Alignment.Center,
                ) { request.keyContent() }
                Box(
                    Modifier
                        .align(
                            when {
                                fromBottom && fromRight -> Alignment.BottomEnd
                                fromBottom -> Alignment.BottomStart
                                fromRight -> Alignment.TopEnd
                                else -> Alignment.TopStart
                            },
                        )
                        .wrapContentSize(if (fromRight) Alignment.TopEnd else Alignment.TopStart, unbounded = true)
                        .requiredWidth(targetW.toDp())
                        .heightIn(max = (hMax - 2 * margin).coerceAtLeast(1f).toDp())
                        .onSizeChanged { contentH = it.height }
                        .verticalScroll(mainScroll)
                        .graphicsLayer {
                            alpha = reveal * (1f - 0.62f * back)
                            val k = 1f - 0.04f * back
                            scaleX = k * squeezeX; scaleY = k * squeezeY
                            transformOrigin = TransformOrigin(if (fromRight) 1f else 0f, if (fromBottom) 1f else 0f)
                            val blur = (1f - open) * 18.dp.toPx() + back * 3.dp.toPx()
                            renderEffect = if (blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
                        },
                ) {
                    MorphItemList(request.items, header = null, scrollable = mainScroll.maxValue > 0, enabled = reveal > 0.6f && sub == null && !closing, onStretch = onStretch) { item, rowTop, rowH ->
                        if (item.children.isNotEmpty()) openSub(item, rowTop - mainScroll.value, rowH) else if (item.keepOpen) item.onClick() else close(item.onClick)
                    }
                }
            }
            sub?.let { parent ->
                val sp = subProgress.value
                val inset = 6.dp.toPx()
                // 二级菜单限高（最多 360dp 且不超出屏幕上下边距）并支持内部滑动，防止艺人/歌单过多时飞出屏幕外。
                val maxSubH = (hMax - margin * 2).coerceAtMost(360.dp.toPx()).coerceAtLeast(subRowHeight)
                val fullH = subH.toFloat().coerceAtLeast(subRowHeight).coerceAtMost(maxSubH)
                val endSubTop = (top + subTop - inset).coerceIn(margin, (hMax - margin - fullH).coerceAtLeast(margin))
                val sl = lerp(left + inset, left - 2.dp.toPx(), sp)
                val sw = lerp(width - inset * 2, width + 4.dp.toPx(), sp)
                val st = lerp(top + subTop, endSubTop, sp)
                val sh = lerp(subRowHeight, fullH, sp).coerceAtLeast(subRowHeight * 0.6f)
                val subRadius = lerp(14.dp.toPx(), 22.dp.toPx(), sp.coerceIn(0f, 1f))
                val subShape = RoundedCornerShape(subRadius.toDp())
                val subReveal = ((sp - 0.25f) / 0.75f).coerceIn(0f, 1f)
                val subScroll = rememberScrollState()
                Box(
                    Modifier
                        .offset { IntOffset((sl + s.x).roundToInt(), (st + s.y).roundToInt()) }
                        .size(sw.toDp(), sh.toDp())
                        .graphicsLayer {
                            alpha = (sp * 3f).coerceIn(0f, 1f) * ((open - 0.35f) / 0.65f).coerceIn(0f, 1f)
                        }
                        .drawBackdrop(
                            backdrop = rememberFrostedBackdrop(backdrop),
                            shape = { RoundedRectangle(subRadius.toDp()) },
                            effects = { vibrancy(); blur(24.dp.toPx()) },
                            onDrawSurface = { drawRect(base.copy(alpha = if (android.os.Build.VERSION.SDK_INT < 31) 0.84f else if (colors.isDark) 0.80f else 0.86f)) },
                        )
                        .border(0.5.dp, edge, subShape)
                        .clip(subShape)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxSubH.toDp())
                            .verticalScroll(subScroll)
                            .onSizeChanged { subH = it.height }
                            .graphicsLayer { alpha = subReveal * open },
                    ) {
                        MorphItemList(
                            parent.children,
                            header = parent,
                            enabled = subReveal > 0.6f && !closing,
                            scrollable = subScroll.maxValue > 0,
                            onStretch = onStretch,
                            onHeader = { closeSub() },
                        ) { item, _, _ ->
                            if (item.keepOpen) item.onClick() else close(item.onClick)
                        }
                    }
                }
            }
        }
    }
}

/** 菜单行：按下即高亮，滑动时高亮跟着手指，松手选中。 */
@Composable
private fun MorphItemList(
    items: List<MorphMenuItem>,
    header: MorphMenuItem?,
    enabled: Boolean,
    scrollable: Boolean = false,
    onStretch: (Offset?) -> Unit,
    onHeader: () -> Unit = {},
    onPick: (MorphMenuItem, Float, Float) -> Unit,
) {
    val colors = Qs.colors
    val rows = listOfNotNull(header) + items
    val shapeKey = rows.map { it.label }
    val bounds = remember(shapeKey) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val currentRows by rememberUpdatedState(rows)
    var pressed by remember { mutableStateOf<Int?>(null) }
    val hiY = remember { Animatable(0f) }
    val hiH = remember { Animatable(0f) }
    val hiA = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        val target = pressed?.let { bounds[it] }
        if (target == null) { hiA.animateTo(0f, spring(stiffness = 700f)); return@LaunchedEffect }
        if (hiA.value < 0.05f) { hiY.snapTo(target.first); hiH.snapTo(target.second) }
        launch { hiA.animateTo(1f, spring(stiffness = 900f)) }
        launch { hiH.animateTo(target.second, spring(dampingRatio = 0.8f, stiffness = 620f)) }
        hiY.animateTo(target.first, spring(dampingRatio = 0.72f, stiffness = 620f))
    }
    fun activate(i: Int) {
        val r = currentRows.getOrNull(i) ?: return
        val b = bounds[i] ?: (0f to 0f)
        if (header != null && i == 0) onHeader() else onPick(r, b.first, b.second)
    }
    Box(
        Modifier.fillMaxWidth().then(
            if (scrollable) Modifier
            else Modifier.pointerInput(enabled, shapeKey) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(p: Offset): Int? = if (p.x < -24f || p.x > size.width + 24f) null
                    else bounds.entries.firstOrNull { p.y >= it.value.first && p.y < it.value.first + it.value.second }?.key
                    pressed = at(down.position)
                    down.consume()
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) { change.consume(); break }
                        val d = change.position - down.position
                        if (!moved && d.getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved) { pressed = at(change.position); onStretch(d) }
                        change.consume()
                    }
                    onStretch(null)
                    val chosen = pressed
                    pressed = null
                    chosen?.let { activate(it) }
                }
            },
        ),
    ) {
        Box(
            Modifier
                .offset { IntOffset(0, hiY.value.roundToInt()) }
                .padding(horizontal = 6.dp)
                .fillMaxWidth()
                .height(with(LocalDensity.current) { hiH.value.toDp() })
                .graphicsLayer { alpha = hiA.value }
                .clip(RoundedCornerShape(16.dp))
                .background(colors.label.copy(alpha = if (colors.isDark) 0.12f else 0.07f)),
        )
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(6.dp))
            rows.forEachIndexed { i, item ->
                val isHeader = header != null && i == 0
                val tint = if (item.destructive) Color(0xFFFF3B30) else colors.label
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .then(if (scrollable) Modifier.clickable(enabled = enabled) { activate(i) } else Modifier)
                        .onGloballyPositioned { bounds[i] = it.positionInParent().y to it.size.height.toFloat() }
                        .padding(horizontal = 18.dp)
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            onClick(item.label) { activate(i); true }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        item.label,
                        color = if (isHeader) colors.secondaryLabel else tint,
                        fontSize = if (isHeader) 14.sp else 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                    )
                    when {
                        isHeader || item.children.isNotEmpty() -> Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(16.dp), tint = colors.secondaryLabel)
                        item.trailing != null -> item.trailing.invoke()
                        item.checked -> Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = colors.label)
                        item.icon != null -> Icon(painterResource(item.icon), null, Modifier.size(20.dp), tint = tint)
                    }
                }
                if (isHeader) Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
