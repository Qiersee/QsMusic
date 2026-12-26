package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

@Composable
fun AdaptiveLabelValue(
    modifier: Modifier = Modifier,
    label: @Composable () -> Unit,
    value: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Box { label() }
            Box { value() }
        },
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val end = children[1].measure(loose)
        val gap = if (end.width > 0) 12.dp.roundToPx() else 0
        val stacked = end.width > 0 && constraints.hasBoundedWidth && stackLabelValue(
            constraints.maxWidth, children[0].maxIntrinsicWidth(Constraints.Infinity), end.width, gap,
        )
        val start = children[0].measure(
            if (stacked) loose else loose.offset(horizontal = -end.width - gap),
        )
        val width = constraints.constrainWidth(
            if (stacked) maxOf(start.width, end.width) else start.width + gap + end.width,
        )
        val height = constraints.constrainHeight(
            if (stacked) start.height + 2.dp.roundToPx() + end.height else maxOf(start.height, end.height),
        )
        layout(width, height) {
            if (stacked) {
                start.placeRelative(0, 0)
                end.placeRelative(0, height - end.height)
            } else {
                start.placeRelative(0, (height - start.height) / 2)
                end.placeRelative(width - end.width, (height - end.height) / 2)
            }
        }
    }
}

internal fun stackLabelValue(width: Int, label: Int, value: Int, gap: Int): Boolean =
    label > width - value - gap
