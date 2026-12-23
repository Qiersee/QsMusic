package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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

/*
 * 接入 Glasmio（NEORUAA/Glasmio，Apache-2.0，iOS 27 Liquid Glass 复刻）的玻璃按键与菜单。
 *
 * Glasmio 有自己的一套背景录制（Kyant backdrop 的分支），菜单还要跨窗口取样，不能直接读我们的 Kyant 录制。
 * 所以录制背景的地方改用 [qsBackdropSource]：同一块内容同时录进 Kyant 层（迷你条、底栏等原有玻璃照旧）
 * 和一层 Glasmio 层（RenderNode 嵌套，几乎不增加绘制）。玻璃按键拿到 Kyant backdrop 时按它查对应的 Glasmio 层。
 */

private val bridged = WeakHashMap<Backdrop, GlasmioLayerBackdrop>()

/** 代替 Kyant 的 `layerBackdrop`：同时录一层给 Glasmio 用。 */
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

/** 与 [backdrop] 同源的 Glasmio 录制层；没有经过 [qsBackdropSource] 录制的返回 null（按键退回原来的 Kyant 玻璃）。 */
internal fun glasmioBackdropOf(backdrop: Backdrop): GlasmioLayerBackdrop? = synchronized(bridged) { bridged[backdrop] }

/** Glasmio 组件需要的主题（颜色随我们的深浅色与强调色）。 */
@Composable
internal fun QsGlasmioTheme(faint: Boolean = false, content: @Composable () -> Unit) {
    val colors = Qs.colors
    // 按键与底栏的玻璃只留极淡的着色（container 透明度压到 [FaintContainerAlpha]）；菜单、浮层仍用原配色，保证文字可读。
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
    // 底栏一带按页面明暗进度直接插值 Glasmio 配色，不再用自适应外观。
    // 自适应要靠读回背后画面算亮度（最多每秒 30 次），首页一直在动时既耗性能；
    // 底板换成 liquidGlass 后又没人采样，未登录（无迷你条）时图标会一直停在浅色主题的黑色。
    val f = chromeDark.coerceIn(0f, 1f)
    val light = remember(colors.accent) { defaultGlassColors(false, colors.accent) }
    val dark = remember(colors.accent) { defaultGlassColors(true, colors.accent) }
    val mixed = remember(light, dark, f, faint, level) { tone(lerpGlassColors(light, dark, f)) }
    GlasmioTheme(appearance = io.github.neoruaa.glasmio.core.LocalGlassAppearance.current, isDark = f >= 0.5f, colors = mixed, content = content)
}

/** 极淡着色时 Glasmio 玻璃底色的最大透明度。 */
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

/**
 * 底栏、收起后的圆钮所在页面的深色程度。null = 不干预，跟随主题。
 * 只由 App 的底栏区域提供。
 */
val LocalChromeOnDark = androidx.compose.runtime.compositionLocalOf<Float?> { null }

private class TouchPoint {
    var down = Offset.Zero
    var size = IntSize.Zero
}

/**
 * Glasmio 材质的玻璃按键本体。[onTap] 带手指落点（胶囊里几个图标按落点区分）；
 * 落点在 Initial 阶段旁听记录，不消费事件，Glasmio 自己的按压鼓起与高光照常工作。
 */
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

/**
 * [MorphMenuHost] 的菜单改由 Glasmio 的 `GlasmioCascadingMenu` 弹出（iOS 27 液态菜单：从按键处展开、
 * 收回按键，二级菜单在原位层叠展开）。菜单在独立窗口里，背景按屏幕坐标取样 [backdrop]。
 * 一组里只要有一项是勾选状态，就按单选组处理，整组都显示勾选位。
 */
@Composable
internal fun GlasmioMorphMenu(
    request: MorphMenuState.Request,
    backdrop: GlasmioLayerBackdrop,
    onClosed: () -> Unit,
    forceBelowAnchor: Boolean = false,
    onClosing: (() -> Unit)? = null,
) {
    val tint = Qs.colors.label
    val items = remember(request) { request.items.toGlasmio(tint) }
    // 菜单在独立窗口里，原来每块菜单玻璃（一级、二级、变形中的按键）每帧都按原分辨率重放一遍整个界面再模糊；
    // 播放页背景一直在流动，等于每帧把播放页多画好几遍。改成主窗口每画一帧只按半分辨率栅格化一次，所有菜单玻璃共用。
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
                // 菜单及内部元素等比放大 10%（行高 40dp、字号 15sp、图标 19dp），并尊重 request.width 最小宽度。
                menuAnchorState = request.glasmioAnchor,
                forceBelowAnchor = forceBelowAnchor,
                morphFromAnchor = request.glasmioAnchor != null,
                itemHeight = 40.dp,
                separatorHeight = 11.dp,
                minWidth = request.width,
                onClosing = onClosing,
            )
        }
    }
}

/**
 * 同 Glasmio 的 `rememberRasterizedBackdrop`（给播放器这类一直在动的背景用），但按半分辨率栅格化：
 * 菜单模糊半径大，看不出差别。主窗口画一帧才重新栅格化一次，界面静止时菜单直接复用。
 */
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
            // 本地 glasmio-ui 副本支持点了不收与行尾内容（长按星标的多平台收藏、固定音源的勾）。
            keepOpen = item.keepOpen,
            trailing = item.trailing,
        )
    }
}

/**
 * 给 app 层的 Glasmio 组件（底栏）提供主题与背景：[backdrop] 是经 [qsBackdropSource] 录制的 Kyant 层，
 * 这里换成同源的 Glasmio 层。没有桥接的退回 Glasmio 默认（不取样背景）。
 */
@Composable
fun ProvideGlasmio(backdrop: Backdrop, content: @Composable () -> Unit) {
    val glasmio = glasmioBackdropOf(backdrop)
    QsGlasmioTheme(faint = true) {
        if (glasmio != null) GlasmioBackdropProvider(glasmio, content) else content()
    }
}

/**
 * Glasmio iOS 27 风格底部浮层 Sheet（带顶部居中标题 + 右上角圆形关闭键），供设置向导等页面复用。
 * 注意：GlasmioBottomSheet 仅在传入 `topBar != null` 时渲染 `contentBackground`，
 * 因此必须把标题栏放进 `topBar` 槽位，才能让纯白/深灰底色铺满整张 Sheet（修复整张底色发灰的问题）。
 */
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

/** 统一底部确认弹窗（替换全应用居中 AlertDialog，统一长胶囊按钮与液态玻璃底板风格）。 */
@Composable
fun QsConfirmSheet(
    title: String,
    message: String? = null,
    confirmLabel: String,
    cancelLabel: String = app.qsmusic.core.model.UiText.Cancel(),
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    QsGlasmioSheet(title = title, onDismissRequest = onDismissRequest) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(Qs.colors.fill)
                        .clickable(onClick = onDismissRequest),
                    contentAlignment = Alignment.Center,
                ) {
                    app.qsmusic.core.designsystem.theme.QsText(
                        text = cancelLabel,
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        ),
                        color = Qs.colors.label,
                    )
                }
                val primaryColor = if (destructive) androidx.compose.ui.graphics.Color(0xFFFF3B30) else Qs.colors.accent
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(if (confirmEnabled) primaryColor else primaryColor.copy(alpha = 0.4f))
                        .clickable(enabled = confirmEnabled, onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    app.qsmusic.core.designsystem.theme.QsText(
                        text = confirmLabel,
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        ),
                        color = androidx.compose.ui.graphics.Color.White,
                    )
                }
            }
        }
    }
}

/** 环境动画（首页封面墙、流光、漫游背景）是否该暂停，例如播放页完全盖住了 App。 */
val LocalAmbientMotionPaused = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Boolean>> {
    androidx.compose.runtime.mutableStateOf(false)
}
