package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.spotify.SoloistSettings
import app.qsmusic.core.data.spotify.SoloistSettings.Fallback
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text

private val StatusGreen = Color(0xFF34C759)
private val StatusAmber = Color(0xFFFF9F0A)
private val StatusRed = Color(0xFFFF3B30)

@Composable
internal fun SpotifyEngineStatusCard() {
    val route by SoloistSettings.route.collectAsStateWithLifecycle()
    val fallback by SoloistSettings.fallback.collectAsStateWithLifecycle()
    val diagnostic by SoloistSettings.diagnostic.collectAsStateWithLifecycle()
    val detail = when (diagnostic) {
        "Soloist · EXPIRED" -> UiText.SoloExpired()
        "Soloist · VERIFY" -> UiText.SoloVerify()
        "Soloist · PAIR" -> UiText.SoloRepairPair()
        "Soloist · CONNECT" -> UiText.SoloDisconnected()
        "Soloist · TIMEOUT" -> UiText.SoloTimeout()
        else -> diagnostic
    }
    val reason = when (fallback) {
        Fallback.ACCOUNT -> UiText.SoloAccountFallback()
        Fallback.SOLOIST -> UiText.SoloUnavailable()
        Fallback.TIMEOUT -> UiText.SoloTimeoutFallback()
        Fallback.PLAYBACK -> UiText.SoloNativeFallback()
        null -> null
    }
    val statusLabel = when (val label = route.label) {
        "" -> UiText.NotPlaying()
        "×" -> UiText.PlaybackFailed()
        else -> label
    }
    val dotColor = when {
        route.label == "×" -> StatusRed
        fallback != null -> StatusAmber
        route.label.isNotEmpty() -> StatusGreen
        else -> Qs.colors.tertiaryLabel
    }
    val locale = LocalConfiguration.current.locales[0]
    val outputBadge = route.output?.takeIf { route.label == "Soloist" }?.let { out ->
        val khz = if (out.rate % 1000 == 0) "${out.rate / 1000}" else "%.1f".format(locale, out.rate / 1000f)
        val depth = out.depth?.let { " · ${it}-bit" } ?: ""
        "${khz} kHz$depth"
    }
    val note = listOfNotNull(reason, detail.takeIf { it.isNotEmpty() }).joinToString("\n")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Qs.colors.secondaryBackground)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Text(
                    UiText.SoloActiveEngine(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Qs.colors.secondaryLabel,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (outputBadge != null) {
                    Text(
                        outputBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = Qs.colors.secondaryLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Qs.colors.fill)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                Text(
                    statusLabel,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Qs.colors.label,
                )
            }
        }
        if (note.isNotEmpty()) {
            val tint = if (route.label == "×") StatusRed else StatusAmber
            Text(
                note,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                color = tint,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.10f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
internal fun SpotifyEngineChoice(
    soloist: Boolean,
    busy: Boolean = false,
    chooseWeb: () -> Unit,
    soloistOption: (@Composable () -> Unit)? = null,
) {

    SpotifyEngineStatusCard()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            UiText.SoloPreferredEngine(),
            style = MaterialTheme.typography.labelMedium,
            color = Qs.colors.secondaryLabel,
            modifier = Modifier.padding(start = 12.dp),
        )
        SettingsGroup {
            SettingsRow(
                title = "WebView",
                subtitle = UiText.SoloWebEngine(),
                showChevron = false,
                onClick = if (busy) null else chooseWeb,
                trailing = {
                    if (!soloist) {
                        Text(
                            "✓",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.action,
                        )
                    }
                },
            )
            if (soloistOption != null) {
                SettingsDivider(withIcon = false)
                soloistOption()
            }
        }
    }
}
