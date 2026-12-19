package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.theme.Qs

data class MenuAction(
    val label: String,
    val icon: Int,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

fun List<MenuAction>.toMorphItems(): List<MorphMenuItem> = map { MorphMenuItem(it.label, it.icon, destructive = it.destructive, onClick = it.onClick) }

class ContextMenuState internal constructor() {
    internal var request by mutableStateOf<Request?>(null)

    internal class Request(val anchor: Rect, val title: String?, val actions: List<MenuAction>)

    fun show(anchor: Rect, actions: List<MenuAction>, title: String? = null) {
        request = Request(anchor, title, actions)
    }

    fun dismiss() {
        request = null
    }
}

val LocalContextMenu = staticCompositionLocalOf<ContextMenuState> { error("ContextMenuHost missing") }

@Composable
fun ContextMenuHost(content: @Composable () -> Unit) {
    val state = remember { ContextMenuState() }
    CompositionLocalProvider(LocalContextMenu provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            ContextMenuOverlay(state)
        }
    }
}

@Composable
private fun ContextMenuOverlay(state: ContextMenuState) {
    val current = state.request
    var shown by remember { mutableStateOf<ContextMenuState.Request?>(null) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(current) {
        if (current != null) {

            if (shown != null && shown != current && progress.value > 0.01f) progress.animateTo(0f, tween(120))
            shown = current
            progress.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 520f))
        } else if (shown != null) {
            progress.animateTo(0f, tween(160))
            shown = null
        }
    }
    BackHandler(enabled = current != null) { state.dismiss() }
    val request = shown ?: return
    val density = LocalDensity.current
    var menuHeight by remember { mutableIntStateOf(0) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth
        val screenH = constraints.maxHeight
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.28f))
                .pointerInput(Unit) { detectTapGestures { state.dismiss() } },
        )
        val menuW = with(density) { 250.dp.roundToPx() }
        val margin = with(density) { 16.dp.roundToPx() }
        val gap = with(density) { 8.dp.roundToPx() }
        val anchor = request.anchor
        val x = anchor.left.toInt().coerceIn(margin, (screenW - menuW - margin).coerceAtLeast(margin))
        val below = anchor.bottom.toInt() + gap
        val fitsBelow = below + menuHeight + margin * 6 < screenH
        val y = if (fitsBelow) below else (anchor.top.toInt() - gap - menuHeight).coerceAtLeast(margin * 3)
        val originX = ((anchor.center.x - x) / menuW).coerceIn(0f, 1f)
        val dark = Qs.colors.isDark
        val menuShape = RoundedCornerShape(22.dp)
        Column(
            Modifier
                .offset { IntOffset(x, y) }
                .width(248.dp)
                .onSizeChanged { menuHeight = it.height }
                .graphicsLayer {
                    val p = progress.value
                    alpha = p.coerceIn(0f, 1f)
                    val s = 0.65f + 0.35f * p
                    scaleX = s; scaleY = s
                    transformOrigin = TransformOrigin(originX, if (fitsBelow) 0f else 1f)
                }
                .shadow(28.dp, menuShape, clip = false)
                .clip(menuShape)
                .background(if (dark) Color(0xEC242426) else Color(0xF5FFFFFF))
                .border(0.6.dp, if (dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f), menuShape),
        ) {
            request.title?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Qs.colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                )
                HorizontalDivider(thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.45f))
            }
            request.actions.forEachIndexed { i, action ->
                if (i > 0) HorizontalDivider(thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.45f))
                val color = if (action.destructive) Color(0xFFFF3B30) else Qs.colors.label
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            state.dismiss()
                            action.onClick()
                        }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(action.label, style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.weight(1f))
                    Icon(painterResource(action.icon), null, tint = color.copy(alpha = 0.85f), modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}
