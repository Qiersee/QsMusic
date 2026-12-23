package app.qsmusic.feature.settings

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
        title = "上传到 Last.fm",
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
                // 已登录状态卡片
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = "Last.fm 账号",
                        icon = R.drawable.ic_person,
                        iconColor = LastFmRed,
                        value = session.username,
                        onClick = null,
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = "近 14 天待上传",
                        icon = R.drawable.ic_stats,
                        iconColor = Qs.colors.accent,
                        value = "${pendingCount} 条",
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
                            title = "上次同步",
                            icon = R.drawable.ic_history,
                            iconColor = Color(0xFF8E8E93),
                            value = formatted,
                            onClick = null,
                        )
                    }
                }

                // 状态反馈
                if (!statusText.isNullOrBlank()) {
                    StatusBanner(statusText, isError, cardColor)
                }

                // 操作区
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = "重新上传近 14 天全部记录",
                        icon = R.drawable.ic_arrow_up,
                        iconColor = Color(0xFF0A84FF),
                        onClick = if (busy) null else { { onUpload(true) } },
                    )
                    SettingsDivider()
                    SettingsRow(
                        title = "退出 Last.fm 账号",
                        icon = R.drawable.ic_logout,
                        iconColor = Color(0xFFFF3B30),
                        onClick = if (busy) null else onDisconnect,
                    )
                }
            } else {
                // API 申请入口
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                    SettingsRow(
                        title = "申请 Last.fm API Key",
                        icon = R.drawable.ic_info,
                        iconColor = LastFmRed,
                        onClick = { runCatching { links.openUri("https://www.last.fm/api/account/create") } },
                    )
                }

                // 表单卡片
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(cardColor)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LastFmField("API Key", apiKey, "粘贴 Last.fm API Key") { apiKey = it }
                    LastFmField("Shared Secret", apiSecret, "粘贴 Shared Secret", password = true) { apiSecret = it }
                    LastFmField("用户名", username, "Last.fm 用户名") { username = it }
                    LastFmField("密码", password, "Last.fm 密码", password = true) { password = it }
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
                        if (session.connected) "正在上传…" else "正在登录…",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            } else {
                Text(
                    if (session.connected) "立即上传" else "登录并上传",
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
