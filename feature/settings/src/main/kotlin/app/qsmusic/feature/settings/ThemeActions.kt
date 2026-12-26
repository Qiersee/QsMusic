package app.qsmusic.feature.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.core.content.FileProvider
import app.qsmusic.core.data.settings.ThemeFile
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.model.Personalization
import app.qsmusic.core.model.UiText
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun ThemeActions(theme: Personalization, viewModel: SettingsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val labels = stringArrayResource(R.array.listening_options)
    fun execute(action: suspend () -> Unit) {
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { app.qsmusic.core.model.PhoneNotices.show(UiText.ActionFailed(), app.qsmusic.core.model.PhoneNotices.Kind.Error) }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) execute {
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                    it.write(ThemeFile.encode(theme))
                }
            }
            app.qsmusic.core.model.PhoneNotices.show(UiText.Done(), app.qsmusic.core.model.PhoneNotices.Kind.Done)
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) execute {
            val imported = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { input ->
                    val buffer = CharArray(2048)
                    val raw = StringBuilder()
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(raw.length + count <= 65536)
                        raw.append(buffer, 0, count)
                    }
                    ThemeFile.decode(raw.toString())
                }
            }
            viewModel.customize { imported }
        }
    }
    SettingsGroup {
        SettingsRow(labels[4], onClick = { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        SettingsDivider(false)
        SettingsRow(labels[3], onClick = { save.launch("QsMusic.theme.json") })
        SettingsDivider(false)
        SettingsRow(labels[5], onClick = {
            execute {
                val file = withContext(Dispatchers.IO) {
                    File(context.cacheDir, "shared_music/QsMusic.theme.json").apply {
                        parentFile?.mkdirs()
                        writeText(ThemeFile.encode(theme))
                    }
                }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/json")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            }
        })
    }
}
