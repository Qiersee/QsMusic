package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.backup.LocalBackup
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@HiltViewModel
internal class BackupViewModel @Inject constructor(private val backup: LocalBackup) : ViewModel() {
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf<UiText?>(null)

    fun runTransfer(uri: Uri, restore: Boolean) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                if (restore) backup.restore(uri) else backup.export(uri)
                result = if (restore) UiText.BackupRestored else UiText.BackupSaved
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                result = if (restore) UiText.BackupInvalid else UiText.BackupFailed
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun BackupControls(vm: BackupViewModel = hiltViewModel()) {
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) vm.runTransfer(it, false)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending = it }
    SettingsGroup(title = UiText.BackupTitle()) {
        SettingsRow(UiText.BackupExport(), onClick = {
            if (!vm.busy) save.launch("QsMusic-" + LocalDate.now() + ".zip")
        })
        SettingsDivider(withIcon = false)
        SettingsRow(UiText.BackupImport(), onClick = {
            if (!vm.busy) open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        })
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(UiText.BackupHint(), style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
        }
    }
    pending?.let { uri ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(UiText.BackupImport()) },
            text = { Text(UiText.BackupConfirm()) },
            confirmButton = {
                TextButton(onClick = { pending = null; vm.runTransfer(uri, true) }) {
                    Text(UiText.BackupImport(), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(UiText.Cancel()) } },
        )
    }
    if (vm.busy) AlertDialog(
        onDismissRequest = {},
        title = { Text(UiText.BackupTitle()) },
        text = { CircularProgressIndicator() },
        confirmButton = {},
    )
    vm.result?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.result = null },
            title = { Text(UiText.BackupTitle()) },
            text = { Text(message()) },
            confirmButton = { TextButton(onClick = { vm.result = null }) { Text(UiText.Done()) } },
        )
    }
}
