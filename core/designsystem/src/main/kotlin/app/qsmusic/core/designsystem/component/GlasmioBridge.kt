package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.theme.Qs
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.glassBackdropSource
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import java.util.WeakHashMap
import com.kyant.backdrop.backdrops.LayerBackdrop as KyantLayerBackdrop
import io.github.neoruaa.glasmio.glass.GlassSurface as GlasmioSurface
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop as GlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop as rememberGlasmioLayerBackdrop


private val bridged = WeakHashMap<Backdrop, GlasmioLayerBackdrop>()

@Composable
fun Modifier.qsBackdropSource(backdrop: KyantLayerBackdrop): Modifier {
    val glasmio = rememberGlasmioLayerBackdrop()
    remember(backdrop, glasmio) { synchronized(bridged) { bridged[backdrop] = glasmio } }
    return this
        .glassBackdropSource(glasmio)
        .trackBackdropPosition(glasmio)
        .layerBackdrop(backdrop)
}

internal fun glasmioBackdropOf(backdrop: Backdrop): GlasmioLayerBackdrop? = synchronized(bridged) { bridged[backdrop] }

@Composable
internal fun QsGlasmioTheme(content: @Composable () -> Unit) {
    val colors = Qs.colors
    val glass = remember(colors.isDark, colors.accent) { defaultGlassColors(colors.isDark, colors.accent) }
    GlasmioTheme(isDark = colors.isDark, colors = glass, content = content)
}

private class TouchPoint {
    var down = Offset.Zero
    var size = IntSize.Zero
}

@Composable
internal fun GlasmioGlassSurface(
    backdrop: GlasmioLayerBackdrop,
    onTap: (Offset, IntSize) -> Unit,
    modifier: Modifier,
    contentDescription: String?,
    enabled: Boolean,
    content: @Composable BoxScope.() -> Unit,
) {
    val touch = remember { TouchPoint() }
    val latestTap by rememberUpdatedState(onTap)
    QsGlasmioTheme {
        GlasmioBackdropProvider(backdrop) {
            GlasmioSurface(
                modifier = modifier
                    .heightIn(min = 44.dp)
                    .onSizeChanged { touch.size = it }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            touch.down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
                        }
                    }
                    .semantics {
                        role = Role.Button
                        contentDescription?.let { this.contentDescription = it }
                    },
                backdrop = backdrop,
                shape = Capsule(),
                enabled = enabled,
                onClick = { latestTap(touch.down, touch.size) },
                content = content,
            )
        }
    }
}

@Composable
internal fun GlasmioMorphMenu(
    request: MorphMenuState.Request,
    backdrop: GlasmioLayerBackdrop,
    onClosed: () -> Unit,
) {
    val tint = Qs.colors.label
    val items = remember(request) { request.items.toGlasmio(tint) }
    val shared = rememberRasterizedMenuBackdrop(backdrop)
    QsGlasmioTheme {
        GlasmioBackdropProvider(shared) {
            io.github.neoruaa.glasmio.ui.GlasmioCascadingMenu(
                anchorBounds = request.glasmioAnchor?.bounds ?: request.anchor,
                items = items,
                title = "",
                expandedDescription = "",
                collapsedDescription = "",
                onDismiss = onClosed,
                backdrop = shared,
                menuAnchorState = request.glasmioAnchor,
                morphFromAnchor = request.glasmioAnchor != null,
            )
        }
    }
}

@Composable
private fun rememberRasterizedMenuBackdrop(source: GlasmioLayerBackdrop): io.github.neoruaa.glasmio.glass.render.Backdrop {
    val rasterized = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val view = androidx.compose.ui.platform.LocalView.current
    val sourceFrame = remember(view) { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(view, sourceFrame) {
        var frame = sourceFrame.intValue
        val listener = android.view.ViewTreeObserver.OnPreDrawListener {
            sourceFrame.intValue = ++frame
            true
        }
        view.viewTreeObserver.addOnPreDrawListener(listener)
        onDispose {
            val observer = view.viewTreeObserver
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        }
    }
    return remember(source, rasterized, sourceFrame) {
        io.github.neoruaa.glasmio.glass.CrossWindowBackdrop(source, rasterized, renderScale = 0.5f, sourceFrame = sourceFrame)
    }
}

private fun List<MorphMenuItem>.toGlasmio(tint: androidx.compose.ui.graphics.Color): List<io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem> {
    val radio = any { it.checked }
    return map { item ->
        val icon: (@Composable () -> Unit)? = item.icon?.takeIf { item.trailing == null }?.let { res ->
            {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(res), null,
                    tint = if (item.destructive) androidx.compose.ui.graphics.Color(0xFFFF3B30) else tint,
                    modifier = androidx.compose.ui.Modifier.size(20.dp),
                )
            }
        }
        io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem(
            title = item.label,
            systemName = null,
            destructive = item.destructive,
            separatorBefore = false,
            children = item.children.toGlasmio(tint),
            enabled = true,
            onClick = item.onClick,
            subtitle = null,
            icon = icon,
            checked = if (radio) item.checked else null,
            keepOpen = item.keepOpen,
            trailing = item.trailing,
        )
    }
}

@Composable
fun ProvideGlasmio(backdrop: Backdrop, content: @Composable () -> Unit) {
    val glasmio = glasmioBackdropOf(backdrop)
    QsGlasmioTheme {
        if (glasmio != null) GlasmioBackdropProvider(glasmio, content) else content()
    }
}
