package app.qsmusic.core.designsystem.component

import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText

/** Fixed, mutually exclusive views. The moving indicator never owns a hit target. */
@Composable
fun QsSegmentedControl(labels: List<String>, selected: Int,
    indicatorColor: Color = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Qs.colors.background,
    selectedInk: Color = Qs.colors.action,
    pressFeedback: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    val input = LocalInputModeManager.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val indicator = RoundedCornerShape(13.dp)
    val index = selected.coerceIn(labels.indices)
    val reduced = rememberReducedMotion()
    val position by animateFloatAsState(index.toFloat(), SurfaceMotion.replace, label = "segment")
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Qs.colors.fill).padding(3.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size)
                .graphicsLayer { translationX = (if (reduced) index.toFloat() else position) * size.width * (if (rtl) -1 else 1) }
                .background(indicatorColor, indicator))
        }
        Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min)) {
            labels.forEachIndexed { i, label ->
                val active = index == i
                Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(indicator)
                    .qsFocusRing(indicator)
                    .selectable(active, interactionSource = null,
                        indication = if (pressFeedback) androidx.compose.foundation.LocalIndication.current else null,
                        role = Role.Tab) {
                        if (!active) {
                            onSelect(i)
                            if (input.inputMode == InputMode.Touch) haptic.qsTick()
                        }
                    }.padding(4.dp), contentAlignment = Alignment.Center) {
                    QsText(label, color = if (active) selectedInk else Qs.colors.secondaryLabel,
                        style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                        fontSize = 13.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
