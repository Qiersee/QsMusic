package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.launch
import kotlin.math.abs

class SheetState internal constructor() {
    internal var request by mutableStateOf<Request?>(null)

    internal class Request(val content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit)

    fun show(content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit) {
        if (request == null) request = Request(content)
    }
}

val LocalSheet = staticCompositionLocalOf { SheetState() }

@Composable
fun SheetHost(content: @Composable () -> Unit) {
    val state = remember { SheetState() }
    CompositionLocalProvider(LocalSheet provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            state.request?.let { req -> key(req) { SheetOverlay(req) { state.request = null } } }
        }
    }
}

@Composable
private fun SheetOverlay(request: SheetState.Request, onClosed: () -> Unit) {
    val scope = rememberCoroutineScope()
    val dark = Qs.colors.isDark
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val full = constraints.maxHeight.toFloat()
        val offset = remember { Animatable(full) }
        var sheetHeight by remember { mutableStateOf(full) }
        var closing by remember { mutableStateOf(false) }
        val open = spring<Float>(dampingRatio = 0.88f, stiffness = 420f)
        fun dismiss(velocity: Float = 0f) {
            if (closing) return
            closing = true
            scope.launch {
                offset.animateTo(sheetHeight + 24f, spring(dampingRatio = 1f, stiffness = 520f), velocity)
                onClosed()
            }
        }
        LaunchedEffect(Unit) { offset.animateTo(0f, open) }
        BackHandler(!closing) { dismiss() }
        val visible = (1f - offset.value / sheetHeight.coerceAtLeast(1f)).coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = visible }
                .background(Color.Black.copy(alpha = if (dark) 0.5f else 0.32f))
                .clickable(remember { MutableInteractionSource() }, null) { dismiss() },
        )
        val drag = rememberDraggableState { delta ->
            scope.launch { offset.snapTo((offset.value + delta).let { if (it < 0f) it * 0.25f else it }) }
        }
        fun settle(velocity: Float) {
            if (velocity > 1400f || offset.value > sheetHeight * 0.3f) dismiss(velocity)
            else scope.launch { offset.animateTo(0f, open, velocity) }
        }
        val nested = remember {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (available.y < 0f && offset.value > 0f) {
                        val used = maxOf(available.y, -offset.value)
                        scope.launch { offset.snapTo(offset.value + used) }
                        return Offset(0f, used)
                    }
                    return Offset.Zero
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (available.y > 0f && source == NestedScrollSource.UserInput) {
                        scope.launch { offset.snapTo(offset.value + available.y) }
                        return Offset(0f, available.y)
                    }
                    return Offset.Zero
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (offset.value > 0f) { settle(available.y); return available }
                    return Velocity.Zero
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.9f)
                .onSizeChanged { sheetHeight = it.height.toFloat() }
                .graphicsLayer { translationY = offset.value.coerceAtLeast(-40f) }
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(if (dark) Color(0xFF1C1C1E) else Color.White)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .nestedScroll(nested)
                .draggable(drag, Orientation.Vertical, onDragStopped = { settle(it) })
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(Qs.colors.tertiaryLabel))
            }
            request.content(this) { dismiss() }
        }
    }
}

@Composable
fun SheetHeader(
    title: @Composable () -> Unit,
    onCancel: () -> Unit,
    trailing: String? = null,
    trailingEnabled: Boolean = true,
    onTrailing: () -> Unit = {},
) {
    Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp)) {
        SheetTextButton(UiText.Cancel(), onCancel, Modifier.align(Alignment.CenterStart))
        Box(Modifier.align(Alignment.Center).padding(horizontal = 96.dp)) { title() }
        if (trailing != null) {
            AnimatedContent(
                trailing,
                Modifier.align(Alignment.CenterEnd),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                label = "sheetTrailing",
            ) { text -> SheetTextButton(text, onTrailing, enabled = trailingEnabled, bold = true) }
        }
    }
}

@Composable
private fun SheetTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, bold: Boolean = false) {
    val alpha by animateFloatAsState(if (enabled) 1f else 0.35f, tween(200), label = "sheetBtn")
    Text(
        text,
        color = Qs.colors.accent,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        modifier = modifier
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
fun SelectCircle(selected: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(if (selected) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "select")
    val accent = Qs.colors.accent
    val outline = Qs.colors.tertiaryLabel
    Canvas(modifier.size(22.dp).graphicsLayer { alpha = if (enabled) 1f else 0.35f }) {
        val r = size.minDimension / 2f
        val stroke = 1.5.dp.toPx()
        drawCircle(outline.copy(alpha = outline.alpha * (1f - p.coerceIn(0f, 1f))), r - stroke / 2f, style = Stroke(stroke))
        val fill = p.coerceAtLeast(0f)
        if (fill > 0f) drawCircle(accent, r * (0.55f + 0.45f * fill).coerceAtMost(1.08f), alpha = fill.coerceAtMost(1f))
        val check = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
        if (check > 0f) {
            val a = Offset(size.width * 0.29f, size.height * 0.52f)
            val b = Offset(size.width * 0.44f, size.height * 0.66f)
            val c = Offset(size.width * 0.72f, size.height * 0.37f)
            val w = 2.dp.toPx()
            val first = (check / 0.4f).coerceAtMost(1f)
            drawLine(Color.White, a, a + (b - a) * first, w, StrokeCap.Round)
            if (check > 0.4f) {
                val second = (check - 0.4f) / 0.6f
                drawLine(Color.White, b, b + (c - b) * second, w, StrokeCap.Round)
            }
        }
    }
}

data class PickerAction(
    val label: String,
    val icon: Int?,
    val primary: Boolean = false,
    val children: List<PickerAction> = emptyList(),
    val accepts: (Track) -> Boolean = { true },
    val run: (List<Track>) -> Unit = {},
)

fun SheetState.pickTracks(title: String, tracks: List<Track>, actions: List<PickerAction>, preselectAll: Boolean = false) {
    if (tracks.isEmpty()) return
    show { dismiss -> TrackPicker(title, tracks, actions, preselectAll, dismiss) }
}

private fun PickerAction.acceptsAny(track: Track): Boolean =
    if (children.isEmpty()) accepts(track) else children.any { it.acceptsAny(track) }

@Composable
private fun ColumnScope.TrackPicker(
    title: String,
    tracks: List<Track>,
    actions: List<PickerAction>,
    preselectAll: Boolean,
    dismiss: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val selectable = remember(tracks) { tracks.filter { t -> actions.any { it.acceptsAny(t) } }.map { it.key }.toSet() }
    val selected = remember { mutableStateListOf<String>().apply { if (preselectAll) addAll(selectable) } }
    val allSelected by remember { derivedStateOf { selectable.isNotEmpty() && selected.size == selectable.size } }
    val picked = { tracks.filter { it.key in selected } }
    SheetHeader(
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = Qs.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                AnimatedContent(
                    selected.size,
                    transitionSpec = {
                        val up = targetState > initialState
                        (slideInVertically(spring(stiffness = 600f)) { if (up) it / 2 else -it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically(spring(stiffness = 600f)) { if (up) -it / 2 else it / 2 } + fadeOut(tween(120)))
                    },
                    label = "pickedCount",
                ) { n ->
                    Text(UiText.SelectedSongs(n), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Qs.colors.label, textAlign = TextAlign.Center)
                }
            }
        },
        onCancel = dismiss,
        trailing = if (allSelected) UiText.DeselectAll() else UiText.SelectAll(),
        trailingEnabled = selectable.isNotEmpty(),
        onTrailing = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (allSelected) selected.clear() else { selected.clear(); selected.addAll(selectable) }
        },
    )
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.weight(1f, fill = false).fillMaxWidth(),
        state = list,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        itemsIndexed(tracks, key = { i, t -> "${t.key}#$i" }) { _, track ->
            val enabled = track.key in selectable
            val isOn = track.key in selected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (isOn) selected.remove(track.key) else selected.add(track.key)
                    }
                    .padding(horizontal = 20.dp, vertical = 7.dp)
                    .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectCircle(isOn, enabled)
                Spacer(Modifier.width(14.dp))
                Artwork(track.coverUrl, 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(track.title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlatformLogo(track.source, size = 12.dp, color = Qs.colors.secondaryLabel)
                        Text(track.artistText, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    val any = selected.isNotEmpty()
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        actions.forEach { action ->
            PickerActionButton(action, primary = action.primary, enabled = any, picked = picked, done = dismiss, modifier = Modifier.weight(1f))
        }
    }
}

private fun List<PickerAction>.toPickerMorphItems(picked: () -> List<Track>, done: () -> Unit): List<MorphMenuItem> =
    mapNotNull { child ->
        val count = picked().count { child.acceptsAny(it) }
        if (count <= 0) return@mapNotNull null
        if (child.children.isEmpty()) {
            MorphMenuItem(child.label, child.icon) {
                val tracks = picked().filter(child.accepts)
                if (tracks.isNotEmpty()) child.run(tracks)
                done()
            }
        } else {
            val sub = child.children.toPickerMorphItems(picked, done)
            if (sub.isEmpty()) return@mapNotNull null
            MorphMenuItem(child.label, child.icon, children = sub)
        }
    }

@Composable
private fun PickerActionButton(
    action: PickerAction,
    primary: Boolean,
    enabled: Boolean,
    picked: () -> List<Track>,
    done: () -> Unit,
    modifier: Modifier,
) {
    val anchor = rememberMorphAnchor()
    val alpha by animateFloatAsState(if (enabled) 1f else 0.4f, tween(220), label = "pickerAction")
    val bg = if (primary) Qs.colors.accent else Qs.colors.fill
    val fg = if (primary) Color.White else Qs.colors.label
    val content: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            action.icon?.let {
                Icon(painterResource(it), null, tint = fg, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(action.label, color = fg, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
    Box(
        modifier
            .then(anchor.modifier)
            .graphicsLayer { this.alpha = alpha }
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(enabled = enabled) {
                if (action.children.isEmpty()) {
                    action.run(picked().filter(action.accepts)); done()
                } else {
                    anchor.open(
                        action.children.toPickerMorphItems(picked, done).ifEmpty {
                            listOf(MorphMenuItem(UiText.NothingToDo(), null) {})
                        },
                        width = 230.dp,
                    ) {
                        Box(Modifier.fillMaxSize().background(bg), contentAlignment = Alignment.Center) { content() }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun WheelPicker(
    count: Int,
    initial: Int,
    label: (Int) -> String,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    textColor: androidx.compose.ui.graphics.Color = Qs.colors.label,
) {
    val itemHeight = 44.dp
    val visible = 5
    val state = rememberLazyListState(initial)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemPx = with(density) { itemHeight.toPx() }
    LaunchedEffect(state) {
        snapshotFlow {
            state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > itemPx / 2) 1 else 0
        }.collect { i ->
            val v = i.coerceIn(0, count - 1)
            onSelected(v)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    LazyColumn(
        modifier.height(itemHeight * visible),
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state),
        contentPadding = PaddingValues(vertical = itemHeight * (visible / 2)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count) { i ->
            Box(
                Modifier
                    .height(itemHeight)
                    .fillMaxWidth()
                    .graphicsLayer {
                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
                        val center = state.layoutInfo.viewportStartOffset + state.layoutInfo.viewportSize.height / 2f
                        val d = if (info == null) 2f else abs((info.offset + info.size / 2f) - center) / itemPx
                        val t = (d / 2.5f).coerceIn(0f, 1f)
                        alpha = 1f - 0.75f * t
                        scaleX = 1f - 0.18f * t
                        scaleY = scaleX
                        rotationX = 0f
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(i), style = MaterialTheme.typography.titleLarge, color = textColor)
            }
        }
    }
}

fun SheetState.pickDuration(title: String, initialMinutes: Int, onPicked: (Int) -> Unit) {
    show { dismiss -> DurationPicker(title, initialMinutes, onPicked, dismiss) }
}

@Composable
private fun ColumnScope.DurationPicker(title: String, initialMinutes: Int, onPicked: (Int) -> Unit, dismiss: () -> Unit) {
    var hours by remember { mutableStateOf(initialMinutes / 60) }
    var minutes by remember { mutableStateOf(initialMinutes % 60) }
    val total = hours * 60 + minutes
    SheetHeader(
        title = { Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Qs.colors.label) },
        onCancel = dismiss,
        trailing = UiText.Start(),
        trailingEnabled = total > 0,
        onTrailing = { onPicked(total); dismiss() },
    )
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(Qs.colors.fill))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WheelPicker(24, hours, { "$it" }, { hours = it }, Modifier.weight(1f))
            Text(UiText.HoursUnit(), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, modifier = Modifier.width(56.dp))
            WheelPicker(60, minutes, { "%02d".format(it) }, { minutes = it }, Modifier.weight(1f))
            Text(UiText.MinutesUnit(), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, modifier = Modifier.width(56.dp))
        }
    }
    Spacer(Modifier.height(16.dp))
}
