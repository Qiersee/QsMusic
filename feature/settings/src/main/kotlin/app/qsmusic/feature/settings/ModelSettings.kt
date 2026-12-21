package app.qsmusic.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.alignment.*
import app.qsmusic.core.designsystem.component.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class AlignmentSettingsViewModel @Inject constructor(
    val models: AlignmentModels, val engine: LyricAlignment,
) : ViewModel()

@Composable
fun ModelSettings(padding: PaddingValues, back: () -> Unit) {
    val vm = hiltViewModel<AlignmentSettingsViewModel>()
    val labels = stringArrayResource(app.qsmusic.core.data.R.array.alignment_labels)
    val context = LocalContext.current
    val status by vm.models.status.collectAsStateWithLifecycle()
    val kana by vm.engine.showKana.collectAsStateWithLifecycle()
    val automatic by vm.engine.automatic.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<AlignmentModel?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selected?.let { if (uri != null) vm.models.change(it, local = uri) }
        selected = null
    }
    val extra = stringArrayResource(app.qsmusic.core.data.R.array.lyric_extras)
    SettingsPage(labels[0], padding, back) {
        SettingsGroup(title = "sherpa-onnx · " + labels[18], footer = labels[9]) {
            SettingsSwitchRow(labels[8], automatic, vm.engine::setAutomatic)
        }
        AlignmentModel.entries.forEachIndexed { i, model ->
            val installed = model in status.installed
            val pending = model == status.pending
            val enabled = status.ready && status.pending == null
            SettingsGroup(title = if (i == 2) extra[0] else labels[i + 1], footer = when {
                status.failed == model -> labels[7]
                installed && i != 2 -> labels[20]
                else -> null
            }) {
                SettingsRow(model.code, subtitle = if (i == 2) extra[1] else labels[21 + i],
                    value = if (installed) labels[19] else "%.1f MB".format(model.bytes / 1_000_000.0))
                if (installed && model == AlignmentModel.Japanese) {
                    SettingsSwitchRow(extra[0], kana, vm.engine::setKana)
                }
                when {
                    pending -> SettingsRow(labels[23], subtitle = if (status.percent == 100) labels[6] else null,
                        value = if (status.percent >= 0) "${status.percent}%" else null,
                        showChevron = false, onClick = { vm.models.cancel() })
                    installed -> SettingsRow(labels[4], destructive = true,
                        onClick = if (enabled) ({ vm.models.change(model, remove = true) }) else null)
                    else -> {
                        SettingsRow(labels[3], showChevron = false,
                            onClick = if (enabled) ({ vm.models.change(model) }) else null)
                        SettingsRow(labels[5], value = if (i == 2) ".jar" else ".tar.bz2", onClick = if (enabled) ({
                            selected = model
                            picker.launch(arrayOf("*/*"))
                        }) else null)
                    }
                }
                SettingsRow(labels[25], subtitle = model.credit, onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse(model.source))) }
                })
            }
        }
    }
}
