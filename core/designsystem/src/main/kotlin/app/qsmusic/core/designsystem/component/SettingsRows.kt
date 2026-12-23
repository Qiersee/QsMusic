package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import kotlinx.coroutines.launch
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs

// 设置页组件，照 MelaChat 的 McGroup / McRow / McSwitchRow / McChoiceRow 移植，
// 配色换成 QsMusic 的 iOS 系统色。规则相同：一组相关的行装进一张圆角卡片，行之间是内缩细线；
// 组标题在卡片上方（小字灰色），组说明在卡片下方；行至少 44dp 高，整行可点，按下轻微缩小。

private val LocalInGroup = compositionLocalOf { false }

/** 分组卡片的底色：浅色白、深色二级背景（iOS 设置的 inset grouped）。 */
val groupCardColor: Color @Composable get() = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Color.White

/** 一组设置：可选标题、卡片、可选说明。 */
@Composable
fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        title?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Qs.colors.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp).semantics { heading() },
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(GroupCorner))
                .background(groupCardColor)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        ) {
            CompositionLocalProvider(LocalInGroup provides true) { content() }
        }
        footer?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = Qs.colors.secondaryLabel,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
            )
        }
    }
}

/** 组内分隔线，左侧与文字对齐（有图标时更靠右）。 */
@Composable
fun SettingsDivider(withIcon: Boolean = true) {
    HorizontalDivider(
        Modifier.padding(start = if (withIcon) 16.dp + RowIconSize + 12.dp else 16.dp),
        thickness = 0.5.dp,
        color = Qs.colors.separator.copy(alpha = 0.5f),
    )
}

@Composable
private fun pressScale(source: MutableInteractionSource, pressed: Float = 0.985f): Float {
    val isPressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) pressed else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "rowPress")
    return scale
}

/**
 * 前置图标：统一黑白配色、没有彩色底块和外框，
 * 浅色模式黑、深色模式白，只留线性图标本身。[color] 参数保留以兼容旧调用，不再使用。
 */
@Composable
private fun RowIcon(icon: Int, @Suppress("UNUSED_PARAMETER") color: Color) {
    Box(Modifier.size(RowIconSize), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = Qs.colors.label)
    }
}

private val RowIconSize = 22.dp

/**
 * 通用设置行：可选前置图标、标题与说明、当前值、尾部内容和箭头。
 * [destructive] 为 true 时标题红色（退出登录、删除）。
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    iconColor: Color = Qs.colors.accent,
    value: String? = null,
    destructive: Boolean = false,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null && !destructive,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(interaction, indication = null, onClick = onClick) else Modifier)
            .background(if (scale < 1f) Qs.colors.fill.copy(alpha = 0.5f) else Color.Transparent)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let { RowIcon(it, iconColor) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = if (destructive) Qs.colors.accent else Qs.colors.label)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
        }
        value?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = Qs.colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
        trailing()
        if (showChevron) Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(15.dp))
    }
}

/** 开关行：整行可点。 */
@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    iconColor: Color = Qs.colors.accent,
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(checked, interaction, indication = null, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let { RowIcon(it, iconColor) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
        }
        QsSwitch(checked, pressed = interaction)
    }
}

/** 单选行：一组互斥选项竖排，选中项右侧打勾。 */
@Composable
fun SettingsChoiceRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, subtitle: String? = null) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .selectable(selected, interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
        }
        AnimatedVisibility(selected, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = Qs.colors.accent)
        }
    }
}

/**
 * 开关：胶囊轨道 + 白色圆点，弹簧滑动，按下时圆点向未选中一侧拉长（MelaChat McSwitch 的手感）。
 * 轨道开启色用 iOS 绿。
 */
@Composable
fun QsSwitch(checked: Boolean, modifier: Modifier = Modifier, pressed: MutableInteractionSource? = null) {
    val isPressed = pressed?.collectIsPressedAsState()?.value ?: false
    val track by animateColorAsState(if (checked) Color(0xFF34C759) else if (Qs.colors.isDark) Color(0xFF39393D) else Color(0xFFE9E9EA), label = "switchTrack")
    val offset by animateDpAsState(if (checked) 18.dp else 0.dp, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), label = "switchThumb")
    val stretch by animateDpAsState(if (isPressed) 6.dp else 0.dp, spring(stiffness = Spring.StiffnessMedium), label = "switchStretch")
    Box(
        modifier
            .size(width = 46.dp, height = 28.dp)
            .clip(CircleShape)
            .background(track)
            .padding(2.dp),
    ) {
        Box(
            Modifier
                .padding(start = (offset - if (checked) stretch else 0.dp).coerceAtLeast(0.dp))
                .size(width = 24.dp + stretch, height = 24.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/** 页面里组与组之间的间距。 */
val SettingsGroupGap = 24.dp

/** 分组卡片圆角：iOS 26 设置页的大圆角。 */
private val GroupCorner = 24.dp

/** 可点的整块卡片（「我的」页的资料卡）。 */
@Composable
fun SettingsCard(onClick: (() -> Unit)?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction, 0.98f)
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(GroupCorner))
            .background(groupCardColor)
            .then(if (onClick != null) Modifier.clickable(interaction, indication = null, onClick = onClick) else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * iOS 式下拉选择行。标题在左，当前值 + 上下箭头在右；点整行，菜单从当前值的位置长出来，
 * 选完缩回原位（[MorphMenu]），不再一个选项占一行。
 */
@Composable
fun <T> SettingsMenuRow(
    title: String,
    value: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    icon: Int? = null,
    showCheck: Boolean = true,
) {
    val menu = LocalMorphMenu.current
    val key = androidx.compose.runtime.remember { Any() }
    val glasmioAnchor = io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState()
    var anchor by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    val hidden = menu.isHidden(key)
    val valueAlpha by animateFloatAsState(if (hidden) 0f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "menuRowValue")
    val content: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label(value), modifier = Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.secondaryLabel, maxLines = 1)
            Icon(painterResource(R.drawable.ic_chevron_down), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(13.dp))
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interaction, indication = null) {
                anchor?.let { a ->
                    menu.open(key, a, options.map { o -> MorphMenuItem(label(o), checked = showCheck && o == value) { onSelect(o) } }, width = 220.dp, bare = true, glasmioAnchor = glasmioAnchor, keyContent = content)
                }
            }
            .background(if (scale < 1f) Qs.colors.fill.copy(alpha = 0.5f) else Color.Transparent)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let { RowIcon(it, Color.Unspecified) }
        Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .widthIn(max = 156.dp)
                .onGloballyPositionedCompat { anchor = it }
                .glasmioMenuAnchor(glasmioAnchor)
                .graphicsLayer { alpha = valueAlpha },
        ) { content() }
    }
}

private fun Modifier.onGloballyPositionedCompat(onRect: (androidx.compose.ui.geometry.Rect) -> Unit): Modifier =
    this.then(Modifier.onGloballyPositioned { onRect(it.boundsInRoot()) })

/**
 * 可拖动排序的列表（平台优先级）。
 * 重写（031 版拖动时会抽搐）：拖动期间不改列表顺序，被拖的行直接跟手；
 * 其余行只根据「被拖到第几格」用弹簧滑到让位后的位置。每行记的是**绝对视觉位置**，
 * 松手提交新顺序时布局位置和视觉位置同一帧换算，不会跳一下。
 */
@Composable
fun <T> SettingsReorderList(
    items: List<T>,
    label: (T) -> String,
    onReorder: (List<T>) -> Unit,
    leading: @Composable (T) -> Unit = {},
    trailing: @Composable (T) -> Unit = {},
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val rowH = with(density) { ReorderRowHeight.toPx() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var order by remember { androidx.compose.runtime.mutableStateOf(items) }
    // 外部顺序变了（且不在拖动中）才同步进来。
    var dragging by remember { androidx.compose.runtime.mutableStateOf<T?>(null) }
    // 只在外部顺序真的变了时同步（刚提交、设置还没回写时，旧的 items 不会把顺序拉回去）。
    var seenItems by remember { androidx.compose.runtime.mutableStateOf(items) }
    if (items != seenItems) {
        seenItems = items
        if (dragging == null && items != order) order = items
    }
    var dragFrom by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var dragDy by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val dragTo = if (dragging == null) -1 else (dragFrom + kotlin.math.round(dragDy / rowH).toInt()).coerceIn(0, order.lastIndex)
    val visualY = remember { mutableMapOf<T, androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>() }
    val latestOnReorder = androidx.compose.runtime.rememberUpdatedState(onReorder)
    var lastTo by remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    if (dragTo != lastTo) {
        if (dragTo >= 0 && lastTo >= 0) androidx.compose.runtime.SideEffect { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
        lastTo = dragTo
    }
    Box(Modifier.fillMaxWidth().heightIn(min = ReorderRowHeight * order.size)) {
        order.forEachIndexed { index, item ->
            androidx.compose.runtime.key(item) {
                val y = visualY.getOrPut(item) { androidx.compose.animation.core.Animatable(index * rowH) }
                val isDragging = dragging == item
                // 让位：拖动中的目标格子。
                val targetIndex = when {
                    dragging == null || isDragging -> index
                    index in (dragFrom + 1)..dragTo -> index - 1
                    index in dragTo until dragFrom -> index + 1
                    else -> index
                }
                androidx.compose.runtime.LaunchedEffect(targetIndex, isDragging) {
                    if (!isDragging) y.animateTo(targetIndex * rowH, spring(dampingRatio = 0.86f, stiffness = 520f))
                }
                val lift by animateFloatAsState(if (isDragging) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow), label = "reorderLift")
                Column(
                    Modifier
                        .zIndex(if (isDragging) 2f else if (lift > 0.01f) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragFrom * rowH + dragDy else y.value
                            val s = 1f + 0.025f * lift
                            scaleX = s; scaleY = s
                            shadowElevation = 10.dp.toPx() * lift
                            shape = RoundedCornerShape(14.dp)
                        }
                        .background(groupCardColor)
                        .fillMaxWidth()
                        .height(ReorderRowHeight),
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val shownIndex = if (dragging == null) index else if (isDragging) dragTo else targetIndex
                        Text(
                            "${shownIndex + 1}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = Qs.colors.tertiaryLabel,
                            modifier = Modifier.widthIn(min = 14.dp),
                        )
                        leading(item)
                        Text(label(item), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        trailing(item)
                        Icon(
                            painterResource(R.drawable.ic_drag), UiText.DragToReorder(),
                            tint = Qs.colors.tertiaryLabel,
                            modifier = Modifier
                                .size(40.dp)
                                .padding(9.dp)
                                .pointerInput(item) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        // 按下把手立刻拿起（不等滑动阈值），避免先被外层滚动抢走。
                                        val from = order.indexOf(item)
                                        scope.launch { y.stop() }
                                        dragFrom = from
                                        dragDy = 0f
                                        dragging = item
                                        lastTo = from
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        while (true) {
                                            val ev = awaitPointerEvent()
                                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!c.pressed) break
                                            val dy = c.position.y - c.previousPosition.y
                                            val minDy = -from * rowH - rowH * 0.35f
                                            val maxDy = (order.lastIndex - from) * rowH + rowH * 0.35f
                                            dragDy = (dragDy + dy).coerceIn(minDy, maxDy)
                                            c.consume()
                                        }
                                        val to = (from + kotlin.math.round(dragDy / rowH).toInt()).coerceIn(0, order.lastIndex)
                                        val releaseY = from * rowH + dragDy
                                        scope.launch {
                                            y.snapTo(releaseY)
                                            val next = order.toMutableList().apply { add(to, removeAt(from)) }
                                            // 同一帧：清掉拖动状态 + 换成新顺序。所有行的视觉位置都是绝对坐标，不会跳。
                                            order = next
                                            dragging = null
                                            dragDy = 0f
                                            if (next != items) latestOnReorder.value(next)
                                            y.animateTo(to * rowH, spring(dampingRatio = 0.8f, stiffness = 520f))
                                        }
                                    }
                                },
                        )
                    }
                    val last = (if (dragging == null) index else if (isDragging) dragTo else targetIndex) == order.lastIndex
                    Box(
                        Modifier
                            .padding(start = 16.dp)
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .graphicsLayer { alpha = if (last || isDragging) 0f else 1f }
                            .background(Qs.colors.separator.copy(alpha = 0.5f)),
                    )
                }
            }
        }
    }
}

private val ReorderRowHeight = 54.dp
