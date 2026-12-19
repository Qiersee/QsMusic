package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.log.AppLogger
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun LogSettingsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logVersion by AppLogger.version.collectAsStateWithLifecycle()

    var enabled by remember { mutableStateOf(AppLogger.isEnabled()) }
    var logText by remember { mutableStateOf("") }
    var sizeBytes by remember { mutableStateOf(0L) }

    LaunchedEffect(logVersion) {
        val (tail, bytes) = withContext(Dispatchers.IO) {
            AppLogger.readTail(250) to AppLogger.sizeBytes()
        }
        logText = tail
        sizeBytes = bytes
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val content = AppLogger.buildExportContent()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot open output stream")
                }.isSuccess
            }
            val msg = if (ok) UiText.LogsExported() else UiText.CouldnTSave()
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun shareLogs() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = AppLogger.prepareShareFile(context)
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
            }
            result.onSuccess { uri ->
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, AppLogger.defaultExportFileName())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(
                    Intent.createChooser(send, UiText.ShareLogs())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure {
                Toast.makeText(context, UiText.ActionFailed(), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val sizeLabel = remember(sizeBytes) { formatLogSize(sizeBytes) }
    val cardBg = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Qs.colors.background

    SettingsPage(UiText.Logs(), contentPadding, onBack) {
        SettingsGroup {
            SettingsSwitchRow(
                title = UiText.EnableLogging(),
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    AppLogger.setEnabled(it)
                },
            )
            SettingsDivider(withIcon = false)
            SettingsRow(
                title = UiText.ExportLogs(),
                icon = R.drawable.ic_download,
                iconColor = Color(0xFF0A84FF),
                onClick = { exportLauncher.launch(AppLogger.defaultExportFileName()) },
            )
            SettingsDivider()
            SettingsRow(
                title = UiText.ShareLogs(),
                icon = R.drawable.ic_share,
                iconColor = Color(0xFF34C759),
                onClick = ::shareLogs,
            )
            SettingsDivider()
            SettingsRow(
                title = UiText.ClearLogs(),
                icon = R.drawable.ic_trash,
                iconColor = Color(0xFFFF3B30),
                value = sizeLabel,
                onClick = {
                    scope.launch(Dispatchers.IO) { AppLogger.clear() }
                },
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .padding(14.dp),
        ) {
            if (logText.isBlank()) {
                Text(
                    text = UiText.NoLogsYet(),
                    fontSize = 13.sp,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                SelectionContainer {
                    Text(
                        text = logText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = FontFamily.Monospace,
                        color = Qs.colors.secondaryLabel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

private fun formatLogSize(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024f * 1024f))
}
