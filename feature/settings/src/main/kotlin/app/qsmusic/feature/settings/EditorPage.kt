package app.qsmusic.feature.settings

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text

@Composable
internal fun EditorPage(
    title: String,
    padding: PaddingValues,
    back: () -> Unit,
    sections: List<String>,
    initial: Int = 0,
    preview: (@Composable (Int) -> Unit)? = null,
    content: @Composable ColumnScope.(Int) -> Unit,
) {
    val pager = rememberPagerState(initialPage = LocalLanding.current?.tab ?: initial) { sections.size }
    val scope = rememberCoroutineScope()
    val background = Qs.colors.groupedBackground
    val feedback = LocalHapticFeedback.current
    val scrolls = sections.indices.map { rememberScrollState() }
    OnScrollToTop { scrolls[pager.currentPage].animateScrollTo(0) }
    GlassPage(back, padding, title = title, background = background, edgeFade = { 0f }) { inner ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val bottom = (inner.calculateBottomPadding() - 32.dp +
                WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()).coerceAtLeast(0.dp)
            Column(Modifier.widthIn(max = 620.dp).fillMaxSize()
                .padding(top = inner.calculateTopPadding())) {
                BoxWithConstraints(Modifier.padding(horizontal = 16.dp).fillMaxWidth().selectableGroup()) {
                    val cell = maxWidth / sections.size
                    val density = LocalDensity.current
                    val tall = density.fontScale > 1.25f || cell < 74.dp
                    val height = if (tall) (40 * density.fontScale).dp.coerceAtLeast(56.dp) else 48.dp
                    Row {
                        sections.forEachIndexed { index, label ->
                            val active = index == pager.currentPage
                            val tint by animateColorAsState(if (active) Qs.colors.label else Qs.colors.secondaryLabel, label = "tab")
                            Box(Modifier.weight(1f).height(height).clip(CircleShape)
                                .selectable(active, role = Role.Tab) {
                                    feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        if (active) scrolls[index].animateScrollTo(0)
                                        else pager.animateScrollToPage(index)
                                    }
                                }, contentAlignment = Alignment.Center) {
                                Text(label, color = tint, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 18.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(Qs.colors.label.copy(.075f)))
                    Box(Modifier.align(Alignment.BottomStart).offset {
                        val position = pager.currentPage + pager.currentPageOffsetFraction
                        IntOffset((cell.toPx() * (position + .33f)).toInt(), 0)
                    }.size(cell * .34f, 3.dp).background(Qs.colors.action, CircleShape))
                }
                HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), pageSpacing = 4.dp, key = { it }) { index ->
                    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                        val pin = preview != null && maxHeight - bottom >= 335.dp && LocalDensity.current.fontScale <= 1.35f
                        Column {
                            if (pin) Box(Modifier.padding(top = 12.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))) {
                                preview?.invoke(index)
                            }
                            Box(Modifier.weight(1f)) {
                                Column(Modifier.fillMaxSize().searchViewport(scrolls[index], 10.dp, inner.calculateBottomPadding(), index)
                                    .verticalScroll(scrolls[index]).padding(top = 12.dp, bottom = bottom + 20.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (!pin && preview != null) Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))) {
                                        preview(index)
                                    }
                                    content(index)
                                }
                                Box(Modifier.fillMaxWidth().height(9.dp)
                                    .background(Brush.verticalGradient(listOf(background, Color.Transparent))))
                            }
                        }
                    }
                }
            }
            SettingsBottomFade(Modifier.align(Alignment.BottomCenter), inner.calculateBottomPadding())
        }
    }
}
