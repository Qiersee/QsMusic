package app.qsmusic.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp

@Composable
fun MotionIconButton(
    icon: Int,
    contentDescription: String?,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        if (pressed) 0.84f else 1f,
        if (pressed) tween(90) else spring(dampingRatio = 0.5f, stiffness = 520f),
        label = "iconPress",
    )
    Box(
        modifier
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .semantics { contentDescription?.let { this.contentDescription = it } },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            icon,
            transitionSpec = {
                (scaleIn(initialScale = 0.5f, animationSpec = spring(dampingRatio = 0.62f, stiffness = 520f)) + fadeIn(tween(120))) togetherWith
                    (scaleOut(targetScale = 0.5f, animationSpec = tween(130)) + fadeOut(tween(100)))
            },
            label = "iconSwap",
        ) { res ->
            Icon(
                painterResource(res),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(iconSize).graphicsLayer { scaleX = press; scaleY = press },
            )
        }
    }
}
