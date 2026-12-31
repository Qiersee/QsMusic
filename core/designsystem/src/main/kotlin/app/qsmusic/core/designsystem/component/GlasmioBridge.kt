package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val glasmio = androidx.compose.runtime.key(backdrop) { rememberGlasmioLayerBackdrop() }
    // Register immediately so consumers in the same composition can resolve the glass layer.
    val registration = remember(backdrop, glasmio) {
        synchronized(bridged) { bridged[backdrop] = glasmio }
        glasmio
    }
    androidx.compose.runtime.DisposableEffect(backdrop, registration) {
        onDispose {
            synchronized(bridged) {
                if (bridged[backdrop] === registration) bridged.remove(backdrop)
            }
        }
    }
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
        g.copy(
            container = tint.glassTone(level),
            accent = colors.action,
            content = colors.label,
            secondaryContent = colors.secondaryLabel,
            tertiaryContent = colors.tertiaryLabel,
            destructive = colors.danger,
        )
    }
    val chromeDark = LocalChromeOnDark.current
    if (chromeDark == null) {
        val glass = remember(colors, faint, level) { tone(defaultGlassColors(colors.isDark, colors.action)) }
        GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.LocalGlassAppearance.current, isDark = colors.isDark, colors = glass, content = content)
        return
    }
    val f = chromeDark.coerceIn(0f, 1f)
    val light = remember(colors.action) { defaultGlassColors(false, colors.action) }
    val dark = remember(colors.action) { defaultGlassColors(true, colors.action) }
    val mixed = remember(light, dark, f, colors, faint, level) { tone(lerpGlassColors(light, dark, f)) }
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
    disabledReason: String? = null,
    contentAlignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.Center,
    content: @Composable BoxScope.() -> Unit,
) {
    val touch = remember { TouchPoint() }
    val latestTap by rememberUpdatedState(onTap)
    val latestEnabled by rememberUpdatedState(enabled)
    val canActivate = enabled && clickable
    QsGlasmioTheme(faint = true) {
        GlasmioBackdropProvider(backdrop) {
            GlasmioSurface(
                modifier = modifier
                    .heightIn(min = 48.dp)
                    .onSizeChanged { touch.size = it }
                    .qsFocusRing(Capsule())
                    .pointerInput(enabled) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (!latestEnabled) {
                                down.consume()
                            } else {
                                touch.down = down.position
                            }
                        }
                    }
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription?.let { this.contentDescription = it }
                        if (!enabled) {
                            disabled()
                            disabledReason?.let { this[androidx.compose.ui.semantics.SemanticsProperties.StateDescription] = it }
                        }
                    },
                backdrop = backdrop,
                shape = Capsule(),
                navigationSurfaceAlphaMultiplier = glassContainerMultiplier(LocalGlassLevel.current),
                enabled = canActivate,
                onClick = if (canActivate) {
                    { dispatchIfEnabled(latestEnabled) { latestTap(touch.down, touch.size) } }
                } else null,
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
    forceBelowAnchor: Boolean = false,
    onClosing: (() -> Unit)? = null,
) {
    val colors = Qs.colors
    val tint = colors.label
    val dangerTint = colors.danger
    val items = remember(request, tint, dangerTint) { request.items.toGlasmio(tint, dangerTint) }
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
                // Compact liquid menus only. Keep taller rows for enlarged text.
                menuAnchorState = request.glasmioAnchor,
                forceBelowAnchor = forceBelowAnchor,
                morphFromAnchor = request.glasmioAnchor != null,
                itemHeight = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f) 48.dp else 45.dp,
                separatorHeight = 8.dp,
                minWidth = request.width,
                onClosing = onClosing,
                reduceSubmenuMotion = rememberReducedMotion(),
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

private fun List<MorphMenuItem>.toGlasmio(
    tint: androidx.compose.ui.graphics.Color,
    dangerTint: androidx.compose.ui.graphics.Color,
): List<io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem> {
    val plan = resolveMenuLayout(this)
    return plan.rows.map { spec ->
        val item = spec.item
        val icon: (@Composable () -> Unit)? = item.icon?.let { res ->
            {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(res),
                    null,
                    tint = if (item.destructive) dangerTint else tint,
                    modifier = androidx.compose.ui.Modifier.size(19.dp),
                )
            }
        }
        io.github.neoruaa.glasmio.ui.GlasmioCascadingMenuItem(
            title = item.label,
            systemName = null,
            destructive = item.destructive,
            separatorBefore = false,
            children = item.children.toGlasmio(tint, dangerTint),
            enabled = item.enabled,
            onClick = { dispatchIfEnabled(item.enabled, item.onClick) },
            subtitle = item.value,
            icon = icon,
            checked = spec.checkedState,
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
    grouped: Boolean = false,
    expandable: Boolean = false,
    titleAction: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val sheetBg = if (grouped) Qs.colors.groupedBackground else if (Qs.colors.isDark) androidx.compose.ui.graphics.Color(0xFF1C1C1E) else androidx.compose.ui.graphics.Color.White
    val closeBtnBg = if (grouped) Qs.colors.fill else if (Qs.colors.isDark) androidx.compose.ui.graphics.Color(0xFF2C2C2E) else androidx.compose.ui.graphics.Color(0xFFF2F2F7)

    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val sheetTitle: @Composable (() -> Unit) -> Unit = { requestClose ->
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
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(if (titleAction == null) Alignment.Center else Alignment.CenterStart)
                    .then(if (titleAction == null) Modifier.padding(horizontal = 52.dp) else Modifier.padding(end = 110.dp))
                    .semantics { heading() },
            )
            if (titleAction != null) Box(Modifier.align(Alignment.CenterEnd).padding(end = 52.dp)) { titleAction() }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .qsFocusRing(CircleShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = requestClose),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(closeBtnBg),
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
        }
    }
    if (android.os.Build.VERSION.SDK_INT < 31) {
        val state = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = !expandable)
        val requestClose: () -> Unit = {
            scope.launch {
                state.hide()
                if (!state.isVisible) latestDismiss()
            }
        }
        val shape = androidx.compose.material3.BottomSheetDefaults.ExpandedShape
        val hostDensity = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.material3.ModalBottomSheet(
            shape = shape,
            onDismissRequest = onDismissRequest,
            sheetState = state,
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = Qs.colors.label,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides hostDensity) {
                // The outer modifier precedes Material's slide offset. Paint inside the moving surface.
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxWidth()
                        .then(if (!expandable) Modifier else Modifier.fillMaxHeight().layout { measurable, constraints ->
                            // Material offsets the whole full-height layout. Limit only its inner viewport
                            // so the footer remains on screen at the half-height anchor.
                            val height = constraints.maxHeight
                            val offset = runCatching { state.requireOffset() }.getOrDefault(height / 2f)
                            val visible = (height - offset.toInt()).coerceIn(height / 2, height)
                            val child = measurable.measure(constraints.copy(minHeight = visible, maxHeight = visible))
                            layout(child.width, height) { child.place(0, 0) }
                        })
                        .frostedDialog(shape, sheetBg)
                        .windowInsetsPadding(androidx.compose.material3.BottomSheetDefaults.windowInsets),
                ) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.BottomSheetDefaults.DragHandle(width = 54.dp, height = 3.dp)
                    }
                    sheetTitle(requestClose)
                    CompositionLocalProvider(LocalSheetClose provides requestClose) { content() }
                }
            }
        }
        return
    }
    val sheetBackdrop = rememberGlasmioLayerBackdrop()
    QsGlasmioTheme {
        GlasmioBackdropProvider(sheetBackdrop) {
            val state = io.github.neoruaa.glasmio.ui.rememberGlasmioSheetState(skipPartiallyExpanded = !expandable)
            // Glasmio emits onDismissRequest once it reaches Hidden.
            val requestClose: () -> Unit = { scope.launch { state.hide() } }
            io.github.neoruaa.glasmio.ui.GlasmioBottomSheet(
                sheetState = state,
                onDismissRequest = onDismissRequest,
                backdrop = sheetBackdrop,
                skipPartiallyExpanded = !expandable,
                prefersScrollingExpandsWhenScrolledToEdge = true,
                fitContent = !expandable,
                contentWindowInsets = {
                    // Keep the grabber clear of the notification shade's drag region at Large.
                    val top = if (expandable) WindowInsets.statusBars.add(WindowInsets(top = 12.dp))
                        else WindowInsets.statusBars
                    top.union(WindowInsets.ime)
                },
                title = title,
                topBar = { sheetTitle(requestClose) },
                contentBackground = {
                    Box(
                        Modifier
                            .matchParentSize()
                            .frostedDialog(androidx.compose.ui.graphics.RectangleShape, sheetBg),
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
                    content = {
                        CompositionLocalProvider(LocalSheetClose provides requestClose) { content() }
                    },
                )
            }
        }
    }
}

@Composable
fun QsConfirmSheet(
    title: String,
    message: String? = null,
    confirmLabel: String,
    cancelLabel: String = app.qsmusic.core.model.UiText.Cancel(),
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    initialFocusCancel: Boolean = true,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val cancelFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(initialFocusCancel) {
        if (initialFocusCancel) {
            runCatching { cancelFocusRequester.requestFocus() }
        }
    }
    QsGlasmioSheet(title = title, onDismissRequest = onDismissRequest) {
        val requestClose = LocalSheetClose.current
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 22.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(18.dp),
        ) {
            if (!message.isNullOrBlank()) {
                app.qsmusic.core.designsystem.theme.QsText(
                    text = message,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                        lineHeight = 21.sp,
                    ),
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val stackButtons = maxWidth < 290.dp || fontScale >= 1.45f || (cancelLabel.length + confirmLabel.length) > 22
                val primaryBg = if (destructive) Qs.colors.danger else Qs.colors.action
                val primaryFg = if (destructive) Qs.colors.onDanger else Qs.colors.onAction
                val confirmRingOnDark = app.qsmusic.core.designsystem.theme.QsColorContrast.relativeLuminance(primaryBg) < 0.35
                val cancelInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val cancelPressed by cancelInteraction.collectIsPressedAsState()
                val confirmInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val confirmPressed by confirmInteraction.collectIsPressedAsState()
                val cancelBg = if (cancelPressed) {
                    app.qsmusic.core.designsystem.theme.QsColorContrast.pressedBackground(Qs.colors.surfaceAlt, Qs.colors.label)
                } else {
                    Qs.colors.surfaceAlt
                }
                val confirmBg = when {
                    !confirmEnabled -> primaryBg.copy(alpha = 0.45f)
                    confirmPressed -> app.qsmusic.core.designsystem.theme.QsColorContrast.pressedBackground(primaryBg, primaryFg)
                    else -> primaryBg
                }
                val cancelButton: @Composable (Modifier) -> Unit = { mod ->
                    Box(
                        modifier = mod
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(cancelBg)
                            .qsFocusRing(CircleShape)
                            .focusRequester(cancelFocusRequester)
                            .clickable(
                                interactionSource = cancelInteraction,
                                indication = null,
                                role = androidx.compose.ui.semantics.Role.Button,
                                onClick = requestClose,
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        app.qsmusic.core.designsystem.theme.QsText(
                            text = cancelLabel,
                            style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                            ),
                            color = Qs.colors.label,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                val confirmButton: @Composable (Modifier) -> Unit = { mod ->
                    Box(
                        modifier = mod
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .background(confirmBg)
                            .qsFocusRing(CircleShape, onDark = confirmRingOnDark)
                            .semantics {
                                if (!confirmEnabled) disabled()
                            }
                            .clickable(
                                interactionSource = confirmInteraction,
                                indication = null,
                                enabled = confirmEnabled,
                                role = androidx.compose.ui.semantics.Role.Button,
                                onClick = onConfirm,
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        app.qsmusic.core.designsystem.theme.QsText(
                            text = confirmLabel,
                            style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            ),
                            color = if (confirmEnabled) primaryFg else primaryFg.copy(alpha = 0.65f),
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                }
                if (stackButtons) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    ) {
                        cancelButton(Modifier.fillMaxWidth())
                        confirmButton(Modifier.fillMaxWidth())
                    }
                } else {
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    ) {
                        cancelButton(Modifier.weight(1f))
                        confirmButton(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

val LocalAmbientMotionPaused = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Boolean>> {
    androidx.compose.runtime.mutableStateOf(false)
}

/** Close from inside a sheet using the same transition as Back and swipe. */
val LocalSheetClose = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }
