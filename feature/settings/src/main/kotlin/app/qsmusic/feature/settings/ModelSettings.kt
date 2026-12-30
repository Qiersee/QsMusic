package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.alignment.*
import app.qsmusic.core.data.vocal.VocalSeparationManager
import app.qsmusic.core.designsystem.component.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AlignmentSettingsViewModel @Inject constructor(
    val models: AlignmentModels,
    val engine: LyricAlignment,
    val vocal: VocalSeparationManager,
) : ViewModel()

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun ModelSettings(padding: PaddingValues, back: () -> Unit, openMemories: () -> Unit) {
    val vm = hiltViewModel<AlignmentSettingsViewModel>()
    val labels = stringArrayResource(app.qsmusic.core.data.R.array.alignment_labels)
    val context = LocalContext.current
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val status by vm.models.status.collectAsStateWithLifecycle()
    val kana by vm.engine.showKana.collectAsStateWithLifecycle()
    val automatic by vm.engine.automatic.collectAsStateWithLifecycle()
    val keep by vm.engine.rememberTimings.collectAsStateWithLifecycle()
    val network by vm.engine.temporaryNetwork.collectAsStateWithLifecycle()
    val preferUltra by vm.vocal.preferUltra.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<AlignmentModel?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        selected?.let { if (uri != null) vm.models.change(it, local = uri) }
        selected = null
    }
    val extra = stringArrayResource(app.qsmusic.core.data.R.array.lyric_extras)
    val runtimeLabels = stringArrayResource(app.qsmusic.core.data.R.array.engine_labels)

    SettingsPage(labels[0], padding, back) {
        SettingsGroup(title = UiText.WordLyrics(), footer = stringResource(app.qsmusic.core.data.R.string.align_temporary_hint)) {
            SettingAnchor("generate") {
                SettingsSwitchRow(labels[8], automatic, vm.engine::setAutomatic)
            }
            SettingsDivider(false)
            SettingAnchor("temporaryWifi") {
                SettingsSwitchRow(stringResource(app.qsmusic.core.data.R.string.align_wifi), network.wifi, {
                    vm.engine.setTemporaryNetwork(network.copy(wifi = it))
                })
            }
            SettingsDivider(false)
            SettingAnchor("metered") {
                SettingsSwitchRow(stringResource(app.qsmusic.core.data.R.string.align_metered), network.metered, {
                    vm.engine.setTemporaryNetwork(network.copy(metered = it))
                })
            }
        }

        SettingsGroup(footer = stringResource(R.string.lyric_hint)) {
            SettingAnchor("remember") {
                SettingsSwitchRow(stringResource(R.string.lyric_remember), keep, vm.engine::setRememberTimings)
            }
            SettingsDivider(false)
            SettingAnchor("memories") {
                SettingsRow(stringResource(R.string.lyric_memories), onClick = openMemories)
            }
        }

        val activeModels = AlignmentModel.entries.filter { !it.legacy }
        activeModels.forEach { model ->
            val isExecuTorch = model == AlignmentModel.ExecuTorch
            val (title, description, extension) = when (model) {
                AlignmentModel.ExecuTorch -> Triple(
                    UiText.DeviceEngine(),
                    UiText.DeviceEngineHint(),
                    ".zip",
                )
                AlignmentModel.NeriLyricAlign -> Triple(
                    UiText.AlignModel(),
                    UiText.AlignModelHint(),
                    ".zip",
                )
                AlignmentModel.NvsStandard -> Triple(
                    UiText.ModelStandard(),
                    UiText.StandardHint(),
                    ".pte",
                )
                AlignmentModel.NvsUltra -> Triple(
                    UiText.ModelUltra(),
                    UiText.UltraHint(),
                    ".pte",
                )
                AlignmentModel.Japanese -> Triple(extra[0], extra[1], ".jar")
                else -> Triple(model.code, "", "")
            }
            val installed = model in status.installed
            val pending = model == status.pending
            val supported = !isExecuTorch || status.executorchSupported
            val enabled = status.ready && status.pending == null && supported
            SettingsGroup(
                title = title,
                footer = when {
                    isExecuTorch && !status.executorchSupported -> runtimeLabels[4]
                    status.failed == model -> if (status.incompatible) runtimeLabels[2] else labels[7]
                    else -> null
                },
            ) {
                SettingsRow(
                    model.code,
                    subtitle = description,
                    value = if (installed) labels[19] else UiText.MegabytesShort("%.1f".format(locale, model.bytes / 1_000_000.0)),
                )
                if (installed && model == AlignmentModel.Japanese) {
                    SettingsDivider(false)
                    SettingsSwitchRow(extra[0], kana, vm.engine::setKana)
                }
                if (installed && model == AlignmentModel.NvsUltra && AlignmentModel.NvsStandard in status.installed) {
                    SettingsDivider(false)
                    SettingsSwitchRow(
                        UiText.PreferUltra(),
                        preferUltra,
                        vm.vocal::setPreferUltra,
                    )
                }
                SettingsDivider(false)
                when {
                    pending -> SettingsRow(
                        labels[23],
                        subtitle = if (status.percent == 100) labels[6] else null,
                        value = if (status.percent >= 0) "${status.percent}%" else null,
                        showChevron = false,
                        onClick = { vm.models.cancel() },
                    )
                    installed -> SettingsRow(
                        labels[4],
                        destructive = true,
                        onClick = if (enabled) ({ vm.models.change(model, remove = true) }) else null,
                    )
                    else -> {
                        SettingsRow(
                            labels[3],
                            showChevron = false,
                            onClick = if (enabled) ({ vm.models.change(model) }) else null,
                        )
                        SettingsDivider(false)
                        SettingsRow(
                            labels[5],
                            value = extension,
                            onClick = if (enabled) ({
                                selected = model
                                picker.launch(arrayOf("*/*"))
                            }) else null,
                        )
                    }
                }
                SettingsDivider(false)
                SettingsRow(
                    labels[25],
                    subtitle = model.credit,
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(model.source)))
                        }
                    },
                )
            }
        }

        val installedLegacy = AlignmentModel.entries.filter { it.legacy && it in status.installed }
        if (installedLegacy.isNotEmpty()) {
            SettingsGroup(title = UiText.LegacyModels()) {
                installedLegacy.forEachIndexed { idx, model ->
                    if (idx > 0) SettingsDivider(false)
                    val name = when (model) {
                        AlignmentModel.Runtime -> UiText.LegacyEngine()
                        AlignmentModel.Mandarin -> UiText.LegacyMandarin()
                        AlignmentModel.English -> UiText.LegacyEnglish()
                        AlignmentModel.VocalRuntime -> UiText.LegacyVocal()
                        AlignmentModel.VocalSeparator -> UiText.LegacyMdx()
                        else -> model.code
                    }
                    val pending = model == status.pending
                    val enabled = status.ready && status.pending == null
                    SettingsRow(
                        title = name,
                        subtitle = model.code + " · " + UiText.MegabytesShort("%.1f".format(locale, model.bytes / 1_000_000.0)),
                        value = if (pending) "..." else labels[4],
                        destructive = true,
                        showChevron = false,
                        onClick = if (enabled) ({ vm.models.change(model, remove = true) }) else null,
                    )
                }
            }
        }
    }
}
