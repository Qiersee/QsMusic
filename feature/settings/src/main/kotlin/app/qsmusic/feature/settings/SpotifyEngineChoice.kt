package app.qsmusic.feature.settings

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
import androidx.compose.ui.platform.LocalContext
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
    val zh = LocalContext.current.resources.configuration.locales[0].language == "zh"
    fun tr(c: String, e: String) = if (zh) c else e
    val route by SoloistSettings.route.collectAsStateWithLifecycle()
    val fallback by SoloistSettings.fallback.collectAsStateWithLifecycle()
    val diagnostic by SoloistSettings.diagnostic.collectAsStateWithLifecycle()
    val detail = when (diagnostic) {
        "Soloist · EXPIRED" -> tr("组件已过期，请检查更新", "Component expired. Check for updates.")
        "Soloist · VERIFY" -> tr("组件校验失败，请修复", "Verification failed. Repair Soloist.")
        "Soloist · PAIR" -> tr("请重新配对 Soloist", "Pair Soloist again.")
        "Soloist · CONNECT" -> tr("Soloist 连接中断", "Soloist disconnected.")
        "Soloist · TIMEOUT" -> tr("Soloist 播放超时", "Soloist timed out.")
        else -> diagnostic
    }
    val reason = when (fallback) {
        Fallback.ACCOUNT -> tr("账号不可用，已回退至 WebView", "Account unavailable · switched to WebView")
        Fallback.SOLOIST -> tr("Soloist 暂不可用，已回退至 WebView", "Soloist unavailable · switched to WebView")
        Fallback.TIMEOUT -> tr("连接超时，已回退至 WebView", "Timed out · switched to WebView")
        Fallback.PLAYBACK -> tr("原生播放失败，已回退至 WebView", "Native playback failed · switched to WebView")
        null -> null
    }
    val statusLabel = when (val label = route.label) {
        "" -> tr("未在播放", "Idle")
        "×" -> tr("播放失败", "Failed")
        else -> label
    }
    val dotColor = when {
        route.label == "×" -> StatusRed
        fallback != null -> StatusAmber
        route.label.isNotEmpty() -> StatusGreen
        else -> Qs.colors.tertiaryLabel
    }
    val outputBadge = route.output?.takeIf { route.label == "Soloist" }?.let { out ->
        val khz = if (out.rate % 1000 == 0) "${out.rate / 1000}" else "%.1f".format(out.rate / 1000f)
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
                    tr("当前运行引擎", "Active engine"),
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
    val zh = LocalContext.current.resources.configuration.locales[0].language == "zh"
    fun tr(c: String, e: String) = if (zh) c else e

    SpotifyEngineStatusCard()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            tr("首选播放引擎", "PREFERRED ENGINE"),
            style = MaterialTheme.typography.labelMedium,
            color = Qs.colors.secondaryLabel,
            modifier = Modifier.padding(start = 12.dp),
        )
        SettingsGroup {
            SettingsRow(
                title = "WebView",
                subtitle = tr("内置网页播放器 · 兼容性好", "Built-in web player · High compatibility"),
                showChevron = false,
                onClick = if (busy) null else chooseWeb,
                trailing = {
                    if (!soloist) {
                        Text(
                            "✓",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.accent,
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
