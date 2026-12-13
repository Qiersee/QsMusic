package app.qsmusic.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.model.UiText

@Composable
internal fun SpotifySetupDialog(
    initialId: String,
    onDismiss: () -> Unit,
    onEnable: (String, Boolean) -> Unit,
) {
    val links = LocalUriHandler.current
    var id by remember { mutableStateOf(initialId) }
    var accepted by remember { mutableStateOf(false) }
    var failedLink by remember { mutableStateOf<String?>(null) }
    fun open(url: String) {
        runCatching { links.openUri(url) }.onFailure { failedLink = url }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(UiText.SpotifyWarning()) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(UiText.SpotifyRisks(), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { open("https://developer.spotify.com/policy") }) {
                    Text(UiText.SpotifyPolicy())
                }
                Text(UiText.SpotifyPrivacy())
                Text(UiText.SpotifySetup())
                SelectionContainer { Text(SpotifyAuth.REDIRECT_URI) }
                TextButton(onClick = { open("https://developer.spotify.com/dashboard") }) {
                    Text(UiText.SpotifyDashboard())
                }
                failedLink?.let { SelectionContainer { Text(it) } }
                OutlinedTextField(
                    value = id,
                    onValueChange = { id = it.trim(); accepted = false },
                    label = { Text("Client ID") },
                    singleLine = true,
                    isError = id.isNotEmpty() && !SpotifyAuth.validClientId(id),
                    supportingText = { Text(id.length.toString() + "/32") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier.fillMaxWidth().toggleable(accepted, role = Role.Checkbox) { accepted = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = accepted, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                    Text(UiText.SpotifyAccept())
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = accepted && SpotifyAuth.validClientId(id),
                onClick = { onEnable(id, accepted) },
            ) { Text(UiText.SpotifyEnable()) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(UiText.Cancel()) } },
    )
}
