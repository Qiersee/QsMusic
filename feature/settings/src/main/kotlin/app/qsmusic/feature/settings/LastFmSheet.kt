package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.lastfm.LastFmSession
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.QsGlasmioSheet
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.theme.Qs
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val LastFmRed = Color(0xFFD51007)

@Composable
internal fun LastFmUploadSheet(
    session: LastFmSession,
    pendingCount: Int,
    busy: Boolean,
    statusText: String?,
    isError: Boolean,
    onDismiss: () -> Unit,
    onLoginAndUpload: (apiKey: String, apiSecret: String, username: String, password: String) -> Unit,
    onUpload: (reuploadAllRecent: Boolean) -> Unit,
    onDisconnect: () -> Unit,
) {
    val links = LocalUriHandler.current
    val cardColor = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Color(0xFFF5F5F7)

    var apiKey by remember(session.apiKey) { mutableStateOf(session.apiKey) }
    var apiSecret by remember(session.apiSecret) { mutableStateOf(session.apiSecret) }
    var username by remember(session.username) { mutableStateOf(session.username) }
    var password by remember { mutableStateOf("") }

    QsGlasmioSheet(
        title = UiText.LastFmUpload(),
        onDismissRequest = onDismiss,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (session.connected) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = UiText.LastFmAccount(),
                        icon = R.drawable.ic_person,
                        value = session.username,
                        onClick = null,
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = UiText.LastFmPending(),
                        icon = R.drawable.ic_stats,
                        value = UiText.LastFmCount(pendingCount),
                        onClick = null,
                    )
                    if (session.lastUploadedAtMs > 0L) {
                        SettingsDivider()
                        val formatted = remember(session.lastUploadedAtMs) {
                            Instant.ofEpochMilli(session.lastUploadedAtMs)
                                .atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                        }
                        SettingsRow(
                            title = UiText.LastFmSynced(),
                            icon = R.drawable.ic_history,
                            value = formatted,
                            onClick = null,
                        )
                    }
                }

                if (!statusText.isNullOrBlank()) {
                    StatusBanner(statusText, isError, cardColor)
                }

                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = UiText.LastFmAgain(),
                        icon = R.drawable.ic_arrow_up,
                        onClick = if (busy) null else { { onUpload(true) } },
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = UiText.LastFmLogout(),
                        icon = R.drawable.ic_logout,
                        destructive = true,
                        onClick = if (busy) null else onDisconnect,
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = UiText.LastFmGetKey(),
                        icon = R.drawable.ic_info,
                        onClick = { runCatching { links.openUri("https://www.last.fm/api/account/create") } },
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(cardColor)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LastFmField("API Key", apiKey, UiText.LastFmPasteKey()) { apiKey = it }
                    LastFmField("Shared Secret", apiSecret, UiText.LastFmPasteSecret(), password = true) { apiSecret = it }
                    LastFmField(UiText.LastFmUser(), username, UiText.LastFmUserHint()) { username = it }
                    LastFmField(UiText.LastFmPass(), password, UiText.LastFmPassHint(), password = true) { password = it }
                }

                if (!statusText.isNullOrBlank()) {
                    StatusBanner(statusText, isError, cardColor)
                }
            }
        }

        val canSubmit = if (session.connected) {
            !busy
        } else {
            !busy && apiKey.isNotBlank() && apiSecret.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .heightIn(min = 50.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (canSubmit) LastFmRed else LastFmRed.copy(alpha = 0.36f))
                .clickable(enabled = canSubmit) {
                    if (session.connected) onUpload(false)
                    else onLoginAndUpload(apiKey, apiSecret, username, password)
                },
            contentAlignment = Alignment.Center,
        ) {
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Text(
                        if (session.connected) UiText.LastFmUploading() else UiText.LastFmSigningIn(),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    if (session.connected) UiText.LastFmSend() else UiText.LastFmLoginSend(),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(text: String, isError: Boolean, cardColor: Color) {
    val color = if (isError) Color(0xFFFF3B30) else Color(0xFF34C759)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(color.copy(alpha = if (Qs.colors.isDark) 0.16f else 0.10f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun LastFmField(
    label: String,
    value: String,
    placeholder: String,
    password: Boolean = false,
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = Qs.colors.secondaryLabel,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(50))
                .background(if (Qs.colors.isDark) Qs.colors.background else Color.White)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 14.sp,
                    color = Qs.colors.tertiaryLabel,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = Qs.colors.label),
                cursorBrush = SolidColor(LastFmRed),
                visualTransformation = if (password) PasswordVisualTransformation() else app.qsmusic.core.designsystem.theme.inputFonts(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else KeyboardType.Ascii,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
