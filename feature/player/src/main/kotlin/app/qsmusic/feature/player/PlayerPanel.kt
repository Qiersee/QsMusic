package app.qsmusic.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.component.PanelMotion
import app.qsmusic.core.designsystem.component.rememberFrostedBackdrop
import app.qsmusic.core.designsystem.component.rememberTintPalette
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight

// Keep white labels legible even when the source is a white cover. Never change
// the artwork palette itself or the user's navigation material.
internal fun playerPanelTint(cover: Color): Color {
    val night = Color(0xFF121216)
    val tint = lerp(cover, night, .36f)
    if (tint.luminance() <= .075f) return tint
    var low = 0f
    var high = 1f
    repeat(8) {
        val mix = (low + high) / 2f
        if (lerp(night, tint, mix).luminance() <= .075f) low = mix else high = mix
    }
    return lerp(night, tint, low)
}

internal object PlayerPanel {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val group = Color.White.copy(alpha = .075f)
    val offTrack = Color.White.copy(alpha = .18f)
    val secondary = Color.White.copy(alpha = .82f)
    val line = Color.White.copy(alpha = .10f)
    const val scrim = .38f
}

@Composable
internal fun Modifier.playerPanel(
    backdrop: Backdrop,
    coverUrl: String?,
    openness: Float,
    motion: PanelMotion,
): Modifier {
    val cover = rememberTintPalette(coverUrl).background
    val tint = remember(cover) { playerPanelTint(cover) }
    // Read both during composition so a paused queue still invalidates the layer.
    val exposure = openness * (1f - motion.dragFraction)
    return drawBackdrop(
        backdrop = rememberFrostedBackdrop(backdrop),
        shape = { PlayerPanel.shape },
        effects = { vibrancy(); blur(36.dp.toPx()) },
        highlight = { Highlight.Default.copy(alpha = .14f) },
        onDrawSurface = { drawRect(tint.copy(alpha = 1f - .10f * exposure)) },
    ).clip(PlayerPanel.shape)
}

@Composable
internal fun PlayerPanelHandle(modifier: Modifier) {
    Box(modifier.size(36.dp, 4.dp).clip(CircleShape).background(Color.White.copy(alpha = .32f)))
}
