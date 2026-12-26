package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.component.qsTap
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import androidx.compose.ui.util.lerp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tanh
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.liquid.InteractiveHighlight
import app.qsmusic.core.designsystem.theme.DarkQsColors
import app.qsmusic.core.designsystem.theme.LocalQsColors
import app.qsmusic.core.designsystem.theme.Qs
import androidx.compose.runtime.CompositionLocalProvider
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

@Composable
fun GlassButton(
    backdrop: Backdrop,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) = GlassSurface(backdrop, { _, _ -> onClick() }, modifier, contentDescription, enabled, content = content)


val LocalScrollToTopEvents = staticCompositionLocalOf<SharedFlow<Unit>> { MutableSharedFlow() }

@Composable
fun OnScrollToTop(onTrigger: suspend () -> Unit) {
    val events = LocalScrollToTopEvents.current
    val latest by rememberUpdatedState(onTrigger)
    LaunchedEffect(events) {
        events.collect { latest() }
    }
}

@Composable
fun GlassPillButton(
    backdrop: Backdrop,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Qs.colors.label,
) {
    GlassButton(backdrop, onClick, modifier.height(44.dp), contentDescription = text) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Light),
            color = tint,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
    }
}

@Composable
private fun GlassSurface(
    backdrop: Backdrop,
    onTap: (Offset, IntSize) -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    enabled: Boolean = true,
    disabledReason: String? = null,
    @Suppress("UNUSED_PARAMETER") swell: Float = 0.08f,
    content: @Composable BoxScope.() -> Unit,
) {
    val glasmio = glasmioBackdropOf(backdrop)
    if (glasmio != null) {
        GlasmioGlassSurface(glasmio, onTap, modifier, contentDescription, enabled, disabledReason = disabledReason, content = content)
        return
    }
    val colors = Qs.colors
    val scope = rememberCoroutineScope()
    val highlight = remember(scope) { InteractiveHighlight(scope) }
    val haptic = LocalHapticFeedback.current
    val latestTap by rememberUpdatedState(onTap)
    val latestEnabled by rememberUpdatedState(enabled)
    val rimAlpha = if (colors.isDark) 0.14f else 0.45f
    val tint = (if (android.os.Build.VERSION.SDK_INT < 31) colors.background.copy(alpha = 0.90f) else colors.glassTint).glassTone(LocalGlassLevel.current)
    Box(
        modifier
            .heightIn(min = 48.dp)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { Capsule() },
                effects = {
                    vibrancy()
                    blur(2f.dp.toPx())
                    lens(12f.dp.toPx(), 24f.dp.toPx())
                },
                layerBlock = if (enabled) {
                    {
                        val width = size.width
                        val height = size.height

                        val progress = highlight.pressProgress
                        val scale = lerp(1f, 1f + 4f.dp.toPx() / size.height, progress)

                        val maxOffset = size.minDimension
                        val initialDerivative = 0.05f
                        val offset = highlight.offset
                        translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset)
                        translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset)

                        val maxDragScale = 4f.dp.toPx() / size.height
                        val offsetAngle = atan2(offset.y, offset.x)
                        scaleX =
                            scale +
                                maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) *
                                (width / height).fastCoerceAtMost(1f)
                        scaleY =
                            scale +
                                maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) *
                                (height / width).fastCoerceAtMost(1f)
                    }
                } else null,
                highlight = { Highlight.Default.copy(alpha = rimAlpha) },
                shadow = { Shadow(alpha = 0.35f) },
                onDrawSurface = { drawRect(tint) },
            )
            .qsFocusRing(Capsule())
            .onKeyEvent { ev ->
                if (!latestEnabled || ev.type != KeyEventType.KeyUp) return@onKeyEvent false
                if (ev.key == Key.Enter || ev.key == Key.NumPadEnter || ev.key == Key.Spacebar || ev.key == Key.DirectionCenter) {
                    dispatchControlActivation(
                        enabled = latestEnabled,
                        fromTouch = false,
                        onActivate = { latestTap(Offset.Zero, IntSize.Zero) },
                    ).executed
                } else false
            }
            .focusable(enabled = enabled)
            .pointerInput(enabled) {
                if (!enabled) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                    }
                    return@pointerInput
                }
                detectTapGestures(
                    onTap = { offset ->
                        dispatchControlActivation(
                            enabled = latestEnabled,
                            fromTouch = true,
                            onActivate = { latestTap(offset, size) },
                            onHaptic = { haptic.qsTap() },
                        )
                    },
                )
            }
            .then(if (enabled) highlight.modifier.then(highlight.gestureModifier) else Modifier)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription?.let { this.contentDescription = it }
                if (!enabled) {
                    disabled()
                    disabledReason?.let { stateDescription = it }
                } else {
                    onClick {
                        dispatchIfEnabled(latestEnabled) { latestTap(Offset.Zero, IntSize.Zero) }
                    }
                }
            }
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun ExpandableGlassSearch(
    backdrop: Backdrop,
    expanded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    placeholder: String = UiText.Search(),
    tint: Color = Qs.colors.label,
    onSearch: () -> Unit = {},
    refocusAfterClear: Boolean = true,
) {
    val width by animateDpAsState(
        targetValue = if (expanded) maxWidth else 44.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "expandSearchWidth",
    )
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(expanded) {
        if (expanded) runCatching { focusRequester.requestFocus() }
    }
    val colors = Qs.colors
    val darkTint = app.qsmusic.core.designsystem.theme.QsColorContrast.relativeLuminance(tint) > 0.45
    // A floating button has a bounded screen behind it. Never let the icon fill that height.
    val capsule = Modifier.width(width.coerceIn(44.dp, maxWidth.coerceAtLeast(44.dp)))
        .then(if (expanded) Modifier.heightIn(min = 44.dp) else Modifier.height(44.dp))
    val body: @Composable BoxScope.() -> Unit = {
        ExpandableGlassSearchBody(expanded, query, onQueryChange, onExpandedChange, placeholder, tint, darkTint, onSearch, focusRequester, refocusAfterClear)
    }
    val glasmio = glasmioBackdropOf(backdrop)
    if (glasmio != null) {
        Box(
            modifier = modifier
                .heightIn(min = 48.dp)
                .then(if (!expanded) Modifier.widthIn(min = 48.dp) else Modifier),
            contentAlignment = Alignment.CenterEnd,
        ) {
            GlasmioGlassSurface(
                glasmio,
                onTap = { _, _ -> if (!expanded) onExpandedChange(true) },
                modifier = capsule,
                contentDescription = if (expanded) null else UiText.Search(),
                enabled = true,
                clickable = !expanded,
                contentAlignment = Alignment.CenterStart,
                content = body,
            )
        }
        return
    }
    val scope = rememberCoroutineScope()
    val highlight = remember(scope) { InteractiveHighlight(scope) }
    val rimAlpha = if (colors.isDark) 0.14f else 0.45f
    val surfaceTint = (if (android.os.Build.VERSION.SDK_INT < 31) colors.background.copy(alpha = 0.90f) else colors.glassTint).glassTone(LocalGlassLevel.current)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(if (!expanded) Modifier.widthIn(min = 48.dp) else Modifier),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            capsule
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { Capsule() },
                    effects = {
                        vibrancy()
                        blur(2f.dp.toPx())
                        lens(12f.dp.toPx(), 24f.dp.toPx())
                    },
                    layerBlock = if (!expanded) {
                        {
                            val w = size.width
                            val h = size.height
                            val progress = highlight.pressProgress
                            val scale = lerp(1f, 1f + 4f.dp.toPx() / h, progress)
                            val maxOffset = size.minDimension
                            val initialDerivative = 0.05f
                            val offset = highlight.offset
                            translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset)
                            translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset)
                            val maxDragScale = 4f.dp.toPx() / h
                            val offsetAngle = atan2(offset.y, offset.x)
                            scaleX = scale + maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension) * (w / h).fastCoerceAtMost(1f)
                            scaleY = scale + maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension) * (h / w).fastCoerceAtMost(1f)
                        }
                    } else null,
                    highlight = { Highlight.Default.copy(alpha = rimAlpha) },
                    shadow = { Shadow(alpha = 0.35f) },
                    onDrawSurface = { drawRect(surfaceTint) },
                )
                .clip(CircleShape)
                .then(
                    if (!expanded) {
                        Modifier
                            .qsFocusRing(CircleShape, onDark = darkTint)
                            .clickable(interactionSource = null, indication = null, role = Role.Button) { onExpandedChange(true) }
                            .then(highlight.modifier)
                            .then(highlight.gestureModifier)
                    } else Modifier,
                ),
            contentAlignment = Alignment.CenterStart,
            content = body,
        )
    }
}

@Composable
private fun BoxScope.ExpandableGlassSearchBody(
    expanded: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    placeholder: String,
    tint: Color,
    darkSurface: Boolean,
    onSearch: () -> Unit,
    focusRequester: FocusRequester,
    refocusAfterClear: Boolean,
) {
    val trailingAction = resolveExpandableSearchTrailingAction(query)
    val trailingLabel = when (trailingAction) {
        ExpandableSearchTrailingAction.Clear -> UiText.Clear()
        ExpandableSearchTrailingAction.Collapse -> androidx.compose.ui.res.stringResource(R.string.search_collapse)
    }
    val palette = app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = darkSurface)
    run {
        if (!expanded) {
            Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_search), UiText.Search(), tint = tint, modifier = Modifier.size(21.dp))
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_search), null, tint = tint.copy(alpha = 0.78f), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            placeholder,
                            color = tint.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = tint),
                        cursorBrush = SolidColor(palette.action),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .qsFocusRing(CircleShape, onDark = darkSurface)
                        .clickable(role = Role.Button) {
                            when (trailingAction) {
                                ExpandableSearchTrailingAction.Clear -> {
                                    onQueryChange("")
                                    if (refocusAfterClear) runCatching { focusRequester.requestFocus() }
                                }
                                ExpandableSearchTrailingAction.Collapse -> onExpandedChange(false)
                            }
                        }
                        .semantics { contentDescription = trailingLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = null,
                        tint = tint.copy(alpha = 0.78f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun GlassIconButton(
    backdrop: Backdrop,
    icon: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    tint: Color = Qs.colors.label,
    enabled: Boolean = true,
) {
    GlassButton(backdrop, onClick, modifier.size(size), contentDescription, enabled) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun GlassTextButton(
    backdrop: Backdrop,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Qs.colors.action,
    icon: Int? = null,
) {
    GlassButton(backdrop, onClick, modifier, contentDescription = text) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            icon?.let { Icon(painterResource(it), null, tint = color, modifier = Modifier.size(18.dp)) }
            Text(text, color = color, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

data class GlassAction(
    val icon: Int,
    val contentDescription: String,
    val onClick: () -> Unit = {},
    val menu: (() -> List<MorphMenuItem>)? = null,
)

@Composable
fun GlassActionCapsule(
    backdrop: Backdrop,
    actions: List<GlassAction>,
    modifier: Modifier = Modifier,
    tint: Color = Qs.colors.label,
) {
    val anchor = rememberMorphAnchor()
    val icons: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions.forEach { a ->
                Box(Modifier.size(width = 50.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(a.icon), null, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
    GlassSurface(
        backdrop,
        onTap = { offset, size ->
            if (actions.isEmpty()) return@GlassSurface
            val index = if (size.width == 0) 0 else (offset.x / size.width * actions.size).toInt().coerceIn(0, actions.lastIndex)
            val action = actions[index]
            val menu = action.menu
            if (menu != null) anchor.open(menu(), keyContent = icons) else action.onClick()
        },
        modifier.then(anchor.modifier).height(44.dp),
        contentDescription = actions.joinToString("、") { it.contentDescription },
        swell = 0.08f,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            actions.forEach { a ->
                Box(Modifier.size(width = 50.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(a.icon), a.contentDescription, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

val GlassPageBarHeight = 60.dp

@Composable
fun GlassPage(
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    title: String? = null,
    titleVisible: Boolean = true,
    fullBleed: Boolean = false,
    background: Color = Qs.colors.background,
    backTint: Color = Qs.colors.label,
    titleColor: Color = Qs.colors.label,
    edgeFade: (() -> Float)? = null,
    actions: @Composable RowScope.(Backdrop) -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val chrome by animateFloatAsState(if (titleVisible) 1f else 0f, tween(220), label = "glassPageChrome")
    val tinted = background != Qs.colors.background && background.luminance() < 0.35f
    if (tinted) PageTint.Register(background)
    val barColors = if (tinted) {
        app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = true).copy(glassTint = background.copy(alpha = 0.16f))
    } else {
        Qs.colors
    }
    val inner = PaddingValues(
        top = if (fullBleed) 0.dp else statusTop + GlassPageBarHeight,
        bottom = contentPadding.calculateBottomPadding(),
    )
    Box(modifier.fillMaxSize().background(background)) {
        Box(Modifier.fillMaxSize().qsBackdropSource(backdrop).background(background)) { content(inner) }
        val solid = statusTop + GlassPageBarHeight
        val fadeHeight = solid + 32.dp
        val solidStop = solid / fadeHeight
        Box(
            Modifier
                .fillMaxWidth()
                .height(fadeHeight)
                .graphicsLayer { alpha = edgeFade?.invoke() ?: if (fullBleed) chrome else 1f }
                .background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0.97f),
                        solidStop * 0.75f to background.copy(alpha = 0.93f),
                        solidStop to background.copy(alpha = 0.78f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(GlassPageBarHeight)
                .padding(horizontal = 16.dp),
        ) {
        CompositionLocalProvider(LocalQsColors provides barColors) {
            if (title != null) {
                Text(
                    title,
                    pageTitle = true,
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 64.dp)
                        .graphicsLayer { alpha = chrome },
                )
            }
            GlassIconButton(backdrop, R.drawable.ic_back, UiText.Back(), onBack, Modifier.align(Alignment.CenterStart), tint = backTint)
            Row(
                Modifier.align(Alignment.CenterEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) { actions(backdrop) }
        }
        }
    }
}

