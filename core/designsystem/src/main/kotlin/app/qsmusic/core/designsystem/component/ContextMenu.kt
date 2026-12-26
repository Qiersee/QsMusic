package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.os.Build
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class MenuAction(
    val label: String,
    val icon: Int,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

fun List<MenuAction>.toMorphItems(): List<MorphMenuItem> = map { MorphMenuItem(it.label, it.icon, destructive = it.destructive, onClick = it.onClick) }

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
        val onDismissComplete: (() -> Unit)? = null,
        val onPreviewPlaced: ((Rect) -> Unit)? = null,
    )

    fun beginPeek(anchor: Rect, preview: @Composable () -> Unit) {
        if (request == null) {
            closing = false
            peek = Peek(anchor, preview)
        }
    }

    fun cancelPeek() {
        peek = null
    }

    fun commitMenu(
        anchor: Rect,
        actions: List<MenuAction>,
        title: String? = null,
        preview: (@Composable () -> Unit)? = null,
        onDismissComplete: (() -> Unit)? = null,
        onPreviewPlaced: ((Rect) -> Unit)? = null,
    ) {
        closing = false
        peek = null
        request = Request(anchor, title, actions, preview, onDismissComplete, onPreviewPlaced)
    }

    internal fun beginClose() {
        closing = true
    }

    fun show(
        anchor: Rect,
        actions: List<MenuAction>,
        title: String? = null,
        onDismissComplete: (() -> Unit)? = null,
    ) {
        commitMenu(anchor, actions, title, preview = null, onDismissComplete = onDismissComplete)
    }

    fun dismiss() {
        val cb = request?.onDismissComplete
        closing = false
        peek = null
        request = null
        cb?.invoke()
    }
}

val LocalContextMenu = staticCompositionLocalOf<ContextMenuState> { error("ContextMenuHost missing") }

@Composable
fun ContextMenuHost(content: @Composable () -> Unit) {
    val state = remember { ContextMenuState() }
    val peekAnim = remember { Animatable(0f) }
    val popAnim = remember { Animatable(0f) }

    val reduce = rememberReducedMotion()
    val activePeek = state.peek.takeUnless { reduce }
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
                shownPreview = activeReq.preview?.let { activeReq.anchor to it }
                peekAnim.snapTo(1f)
                if (reduce) popAnim.snapTo(1f) else popAnim.animateTo(1f, SurfaceMotion.present)
            }
            activePeek != null && !isClosing -> {
                shownPreview = activePeek.anchor to activePeek.preview
                popAnim.snapTo(0f)
                peekAnim.animateTo(1f, tween(210, easing = FastOutSlowInEasing))
            }
            else -> {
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

            val req = activeReq ?: shownReq
            val margin = with(density) { 12.dp.toPx() }
            val screenW = constraints.maxWidth.toFloat()
            val placed = remember(req, screenW, safeTop, safeBottom, gapPx, margin, density, rootGlasmio == null) {
                if (req?.preview == null) null else {
                    val a = req.anchor
                    val menuHeight = with(density) {
                        (req.actions.size * 49 + if (rootGlasmio == null) 44 else 24).dp.toPx()
                    }
                    val bottom = safeBottom - menuHeight - gapPx
                    val scale = previewScale(a.width, a.height, screenW - 2 * margin, bottom - safeTop)
                    val edge = margin.coerceAtMost((screenW - a.width) / 2).coerceAtLeast(0f)
                    val dx = previewShift(a.left, a.width, scale, edge, screenW - edge)
                    val dy = previewShift(a.top, a.height, scale, safeTop, bottom)
                    val center = a.center + androidx.compose.ui.geometry.Offset(dx, dy)
                    Rect(center - androidx.compose.ui.geometry.Offset(a.width, a.height) * (scale * .5f), a.size * scale)
                }
            }
            LaunchedEffect(activeReq, placed) {
                if (placed != null && !isClosing) activeReq?.onPreviewPlaced?.invoke(placed)
            }

            val legacySource = if (blurActive && rootGlasmio == null) rememberLayerBackdrop() else null
            Box(
                Modifier
                    .fillMaxSize()
                    .then(if (legacySource != null) Modifier.layerBackdrop(legacySource) else Modifier)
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
                    source = legacySource,
                    peekProgress = peekAnim.value,
                    popProgress = popAnim.value,
                    placed = placed,
                    safeBottom = safeBottom,
                    preview = shownPreview,
                    request = if (rootGlasmio != null) null else shownReq,
                    density = density,
                )
            }
            if (activeReq != null && rootGlasmio != null) {
                key(activeReq) {
                    val menuAnchor = if (placed == null) activeReq.anchor else {
                        val y = (placed.bottom + gapPx).coerceAtMost(safeBottom - with(density) { 48.dp.toPx() })
                        Rect(placed.left, y, placed.right, y)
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
    source: LayerBackdrop?,
    peekProgress: Float,
    popProgress: Float,
    placed: Rect?,
    safeBottom: Float,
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

        preview?.let { (anchor, previewContent) ->
            val amount = popProgress.coerceIn(0f, 1f)
            val target = placed ?: anchor
            val peek = if (anchor.width < anchor.height * 1.6f) .038f * peekProgress else 0f
            val scale = 1f + peek * (1f - amount) + (target.width / anchor.width.coerceAtLeast(1f) - 1f) * amount
            val shift = (target.center - anchor.center) * amount
            val elevDp = (5f * peekProgress + 14f * popProgress).dp
            Box(
                Modifier
                    .clearAndSetSemantics {}
                    .focusProperties {
                        canFocus = false
                        onEnter = { cancelFocusChange() }
                    }
                    .offset { IntOffset((anchor.left + shift.x).roundToInt(), (anchor.top + shift.y).roundToInt()) }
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
        val anchor = placed ?: req.anchor
        val x = anchor.left.toInt().coerceIn(margin, (screenW - menuW - margin).coerceAtLeast(margin))
        val previewBottom = anchor.bottom.roundToInt()
        val below = previewBottom + gap
        val fitsBelow = placed != null || below + menuHeight + margin * 3 < screenH
        val y = if (fitsBelow) below else (anchor.top.toInt() - gap - menuHeight).coerceAtLeast(margin * 3)
        val originX = ((anchor.center.x - x) / menuW.toFloat()).coerceIn(0.15f, 0.85f)
        val dark = Qs.colors.isDark
        val menuShape = RoundedCornerShape(24.dp)

        Column(
            Modifier
                .offset { IntOffset(x, y) }
                .width(232.dp)
                .heightIn(max = with(density) { (safeBottom - y).coerceAtLeast(48.dp.toPx()).toDp() })
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyUp && (ev.key == Key.Escape || ev.key == Key.Back)) {
                        state.dismiss()
                        true
                    } else false
                }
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
                .frostedPanel(source, menuShape, if (dark) Color(0xFF242428) else Color.White)
                .border(
                    0.6.dp,
                    if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.65f),
                    menuShape,
                )
                .verticalScroll(rememberScrollState()),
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
                        .qsFocusRing(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) {
                            state.dismiss()
                            action.onClick()
                        }
                        .heightIn(min = 48.dp)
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
