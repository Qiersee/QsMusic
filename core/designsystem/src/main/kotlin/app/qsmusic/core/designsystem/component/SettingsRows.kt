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
import androidx.compose.foundation.border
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


private val LocalInGroup = compositionLocalOf { false }

val groupCardColor: Color @Composable get() = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Color.White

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

@Composable
private fun RowIcon(icon: Int, destructive: Boolean = false) {
    Box(Modifier.size(RowIconSize), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(18.dp),
            tint = if (destructive) Qs.colors.danger else Qs.colors.label,
        )
    }
}

private val RowIconSize = 22.dp

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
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
        icon?.let { RowIcon(it, destructive = destructive) }
        AdaptiveLabelValue(
            modifier = Modifier.weight(1f),
            label = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                        color = if (destructive) Qs.colors.danger else Qs.colors.label,
                    )
                    subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
                }
            },
            value = {
                if (!value.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            value,
                            modifier = Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = Qs.colors.secondaryLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        trailing()
                    }
                }
            },
        )
        if (value.isNullOrBlank()) trailing()
        if (showChevron) Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Qs.colors.outline, modifier = Modifier.size(15.dp))
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    offTrack: Color = defaultSwitchTrack(),
    whiteThumb: Boolean = false,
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
        icon?.let { RowIcon(it) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel) }
        }
        QsSwitch(checked, pressed = interaction, offTrack = offTrack, whiteThumb = whiteThumb)
    }
}

@Composable
fun SettingsChoiceRow(title: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    subtitle: String? = null, showUnselected: Boolean = false) {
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
        if (showUnselected && !selected) {
            Box(Modifier.size(18.dp).border(1.5.dp, Qs.colors.tertiaryLabel, CircleShape))
        } else if (showUnselected) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = Qs.colors.action)
        } else AnimatedVisibility(selected, enter = scaleIn() + fadeIn(), exit = fadeOut()) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp), tint = Qs.colors.action)
        }
    }
}

@Composable
fun QsSwitch(checked: Boolean, modifier: Modifier = Modifier, pressed: MutableInteractionSource? = null,
    offTrack: Color = defaultSwitchTrack(),
    whiteThumb: Boolean = false,
) {
    val isPressed = pressed?.collectIsPressedAsState()?.value ?: false
    val track by animateColorAsState(if (checked) Qs.colors.controlTint else offTrack, label = "switchTrack")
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
                .background(if (!whiteThumb && checked && app.qsmusic.core.designsystem.theme.QsColorContrast.contrastRatio(Color.White, Qs.colors.controlTint) < 2.0)
                    app.qsmusic.core.designsystem.theme.QsColorContrast.DarkInk else Color.White),
        )
    }
}

val SettingsGroupGap = 24.dp

private val GroupCorner = 24.dp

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
            Text(label(value), modifier = Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.secondaryLabel, maxLines = 2)
            Icon(painterResource(R.drawable.ic_chevron_down), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(13.dp))
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interaction, indication = null) {
                anchor?.let { a ->
                    menu.open(
                        key,
                        a,
                        options.map { o ->
                            MorphMenuItem(
                                label = label(o),
                                checked = showCheck && o == value,
                                role = if (showCheck) MenuItemRole.Radio else MenuItemRole.Action,
                                onClick = { onSelect(o) },
                            )
                        },
                        width = 220.dp,
                        bare = true,
                        glasmioAnchor = glasmioAnchor,
                        keyContent = content,
                    )
                }
            }
            .background(if (scale < 1f) Qs.colors.fill.copy(alpha = 0.5f) else Color.Transparent)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon?.let { RowIcon(it) }
        AdaptiveLabelValue(
            modifier = Modifier.weight(1f),
            label = { Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label) },
            value = {
                Box(
                    Modifier
                        .onGloballyPositionedCompat { anchor = it }
                        .glasmioMenuAnchor(glasmioAnchor)
                        .graphicsLayer { alpha = valueAlpha },
                ) { content() }
            },
        )
    }
}

private fun Modifier.onGloballyPositionedCompat(onRect: (androidx.compose.ui.geometry.Rect) -> Unit): Modifier =
    this.then(Modifier.onGloballyPositioned { onRect(it.boundsInRoot()) })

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
    var dragging by remember { androidx.compose.runtime.mutableStateOf<T?>(null) }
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

@Composable
private fun defaultSwitchTrack() = if (Qs.colors.isDark) Color(0xFF39393D) else Color(0xFFE9E9EA)
