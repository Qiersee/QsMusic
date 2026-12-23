package app.qsmusic.core.designsystem.component

import android.os.Build
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 二级菜单的一项。 */
data class MenuAction(
    val label: String,
    val icon: Int,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** 换成从按键长出的菜单的项。 */
fun List<MenuAction>.toMorphItems(): List<MorphMenuItem> = map { MorphMenuItem(it.label, it.icon, destructive = it.destructive, onClick = it.onClick) }

/** 弹出二级菜单的入口，由 [ContextMenuHost] 提供。支持 iOS 风格的「长按缓增模糊 → 瞬间轻弹增强模糊 + 液态玻璃菜单」。 */
class ContextMenuState internal constructor() {
    internal var peek by mutableStateOf<Peek?>(null)
    internal var request by mutableStateOf<Request?>(null)
    internal var closing by mutableStateOf(false)

    internal class Peek(val anchor: Rect, val preview: @Composable () -> Unit)
    internal class Request(
        val anchor: Rect,
        val title: String?,
        val actions: List<MenuAction>,
        val preview: (@Composable () -> Unit)? = null,
    )

    /** 阶段 1：用户长按蓄力，目标缓慢变大、背景逐渐模糊。 */
    fun beginPeek(anchor: Rect, preview: @Composable () -> Unit) {
        if (request == null) {
            closing = false
            peek = Peek(anchor, preview)
        }
    }

    /** 蓄力中断：平滑回落。 */
    fun cancelPeek() {
        peek = null
    }

    /** 阶段 2：瞬间小幅弹出放大、增强模糊并弹出统一液态玻璃菜单。 */
    fun commitMenu(
        anchor: Rect,
        actions: List<MenuAction>,
        title: String? = null,
        preview: (@Composable () -> Unit)? = null,
    ) {
        closing = false
        peek = null
        request = Request(anchor, title, actions, preview)
    }

    /** 菜单开始关闭瞬间调用：与菜单收起并行回落，消除返回后摇。 */
    internal fun beginClose() {
        closing = true
    }

    /** 在 [anchor]（根坐标，boundsInRoot）旁边弹出菜单。 */
    fun show(anchor: Rect, actions: List<MenuAction>, title: String? = null) {
        commitMenu(anchor, actions, title, preview = null)
    }

    fun dismiss() {
        closing = false
        peek = null
        request = null
    }
}

val LocalContextMenu = staticCompositionLocalOf<ContextMenuState> { error("ContextMenuHost missing") }

/**
 * 长按弹出的 iOS 风格液态玻璃上下文菜单：
 * - 长按阶段（peek）：目标缓慢放大（1.0 → 1.038）、背景轻微模糊；
 * - 触发阶段（pop）：目标瞬间轻弹放大（1.038 → 1.068）、若靠近底边则顺滑上移留白，菜单严格落在封面下方绝不遮挡；
 * - 收起阶段：菜单关闭瞬间同步并行回落（临界阻尼高刚度弹簧，几乎无后摇）。
 */
@Composable
fun ContextMenuHost(content: @Composable () -> Unit) {
    val state = remember { ContextMenuState() }
    val peekAnim = remember { Animatable(0f) }
    val popAnim = remember { Animatable(0f) }

    val activePeek = state.peek
    val activeReq = state.request
    val isClosing = state.closing
    var shownReq by remember { mutableStateOf<ContextMenuState.Request?>(null) }
    var shownPreview by remember { mutableStateOf<Pair<Rect, @Composable () -> Unit>?>(null) }

    LaunchedEffect(activePeek, activeReq, isClosing) {
        when {
            activeReq != null && !isClosing -> {
                if (shownReq != null && shownReq != activeReq && popAnim.value > 0.01f) {
                    popAnim.snapTo(0f)
                }
                shownReq = activeReq
                activeReq.preview?.let { shownPreview = activeReq.anchor to it }
                // 保持蓄力满值，瞬间清脆弹出菜单与增强模糊
                peekAnim.snapTo(1f)
                popAnim.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 640f))
            }
            activePeek != null && !isClosing -> {
                shownPreview = activePeek.anchor to activePeek.preview
                popAnim.snapTo(0f)
                peekAnim.animateTo(1f, tween(210, easing = FastOutSlowInEasing))
            }
            else -> {
                // 并行临界阻尼高速回落，消除返回后摇
                val returnSpec = spring<Float>(dampingRatio = 0.96f, stiffness = 860f)
                coroutineScope {
                    if (popAnim.value > 0.005f) launch { popAnim.animateTo(0f, returnSpec) }
                    if (peekAnim.value > 0.005f) launch { peekAnim.animateTo(0f, returnSpec) }
                }
                popAnim.snapTo(0f)
                peekAnim.snapTo(0f)
                if (state.request == null && state.peek == null) {
                    shownReq = null
                    shownPreview = null
                }
            }
        }
    }

    val blurActive = peekAnim.value > 0.005f || popAnim.value > 0.005f
    val density = LocalDensity.current
    val rootGlasmio = LocalRootGlasmioBackdrop.current
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() }

    CompositionLocalProvider(LocalContextMenu provides state) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenH = constraints.maxHeight.toFloat()
            val safeTop = statusTopPx + with(density) { 16.dp.toPx() }
            val safeBottom = (screenH - navBottomPx - with(density) { 20.dp.toPx() }).coerceAtLeast(safeTop + 120f)
            val gapPx = with(density) { 14.dp.toPx() }

            // 当歌单卡片靠近屏幕底部时，弹出阶段顺滑将其向上微移，确保液态玻璃菜单始终完整显示在封面下方且绝不遮挡。
            val reqForLayout = activeReq ?: shownReq
            val targetShiftY = remember(reqForLayout, safeTop, safeBottom, gapPx, density) {
                if (reqForLayout == null || reqForLayout.preview == null) 0f else {
                    val a = reqForLayout.anchor
                    val extraH = a.height * 0.034f
                    val rawBottom = a.bottom + extraH
                    val rawTop = a.top - extraH
                    val estMenuH = with(density) { (reqForLayout.actions.size * 42 + 28).dp.toPx() }
                    val overflow = (rawBottom + gapPx + estMenuH) - safeBottom
                    if (overflow > 0f) (-overflow).coerceAtLeast(safeTop - rawTop) else 0f
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (blurActive && Build.VERSION.SDK_INT >= 31) {
                            val blurDp = 7.dp * peekAnim.value + 11.dp * popAnim.value
                            val px = blurDp.toPx()
                            renderEffect = if (px > 0.5f) BlurEffect(px, px, TileMode.Clamp) else null
                        }
                    },
            ) {
                content()
            }
            if (blurActive) {
                ContextMenuOverlay(
                    state = state,
                    peekProgress = peekAnim.value,
                    popProgress = popAnim.value,
                    previewShiftY = targetShiftY * popAnim.value,
                    preview = shownPreview,
                    request = if (rootGlasmio != null) null else shownReq,
                    density = density,
                )
            }
            // API 31+：弹出与全应用一致的 Glasmio 统一液态玻璃菜单，锚定于放大且上移后的封面正下方（绝不遮挡封面）。
            if (activeReq != null && rootGlasmio != null) {
                key(activeReq) {
                    val menuAnchor = remember(activeReq, targetShiftY, gapPx, safeTop, safeBottom, density) {
                        val a = activeReq.anchor
                        if (activeReq.preview != null) {
                            val extraH = a.height * 0.034f
                            val y = (a.bottom + extraH + targetShiftY + gapPx).coerceIn(
                                safeTop,
                                (safeBottom - with(density) { 48.dp.toPx() }).coerceAtLeast(safeTop),
                            )
                            Rect(a.left, y, a.right, y)
                        } else {
                            a
                        }
                    }
                    val morphReq = remember(activeReq, menuAnchor) {
                        MorphMenuState.Request(
                            key = activeReq,
                            anchor = menuAnchor,
                            items = activeReq.actions.toMorphItems(),
                            width = 228.dp,
                            keyContent = {},
                        )
                    }
                    GlasmioMorphMenu(
                        request = morphReq,
                        backdrop = rootGlasmio,
                        forceBelowAnchor = activeReq.preview != null,
                        onClosing = { state.beginClose() },
                        onClosed = { state.dismiss() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ContextMenuOverlay(
    state: ContextMenuState,
    peekProgress: Float,
    popProgress: Float,
    previewShiftY: Float,
    preview: Pair<Rect, @Composable () -> Unit>?,
    request: ContextMenuState.Request?,
    density: androidx.compose.ui.unit.Density,
) {
    BackHandler(enabled = state.request != null || state.peek != null) { state.dismiss() }
    var menuHeight by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth
        val screenH = constraints.maxHeight
        val scrimAlpha = (0.10f * peekProgress + 0.16f * popProgress).coerceIn(0f, 0.30f)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .then(
                    if (request != null) Modifier.pointerInput(Unit) { detectTapGestures { state.dismiss() } }
                    else Modifier,
                ),
        )

        // 被长按的目标预览浮在模糊层上方：阶段 1 缓慢变大，阶段 2 瞬间轻弹放大并按需上移留白
        preview?.let { (anchor, previewContent) ->
            val scale = 1f + 0.038f * peekProgress + 0.030f * popProgress
            val elevDp = (5f * peekProgress + 14f * popProgress).dp
            Box(
                Modifier
                    .offset { IntOffset(anchor.left.roundToInt(), (anchor.top + previewShiftY).roundToInt()) }
                    .size(with(density) { anchor.width.toDp() }, with(density) { anchor.height.toDp() })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        shadowElevation = elevDp.toPx()
                    },
            ) {
                previewContent()
            }
        }

        val req = request ?: return@BoxWithConstraints
        if (popProgress <= 0.01f) return@BoxWithConstraints

        val menuW = with(density) { 232.dp.roundToPx() }
        val margin = with(density) { 16.dp.roundToPx() }
        val gap = with(density) { 14.dp.roundToPx() }
        val anchor = req.anchor
        val x = anchor.left.toInt().coerceIn(margin, (screenW - menuW - margin).coerceAtLeast(margin))
        val previewBottom = (anchor.bottom + anchor.height * 0.034f + previewShiftY).roundToInt()
        val below = previewBottom + gap
        val fitsBelow = below + menuHeight + margin * 3 < screenH
        val y = if (fitsBelow) below else (anchor.top.toInt() - gap - menuHeight).coerceAtLeast(margin * 3)
        val originX = ((anchor.center.x - x) / menuW.toFloat()).coerceIn(0.15f, 0.85f)
        val dark = Qs.colors.isDark
        val menuShape = RoundedCornerShape(24.dp)

        Column(
            Modifier
                .offset { IntOffset(x, y) }
                .width(232.dp)
                .onSizeChanged { menuHeight = it.height }
                .graphicsLayer {
                    val p = popProgress
                    alpha = p.coerceIn(0f, 1f)
                    val s = 0.68f + 0.32f * p
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(originX, if (fitsBelow) 0f else 1f)
                }
                .shadow(22.dp, menuShape, clip = false)
                .clip(menuShape)
                .background(if (dark) Color(0xE0242428) else Color(0xEBFFFFFF))
                .border(
                    0.6.dp,
                    if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.65f),
                    menuShape,
                ),
        ) {
            req.title?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelMedium,
                    color = Qs.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.38f))
            }
            req.actions.forEachIndexed { i, action ->
                if (i > 0) HorizontalDivider(thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.38f))
                val color = if (action.destructive) Color(0xFFFF3B30) else Qs.colors.label
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            state.dismiss()
                            action.onClick()
                        }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        action.label,
                        fontSize = 14.5.sp,
                        color = color,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painterResource(action.icon),
                        null,
                        tint = color.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
