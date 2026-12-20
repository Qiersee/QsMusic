package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import io.github.neoruaa.glasmio.core.GlassColors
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
    if (android.os.Build.VERSION.SDK_INT < 31) return layerBackdrop(backdrop)
    val glasmio = rememberGlasmioLayerBackdrop()
    remember(backdrop, glasmio) { synchronized(bridged) { bridged[backdrop] = glasmio } }
    return this
        .glassBackdropSource(glasmio)
        .trackBackdropPosition(glasmio)
        .layerBackdrop(backdrop)
}

internal fun glasmioBackdropOf(backdrop: Backdrop): GlasmioLayerBackdrop? = synchronized(bridged) { bridged[backdrop] }

@Composable
internal fun QsGlasmioTheme(faint: Boolean = false, content: @Composable () -> Unit) {
    val colors = Qs.colors
    val level = LocalGlassLevel.current
    val tone: (GlassColors) -> GlassColors = { g ->
        val tint = if (faint) g.container.copy(alpha = minOf(g.container.alpha, FaintContainerAlpha)) else g.container
        g.copy(container = tint.glassTone(level))
    }
    val glass = remember(colors.isDark, colors.accent, faint, level) { tone(defaultGlassColors(colors.isDark, colors.accent)) }
    val chromeDark = LocalChromeOnDark.current
    if (chromeDark == null) {
        GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.LocalGlassAppearance.current, isDark = colors.isDark, colors = glass, content = content)
        return
    }
    val f = chromeDark.coerceIn(0f, 1f)
    val light = remember(colors.accent) { defaultGlassColors(false, colors.accent) }
    val dark = remember(colors.accent) { defaultGlassColors(true, colors.accent) }
    val mixed = remember(light, dark, f, faint, level) { tone(lerpGlassColors(light, dark, f)) }
    GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.LocalGlassAppearance.current, isDark = f >= 0.5f, colors = mixed, content = content)
}

private const val FaintContainerAlpha = 0.08f

private fun lerpGlassColors(a: GlassColors, b: GlassColors, t: Float): GlassColors {
    fun c(x: androidx.compose.ui.graphics.Color, y: androidx.compose.ui.graphics.Color) = androidx.compose.ui.graphics.lerp(x, y, t)
    return GlassColors(
        isDark = t >= 0.5f,
        accent = c(a.accent, b.accent),
        content = c(a.content, b.content),
        secondaryContent = c(a.secondaryContent, b.secondaryContent),
        container = c(a.container, b.container),
        prominentContainer = c(a.prominentContainer, b.prominentContainer),
        subtleStroke = c(a.subtleStroke, b.subtleStroke),
        groupedBackground = c(a.groupedBackground, b.groupedBackground),
        elevatedBackground = c(a.elevatedBackground, b.elevatedBackground),
        separator = c(a.separator, b.separator),
        tertiaryContent = c(a.tertiaryContent, b.tertiaryContent),
        destructive = c(a.destructive, b.destructive),
    )
}

val LocalChromeOnDark = androidx.compose.runtime.compositionLocalOf<Float?> { null }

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
    clickable: Boolean = true,
    contentAlignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val touch = remember { TouchPoint() }
    val latestTap by rememberUpdatedState(onTap)
    QsGlasmioTheme(faint = true) {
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
                onClick = if (clickable) ({ latestTap(touch.down, touch.size) }) else null,
                contentAlignment = contentAlignment,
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
                itemHeight = 40.dp,
                separatorHeight = 11.dp,
                minWidth = request.width,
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
        val icon: (@Composable () -> Unit)? = item.icon?.takeIf { item.trailing == null || item.children.isNotEmpty() }?.let { res ->
            {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(res), null,
                    tint = if (item.destructive) androidx.compose.ui.graphics.Color(0xFFFF3B30) else tint,
                    modifier = androidx.compose.ui.Modifier.size(19.dp),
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
            checked = if (radio && (item.checked || icon == null)) item.checked else null,
            keepOpen = item.keepOpen,
            trailing = item.trailing,
        )
    }
}

@Composable
fun ProvideGlasmio(backdrop: Backdrop, content: @Composable () -> Unit) {
    val glasmio = glasmioBackdropOf(backdrop)
    QsGlasmioTheme(faint = true) {
        if (glasmio != null) GlasmioBackdropProvider(glasmio, content) else content()
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QsGlasmioSheet(
    title: String,
    onDismissRequest: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (android.os.Build.VERSION.SDK_INT < 31) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Qs.colors.secondaryBackground,
            contentColor = Qs.colors.label,
        ) {
            SheetHeader(title = { app.qsmusic.core.designsystem.theme.QsText(title, maxLines = 1) }, onCancel = onDismissRequest)
            content()
        }
        return
    }
    val sheetBackdrop = rememberGlasmioLayerBackdrop()
    val sheetBg = if (Qs.colors.isDark) androidx.compose.ui.graphics.Color(0xFF1C1C1E) else androidx.compose.ui.graphics.Color.White
    val closeBtnBg = if (Qs.colors.isDark) androidx.compose.ui.graphics.Color(0xFF2C2C2E) else androidx.compose.ui.graphics.Color(0xFFF2F2F7)

    QsGlasmioTheme {
        GlasmioBackdropProvider(sheetBackdrop) {
            io.github.neoruaa.glasmio.ui.GlasmioBottomSheet(
                onDismissRequest = onDismissRequest,
                backdrop = sheetBackdrop,
                skipPartiallyExpanded = true,
                fitContent = true,
                title = title,
                topBar = {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
                    ) {
                        app.qsmusic.core.designsystem.theme.QsText(
                            text = title,
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            ),
                            color = Qs.colors.label,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 44.dp),
                        )
                        Box(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(closeBtnBg)
                                .clickable(onClick = onDismissRequest),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.material3.Icon(
                                androidx.compose.ui.res.painterResource(app.qsmusic.core.designsystem.R.drawable.ic_close),
                                contentDescription = app.qsmusic.core.model.UiText.Cancel(),
                                tint = Qs.colors.label,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                },
                contentBackground = {
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(sheetBg),
                    )
                },
            ) {
                val sheetPadding = io.github.neoruaa.glasmio.ui.LocalGlasmioSheetContentPadding.current
                androidx.compose.foundation.layout.Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            top = sheetPadding.calculateTopPadding(),
                            bottom = sheetPadding.calculateBottomPadding(),
                        ),
                    content = content,
                )
            }
        }
    }
}

val LocalAmbientMotionPaused = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Boolean>> {
    androidx.compose.runtime.mutableStateOf(false)
}
