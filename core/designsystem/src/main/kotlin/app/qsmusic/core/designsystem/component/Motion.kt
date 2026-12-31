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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.qsmusic.core.designsystem.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
    disabledReason: String? = null,
    transportMotion: Boolean? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    var skips by remember { mutableIntStateOf(0) }
    val skip = icon == R.drawable.ic_previous || icon == R.drawable.ic_next
    val pressed = transportMotion == null && interaction.collectIsPressedAsState().value
    val latestEnabled by rememberUpdatedState(enabled)
    val latestClick by rememberUpdatedState(onClick)
    val press by animateFloatAsState(
        if (pressed && enabled) 0.84f else 1f,
        if (pressed && enabled) tween(90) else spring(dampingRatio = 0.5f, stiffness = 520f),
        label = "iconPress",
    )
    Box(
        modifier
            .qsFocusRing(CircleShape)
            .then(
                if (enabled) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = true,
                        role = Role.Button,
                        onClick = {
                            if (latestEnabled && skip && transportMotion == true) skips++
                            dispatchIfEnabled(latestEnabled, latestClick)
                        },
                    )
                } else {
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false).consume()
                        }
                    }
                },
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription?.let { this.contentDescription = it }
                if (!enabled) {
                    disabled()
                    disabledReason?.let { stateDescription = it }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (transportMotion != null) {
            if (skip) SkipGlyph(icon == R.drawable.ic_previous, skips, transportMotion, Modifier.size(iconSize), tint)
            else PlaybackGlyph(icon == R.drawable.ic_pause, transportMotion, Modifier.size(iconSize), tint)
        } else AnimatedContent(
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
