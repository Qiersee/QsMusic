package app.qsmusic.feature.settings

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.lx.*
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.*

@Composable
internal fun LxPriority() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val labels = stringArrayResource(R.array.lx_labels)
    LaunchedEffect(context) { withContext(Dispatchers.IO) { LxSources.init(context) } }
    val items by LxSources.entries.collectAsStateWithLifecycle()
    val enabled = items.filter { it.active && it.enabled.isNotEmpty() }
    if (enabled.isNotEmpty()) SettingsGroup(title = labels[0], footer = labels[9]) {
        SettingsReorderList(enabled, { it.name }, { order ->
            scope.launch {
                try { LxSources.reorder(order.map { it.id }) }
                catch (e: Exception) {
                    ensureActive()
                    app.qsmusic.core.model.PhoneNotices.show(labels[7], app.qsmusic.core.model.PhoneNotices.Kind.Error)
                }
            }
        })
    }
}

@Composable
fun lxPlatformTitle(): String = stringArrayResource(R.array.lx_labels)[0]

@Composable
fun LxSettings(padding: PaddingValues, back: () -> Unit) {
    val labels = stringArrayResource(R.array.lx_labels)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by LxSources.entries.collectAsStateWithLifecycle()
    var available by remember { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var importing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var tier by remember { mutableStateOf("") }
    var failure by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) { file = it; url = ""; failure = null }
    }
    LaunchedEffect(context) {
        available = withContext(Dispatchers.IO) {
            LxSources.init(context)
            LxSources.supported()
        }
    }
    fun change(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        scope.launch {
            try { action() }
            catch (e: LxImportError) {
                failure = labels[15 + e.stage.ordinal] + (e.diagnostic?.let { " · $it" } ?: "")
            }
            catch (e: Exception) {
                ensureActive()
                app.qsmusic.core.model.PhoneNotices.show(labels[7], app.qsmusic.core.model.PhoneNotices.Kind.Error)
            } finally { busy = false }
        }
    }
    SettingsPage(labels[0], padding, back, actions = { backdrop ->
        if (available == true) GlassPillButton(backdrop, labels[10], {
            if (!busy) {
                name = ""; file = null; url = ""; failure = null; importing = true
            }
        })
    }) {
        if (available == false) SettingsGroup { SettingsRow(labels[8]) }
        if (busy || available == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (available == true && items.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 80.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text(labels[14], color = Qs.colors.secondaryLabel)
            }
        }
        items.forEach { entry ->
            key(entry.id) {
                SettingsGroup(title = entry.source?.label) {
                    SettingsSwitchRow(entry.name, entry.active && entry.enabled.isNotEmpty(),
                        { on -> change { LxSources.configure(entry.id, active = on) } },
                        subtitle = listOfNotNull(entry.note.takeIf { it.isNotBlank() }, entry.preferredTier ?: entry.tiers.joinToString(" · ")).joinToString(" · "))
                    SettingsDivider(withIcon = false)
                    SettingsRow(labels[12], value = entry.version.take(24), onClick = {
                        name = entry.name; note = entry.note; tier = entry.preferredTier.orEmpty()
                        editing = entry.id; removing = false
                    })
                }
            }
        }
    }
    if (importing) QsGlasmioSheet(labels[10], { if (!busy) importing = false }, grouped = true) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsGroup {
                SettingsRow(labels[1], value = if (file == null) ".js" else "✓", onClick = {
                    if (!busy) picker.launch(arrayOf("*/*"))
                })
                SettingsDivider(withIcon = false)
                LxField(labels[2], url, !busy, link = true) { url = it; file = null; failure = null }
                SettingsDivider(withIcon = false)
                LxField(labels[11], name, !busy) { name = it.take(64) }
            }
            Text(labels[3], style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
            failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LxAction(labels[4], !busy && (file != null || LxSources.isImportLink(url))) {
            focus.clearFocus()
            change {
                LxSources.install(context, file, url, name)
                importing = false
            }
        }
    }
    items.find { it.id == editing }?.let { entry ->
        QsGlasmioSheet(labels[12], { if (!busy) editing = null }, grouped = true) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsGroup(title = entry.source?.label) {
                    LxField(labels[11], name, !busy) { name = it.take(64) }
                    SettingsDivider(withIcon = false)
                    LxField(labels[20], note, !busy) { note = it.take(100) }
                }
                SettingsGroup(title = UiText.DefaultQuality()) {
                    (listOf("") + entry.tiers).distinct().forEachIndexed { i, option ->
                        if (i > 0) SettingsDivider(withIcon = false)
                        SettingsChoiceRow(option.ifEmpty { UiText.Automatic() }, tier == option, { tier = option })
                    }
                }
                SettingsGroup {
                    if (items.first() != entry) SettingsRow(labels[5], showChevron = false,
                        onClick = { change { LxSources.edit(entry.id) } })
                    if (items.first() != entry) SettingsDivider(withIcon = false)
                    SettingsRow(if (removing) labels[13] else labels[6], destructive = true, onClick = {
                        if (!removing) removing = true else change {
                            LxSources.edit(entry.id, remove = true)
                            editing = null
                        }
                    })
                }
            }
            LxAction(UiText.Save(), !busy && name.isNotBlank()) {
                change {
                    LxSources.configure(entry.id, name = name, note = note, tier = tier)
                    editing = null
                }
            }
        }
    }
}

@Composable
private fun LxField(title: String, value: String, enabled: Boolean, link: Boolean = false, update: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = Qs.colors.secondaryLabel, style = MaterialTheme.typography.bodySmall)
        androidx.compose.foundation.text.BasicTextField(
            value, update, Modifier.fillMaxWidth().padding(top = 5.dp), enabled = enabled, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, color = Qs.colors.label),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Qs.colors.action),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = if (link) androidx.compose.ui.text.input.KeyboardType.Uri else androidx.compose.ui.text.input.KeyboardType.Text,
                imeAction = if (link) androidx.compose.ui.text.input.ImeAction.Next else androidx.compose.ui.text.input.ImeAction.Done,
                autoCorrectEnabled = false,
            ),
            decorationBox = { field ->
                Box {
                    if (value.isEmpty() && link) Text("https://…/source.js", color = Qs.colors.secondaryLabel)
                    field()
                }
            },
        )
    }
}

@Composable
private fun LxAction(text: String, enabled: Boolean, action: () -> Unit) {
    Text(text, color = Qs.colors.onAction,
        style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Qs.colors.action.copy(alpha = if (enabled) 1f else .38f))
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = action)
            .padding(vertical = 14.dp))
}
