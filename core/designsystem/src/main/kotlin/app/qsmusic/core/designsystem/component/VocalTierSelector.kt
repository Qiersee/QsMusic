package app.qsmusic.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import app.qsmusic.core.designsystem.theme.QsText
import app.qsmusic.core.model.UiText

/** Drag previews position only. Committing a model can reload a large native runtime. */
@Composable
fun VocalTierSelector(ultra: Boolean, change: (Boolean) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val latest by rememberUpdatedState(change)
    val committed by rememberUpdatedState(ultra)
    var drag by remember { mutableStateOf<Float?>(null) }
    val goal = drag ?: if (ultra) 1f else 0f
    val motion by animateFloatAsState(goal, spring(.82f, 540f), label = "tier")
    val progress = if (rememberReducedMotion()) goal else motion.coerceIn(0f, 1f)
    fun choose(next: Boolean) {
        if (next != committed) {
            haptic.qsTap()
            latest(next)
        }
    }
    BoxWithConstraints(Modifier.width(144.dp).heightIn(min = 44.dp).selectableGroup()
        .pointerInput(rtl) {
            fun move(x: Float) {
                val fraction = x / size.width.coerceAtLeast(1)
                drag = ((if (rtl) 1f - fraction else fraction) * 2f - .5f).coerceIn(0f, 1f)
            }
            detectHorizontalDragGestures(
                onDragStart = { move(it.x) },
                onDragCancel = { drag = null },
                onDragEnd = { drag?.let { choose(it >= .5f) }; drag = null },
            ) { event, _ -> event.consume(); move(event.position.x) }
        }, contentAlignment = Alignment.CenterStart) {
        val half = maxWidth / 2
        Box(Modifier.fillMaxWidth().height(32.dp).background(Color.White.copy(.12f), CircleShape))
        Box(Modifier.offset(x = half * progress).width(half).height(32.dp)
            .padding(2.dp).background(Color.White, CircleShape))
        Row(Modifier.fillMaxWidth()) {
            listOf(UiText.Standard(), UiText.VocalUltra()).forEachIndexed { i, label ->
                Box(Modifier.weight(1f).heightIn(min = 44.dp).qsFocusRing(CircleShape, onDark = true)
                    .selectable(ultra == (i == 1), interactionSource = null, indication = null, role = Role.RadioButton) { choose(i == 1) },
                    contentAlignment = Alignment.Center) {
                    QsText(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, lineHeight = 13.sp,
                        color = lerp(Color.White.copy(.84f), Color(0xFF141418), if (i == 0) 1f - progress else progress))
                }
            }
        }
    }
}
