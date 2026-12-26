package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.QsGlasmioSheet
import app.qsmusic.core.designsystem.component.QsSwitch
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText

@Composable
internal fun SpotifySetupDialog(
    initialId: String,
    onDismiss: () -> Unit,
    onEnable: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val links = LocalUriHandler.current
    var id by remember { mutableStateOf(initialId) }
    var accepted by remember { mutableStateOf(false) }
    var failedLink by remember { mutableStateOf<String?>(null) }
    val validId = SpotifyAuth.validClientId(id)
    val canEnable = accepted && validId

    fun open(url: String) {
        failedLink = null
        runCatching { links.openUri(url) }.onFailure { failedLink = url }
    }

    val cardColor = if (Qs.colors.isDark) Qs.colors.secondaryBackground else Color(0xFFF5F5F7)

    QsGlasmioSheet(
        title = UiText.SpotifyWarning(),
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
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        UiText.SpotifyRisks(),
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 20.sp,
                        color = Color(0xFFFF3B30),
                    )
                    Text(
                        UiText.SpotifyPrivacy(),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = Qs.colors.secondaryLabel,
                    )
                }
                SettingsDivider(withIcon = false)
                SettingsRow(
                    title = UiText.SpotifyPolicy(),
                    icon = R.drawable.ic_info,
                    onClick = { open("https://developer.spotify.com/policy") },
                )
            }

            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        UiText.SpotifySetup(),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = Qs.colors.secondaryLabel,
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (Qs.colors.isDark) Qs.colors.fill else Color.White)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val copied = runCatching {
                                    checkNotNull(cm).setPrimaryClip(ClipData.newPlainText("Redirect URI", SpotifyAuth.REDIRECT_URI))
                                }.isSuccess
                                app.qsmusic.core.model.PhoneNotices.show(if (copied) UiText.RedirectCopied() else UiText.ActionFailed(), if (copied) app.qsmusic.core.model.PhoneNotices.Kind.Share else app.qsmusic.core.model.PhoneNotices.Kind.Error)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectionContainer(Modifier.weight(1f)) {
                            Text(
                                SpotifyAuth.REDIRECT_URI,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = Qs.colors.label,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(UiText.CopyAddress(), style = MaterialTheme.typography.labelMedium, color = Qs.colors.action)
                    }
                    failedLink?.let {
                        SelectionContainer {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = Qs.colors.danger)
                        }
                    }
                }
                SettingsDivider(withIcon = false)
                SettingsRow(
                    title = UiText.SpotifyDashboard(),
                    icon = R.drawable.ic_share,
                    onClick = { open("https://developer.spotify.com/dashboard") },
                )
            }

            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardColor)) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Client ID",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = Qs.colors.label,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${id.length}/32",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (id.isNotEmpty() && !validId) Color(0xFFFF3B30) else Qs.colors.secondaryLabel,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(50))
                            .background(if (Qs.colors.isDark) Qs.colors.fill else Color.White)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        if (id.isEmpty()) {
                            Text(
                                UiText.ClientIdHint(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Qs.colors.tertiaryLabel,
                            )
                        }
                        BasicTextField(
                            value = id,
                            onValueChange = { id = it.trim().take(128); accepted = false },
                            singleLine = true,
                            visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Qs.colors.label),
                            cursorBrush = SolidColor(Qs.colors.action),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                SettingsDivider(withIcon = false)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .toggleable(accepted, role = Role.Switch) { accepted = it }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        UiText.SpotifyAccept(),
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 18.sp,
                        color = Qs.colors.label,
                        modifier = Modifier.weight(1f),
                    )
                    QsSwitch(checked = accepted)
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        val btnAlpha by animateFloatAsState(if (canEnable) 1f else 0.42f, tween(200), label = "spotifyEnableAlpha")
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .graphicsLayer { alpha = btnAlpha }
                .height(50.dp)
                .clip(RoundedCornerShape(50))
                .background(Qs.colors.action)
                .clickable(enabled = canEnable) { onEnable(id, accepted) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                UiText.SpotifyEnable(),
                color = Qs.colors.onAction,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}
