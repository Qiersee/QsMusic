package app.qsmusic.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.qsmusic.core.data.spotify.SoloistSettings
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.*

@Composable
internal fun SoloistRow(account: String?) {
    val context = LocalContext.current
    val zh = context.resources.configuration.locales[0].language == "zh"
    var open by remember { mutableStateOf(false) }
    val label = if (zh) "播放方式" else "Playback method"
    SettingsGroup {
        SettingsRow(
            title = label,
            icon = R.drawable.ic_settings,
            value = "WebView",
            onClick = { open = true },
        )
    }
    if (open) {
        QsGlasmioSheet(title = label, onDismissRequest = { open = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SpotifyEngineChoice(soloist = false, chooseWeb = { SoloistSettings.enable(context, false) })
            }
        }
    }
}
