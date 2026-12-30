package app.qsmusic.feature.settings

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.qsmusic.core.designsystem.component.rememberReducedMotion
import app.qsmusic.core.designsystem.theme.Qs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

internal class SearchLanding(val key: String, val tab: Int, val used: MutableState<Boolean>) {
    var viewport: LayoutCoordinates? = null
    var scroll: ScrollState? = null
    var top = 0f
    var bottom = 0f
}
internal val LocalLanding = staticCompositionLocalOf<SearchLanding?> { null }

@Composable
fun SearchDestination(target: String?, content: @Composable () -> Unit) {
    if (target == null) { content(); return }
    val used = rememberSaveable(target) { mutableStateOf(false) }
    val landing = remember(target) {
        SearchLanding(target.substringAfter(':'), target.substringBefore(':').toIntOrNull() ?: 0, used)
    }
    CompositionLocalProvider(LocalLanding provides landing, content = content)
}

@Composable
internal fun Modifier.searchViewport(
    scroll: ScrollState, top: Dp, bottom: Dp, tab: Int = 0,
): Modifier {
    val landing = LocalLanding.current ?: return this
    if (tab != landing.tab) return this
    val density = LocalDensity.current
    return onGloballyPositioned {
        landing.viewport = it
        landing.scroll = scroll
        landing.top = with(density) { top.toPx() }
        landing.bottom = with(density) { bottom.toPx() }
    }
}

// Only wrap the actual target. Normal visits keep the original layout tree.
@Composable
internal fun SettingAnchor(key: String, content: @Composable () -> Unit) {
    val landing = LocalLanding.current
    if (landing == null || landing.key != key) { content(); return }
    val life = LocalLifecycleOwner.current.lifecycle
    val reduced = rememberReducedMotion()
    val focus = remember { FocusRequester() }
    val bounds = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val glow = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(landing) {
        if (landing.used.value) return@LaunchedEffect
        life.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        val row = snapshotFlow { bounds.value }.first { it != null } ?: return@LaunchedEffect
        withFrameNanos { }
        val view = landing.viewport ?: return@LaunchedEffect
        val scroll = landing.scroll ?: return@LaunchedEffect
        if (!row.isAttached || !view.isAttached || landing.used.value) return@LaunchedEffect
        landing.used.value = true
        if (scroll.isScrollInProgress) return@LaunchedEffect
        val y = row.positionInRoot().y - view.positionInRoot().y
        val end = view.size.height - landing.bottom
        if (y < landing.top || y + row.size.height > end) {
            val center = landing.top + (end - landing.top - row.size.height).coerceAtLeast(0f) * .42f
            val dest = (scroll.value + y - center).roundToInt().coerceIn(0, scroll.maxValue)
            if (reduced) scroll.scrollTo(dest)
            else scroll.animateScrollTo(dest, androidx.compose.animation.core.tween(350))
        }
        if (!row.isAttached) return@LaunchedEffect
        focus.requestFocus()
        glow.snapTo(1f)
        delay(if (reduced) 1600L else 850L)
        if (reduced) glow.snapTo(0f)
        else glow.animateTo(0f, androidx.compose.animation.core.tween(750))
    }
    val tint = Qs.colors.action
    Box(Modifier.fillMaxWidth().onGloballyPositioned { bounds.value = it }
        .focusRequester(focus)
        .semantics { liveRegion = LiveRegionMode.Polite }
        .background(tint.copy(alpha = glow.value * .14f))) { content() }
}
