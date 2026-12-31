package io.github.neoruaa.glasmio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

// A Dialog starts another Compose owner. Keep its host metrics just like StableMenuPopup.
@Composable
internal fun HostDensityDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val configuration = LocalViewConfiguration.current
    Dialog(onDismissRequest, properties) {
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalViewConfiguration provides configuration,
            content = content,
        )
    }
}
