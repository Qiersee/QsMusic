package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs

val LocalHighlightTrackRow = staticCompositionLocalOf { true }

/** Keep the title origin and the accessibility announcement stable in both modes. */
@Composable
fun Modifier.currentTrack(current: Boolean, tint: Color = Qs.colors.selectedSurface): Modifier {
    if (!current) return this
    val description = stringResource(R.string.mini_player_playing)
    val base = if (LocalHighlightTrackRow.current) background(tint) else this
    return base.semantics { stateDescription = description }
}
