package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R as Icons
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.qsmusic.core.data.feedback.FeedbackClient
import app.qsmusic.core.data.feedback.FeedbackError
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.LocalUiWindow
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.UUID

private enum class Page { LIST, NEW, DETAIL }

private class Inbox(val client: FeedbackClient) : ViewModel() {
    var page by mutableStateOf(if (client.registered) Page.LIST else Page.NEW)
    var busy by mutableStateOf(false)
    var error by mutableIntStateOf(0)
    var items by mutableStateOf(emptyList<JSONObject>())
    var more by mutableStateOf(false)
    var ticket by mutableStateOf<JSONObject?>(null)
    var picture by mutableStateOf<Bitmap?>(null)
    var draft by mutableStateOf("")
    var reply by mutableStateOf("")
    var category by mutableIntStateOf(0)
    var device by mutableStateOf(false)
    var diagnostic by mutableStateOf<String?>(null)
    var photo by mutableStateOf<Pair<String, Bitmap?>?>(null)
    val deviceText = client.device
    private var nonce = UUID.randomUUID().toString()
    private var pending: String? = null

    init { if (page == Page.LIST) refresh() }

    fun work(block: suspend () -> Unit) {
        if (busy) return
        error = 0
        busy = true
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error = if ((e as? FeedbackError)?.code in listOf(409, 429)) R.string.feedback_limit else R.string.feedback_error
            } finally { busy = false }
        }
    }

    fun refresh(append: Boolean = false) = work {
        page = Page.LIST
        picture = null
        ticket = null
        if (!client.registered) {
            items = emptyList()
            more = false
            return@work
        }
        val path = if (append) "/tickets?before=" + items.last().getLong("id") else "/tickets"
        val data = client.get(path)
        val rows = data.getJSONArray("items")
        items = (if (append) items else emptyList()) + List(rows.length()) { rows.getJSONObject(it) }
        more = data.getBoolean("more")
    }

    suspend fun open(id: Long) {
        val data = client.get("/tickets/$id")
        if (ticket?.optLong("id") != id) reply = ""
        ticket = data
        page = Page.DETAIL
        picture = null
        client.markRead(data)
        if (data.optBoolean("photo")) picture = client.picture(id)
    }

    fun clearDraft() {
        photo = null
        diagnostic = null
        device = false
        draft = ""
        reply = ""
        category = 0
        pending = null
    }

    fun send() = work {
        val new = page == Page.NEW
        val path = if (new) "/tickets" else "/tickets/" + ticket!!.getLong("id") + "/reply"
        val data = JSONObject().put("body", if (new) draft else reply)
        if (new) {
            data.put("category", category).put("device", if (device) deviceText else "")
                .put("diagnostic", diagnostic.orEmpty()).put("photo", photo?.first)
        }
        val payload = path + data.toString()
        if (payload != pending) nonce = UUID.randomUUID().toString()
        pending = payload
        val result = client.get(path, data.put("nonce", nonce))
        pending = null
        if (new) {
            clearDraft()
            page = Page.LIST
            open(result.getLong("id"))
        } else {
            reply = ""
            open(ticket!!.getLong("id"))
        }
    }
}

@Composable
internal fun FeedbackRow(onClick: () -> Unit) {
    val context = LocalContext.current
    var unread by remember { mutableIntStateOf(0) }
    LaunchedEffect(context) {
        val client = FeedbackClient(context)
        if (client.registered) unread = runCatching { client.get("/unread").getInt("count") }.getOrDefault(0)
    }
    SettingsRow(stringResource(R.string.feedback_title), icon = R.drawable.ic_feedback,
        value = if (unread > 0) stringResource(R.string.feedback_unread) + " · " + unread else null,
        onClick = onClick)
}

@Composable
fun FeedbackScreen(contentPadding: PaddingValues, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext
    val vm = viewModel { Inbox(FeedbackClient(app)) }
    val window = LocalUiWindow.current
    val categories = stringResource(R.string.feedback_categories).split('/')
    val states = stringResource(R.string.feedback_states).split('/')
    var deleting by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.work { vm.photo = vm.client.compress(uri) }
    }
    val back: () -> Unit = {
        if (!vm.busy && vm.page != Page.LIST && vm.client.registered) vm.refresh() else onBack()
    }
    BackHandler(onBack = back)
    val title = stringResource(if (vm.page == Page.LIST) R.string.feedback_mine else R.string.feedback_title)
    key(vm.page) {
        SettingsPage(title, contentPadding, back, actions = { backdrop ->
            if (vm.page != Page.NEW) {
                GlassIconButton(backdrop, R.drawable.ic_feedback_refresh, stringResource(R.string.feedback_refresh),
                    onClick = {
                        val id = vm.ticket?.optLong("id")
                        if (vm.page == Page.DETAIL && id != null) vm.work { vm.open(id) }
                        else vm.refresh()
                    }, enabled = !vm.busy)
            }
        }) {
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Qs.colors.action)
                if (vm.error != 0 && vm.page != Page.DETAIL) Text(stringResource(vm.error), color = Qs.colors.danger)
                when (vm.page) {
                    Page.NEW -> {
                        SettingsGroup {
                            CategorySelector(categories, vm.category, !vm.busy) {
                                focus.clearFocus()
                                vm.category = it
                            }
                            SettingsDivider()
                            Editor(vm.draft, R.string.feedback_body, !vm.busy) { vm.draft = it }
                            SettingsDivider()
                            vm.photo?.second?.let { Picture(it) }
                            SettingsRow(stringResource(R.string.feedback_photo), icon = if (vm.photo == null) R.drawable.ic_feedback_photo else Icons.drawable.ic_close,
                                value = if (vm.photo != null) UiText.Remove() else null, showChevron = false,
                                onClick = {
                                    if (!vm.busy) {
                                        focus.clearFocus()
                                        if (vm.photo == null) picker.launch("image/*") else vm.photo = null
                                    }
                                })
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SettingsGroup {
                                SettingsSwitchRow(stringResource(R.string.feedback_device), vm.device, icon = Icons.drawable.ic_info,
                                    onCheckedChange = { if (!vm.busy) vm.device = it }, subtitle = if (vm.device) vm.deviceText else null)
                                SettingsDivider()
                                SettingsSwitchRow(stringResource(R.string.feedback_logs), vm.diagnostic != null, icon = Icons.drawable.ic_list,
                                    onCheckedChange = { enabled -> vm.work { vm.diagnostic = if (enabled) vm.client.diagnostics(window) else null } })
                                vm.diagnostic?.let {
                                    Text(if (it.isBlank()) stringResource(R.string.feedback_none) else it,
                                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp).heightIn(max = 180.dp)
                                            .verticalScroll(rememberScrollState()), color = Qs.colors.label.copy(alpha = .65f), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Text(stringResource(R.string.feedback_privacy), Modifier.padding(horizontal = 14.dp),
                                color = Qs.colors.label.copy(alpha = .68f), style = MaterialTheme.typography.bodySmall)
                        }
                        Submit(vm.draft.isNotBlank() && !vm.busy, vm::send)
                        if (vm.client.registered) SettingsGroup {
                            SettingsRow(stringResource(R.string.feedback_mine), onClick = { vm.refresh() })
                        }
                    }
                    Page.LIST -> {
                        SettingsGroup {
                            Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) {
                                vm.page = Page.NEW
                                vm.error = 0
                            }.padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).background(Qs.colors.action, RoundedCornerShape(50)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(painterResource(Icons.drawable.ic_plus), null, Modifier.size(21.dp),
                                        tint = Qs.colors.onAction)
                                }
                                Text(stringResource(R.string.feedback_new), Modifier.weight(1f).padding(horizontal = 12.dp),
                                    color = Qs.colors.label, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                Flight(Modifier.size(82.dp, 44.dp))
                            }
                        }
                        if (vm.items.isEmpty() && !vm.busy && vm.error == 0) {
                            Text(stringResource(R.string.feedback_empty), Modifier.align(Alignment.CenterHorizontally)
                                .padding(vertical = 48.dp), color = Qs.colors.label.copy(alpha = .65f))
                        }
                        if (vm.items.isNotEmpty() || vm.more) SettingsGroup {
                            vm.items.forEachIndexed { index, t ->
                                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp),
                                    color = Qs.colors.label.copy(alpha = .10f))
                                val id = t.getLong("id")
                                key(id) {
                                    TicketRow(t, categories[t.getInt("category")], states[t.getInt("status")]) {
                                        vm.work { vm.open(id) }
                                    }
                                }
                            }
                            if (vm.more) SettingsRow(UiText.More(), onClick = { vm.refresh(true) })
                        }
                        if (vm.client.registered) DeleteAction(stringResource(R.string.feedback_erase), !vm.busy) { deleting = true }
                    }
                    Page.DETAIL -> vm.ticket?.let { t ->
                        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TicketHeading(t, categories[t.getInt("category")], states[t.getInt("status")])
                            val info = listOf(t.optString("fixed"), t.optString("device")).filter { it.isNotBlank() }
                            if (info.isNotEmpty()) Text(info.joinToString(" · "), color = Qs.colors.label.copy(alpha = .65f),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Bubble(t)
                        vm.picture?.let { Picture(it) }
                        val messages = t.getJSONArray("messages")
                        repeat(messages.length()) { Bubble(messages.getJSONObject(it)) }
                        SettingsGroup {
                            Editor(vm.reply, R.string.feedback_reply, !vm.busy) { vm.reply = it }
                            if (vm.error != 0) Text(stringResource(vm.error), Modifier.padding(horizontal = 16.dp), color = Qs.colors.danger)
                            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Counter(vm.reply)
                                Spacer(Modifier.weight(1f))
                                Submit(vm.reply.isNotBlank() && !vm.busy, vm::send, Modifier)
                            }
                        }
                        DeleteAction(UiText.Delete(), !vm.busy) { deleting = true }
                    }
                }
                Spacer(Modifier.imePadding().height(24.dp))
            }
        }
    }
    if (deleting) {
        QsConfirmSheet(
            title = if (vm.page == Page.LIST) stringResource(R.string.feedback_erase) else UiText.Delete(),
            message = stringResource(R.string.feedback_confirm),
            confirmLabel = UiText.Delete(),
            destructive = true,
            onConfirm = {
                deleting = false
                vm.work {
                    val all = vm.page == Page.LIST
                    val id = vm.ticket?.optLong("id")
                    vm.client.delete(if (all) "/account" else "/tickets/$id")
                    if (all) { vm.clearDraft(); vm.more = false }
                    vm.items = vm.items.filter { !all && it.getLong("id") != id }
                    vm.ticket = null
                    vm.picture = null
                    vm.page = if (all) Page.NEW else Page.LIST
                }
            },
            onDismissRequest = { deleting = false },
        )
    }
}

@Composable
private fun ColumnScope.DeleteAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick, enabled = enabled, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = Qs.colors.label.copy(alpha = .65f))) {
        Icon(painterResource(Icons.drawable.ic_trash), null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Submit(enabled: Boolean, send: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    Button(onClick = send, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Qs.colors.action, contentColor = Qs.colors.onAction)) {
        Icon(painterResource(Icons.drawable.ic_arrow_up), null, Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(stringResource(R.string.feedback_send), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Picture(bitmap: Bitmap) {
    Image(bitmap.asImageBitmap(), stringResource(R.string.feedback_photo), Modifier.fillMaxWidth().padding(12.dp).heightIn(max = 238.dp).clip(RoundedCornerShape(14.dp)))
}

@Composable
private fun Editor(text: String, hint: Int, enabled: Boolean, change: (String) -> Unit) {
    val creating = hint == R.string.feedback_body
    TextField(text, { if (it.length <= 3000) change(it) }, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
        textStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
        minLines = if (creating) 5 else 2, maxLines = 9,
        placeholder = { Text(stringResource(hint), color = Qs.colors.label.copy(alpha = .65f)) },
        colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, cursorColor = Qs.colors.action,
            focusedTextColor = Qs.colors.label, unfocusedTextColor = Qs.colors.label, focusedContainerColor = groupCardColor, unfocusedContainerColor = groupCardColor))
    if (creating) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom) {
        if (text.isEmpty()) Flight(Modifier.size(80.dp, 42.dp))
        Spacer(Modifier.weight(1f))
        Counter(text)
    }
}

@Composable
private fun Counter(text: String) {
    Text("${text.length} / 3000", style = MaterialTheme.typography.bodySmall,
        color = if (text.length >= 2900) Qs.colors.danger else Qs.colors.label.copy(alpha = .65f))
}

@Composable
private fun Bubble(data: JSONObject) {
    val admin = data.optInt("admin") == 1
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (admin) Alignment.Start else Alignment.End) {
        val author = stringResource(if (admin) R.string.feedback_developer else R.string.feedback_you)
        Text(author + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(data.getLong("created"))),
            style = MaterialTheme.typography.bodySmall, color = Qs.colors.label.copy(alpha = .65f))
        Text(data.getString("body"), Modifier.padding(start = if (admin) 0.dp else 32.dp, end = if (admin) 32.dp else 0.dp, top = 5.dp).widthIn(max = 460.dp)
            .background(if (admin) groupCardColor else Qs.colors.selectedSurface, RoundedCornerShape(
                topStart = if (admin) 5.dp else 19.dp, topEnd = if (admin) 19.dp else 5.dp,
                bottomStart = 19.dp, bottomEnd = 19.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp), color = Qs.colors.label,
            style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp)
    }
}

@Composable
private fun CategorySelector(labels: List<String>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    val anchor = rememberMorphAnchor()
    val focus = LocalFocusManager.current
    val label = labels[selected]
    val chip: @Composable () -> Unit = {
        Row(Modifier.background(Qs.colors.selectedSurface, RoundedCornerShape(24.dp))
            .padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f, fill = false), color = Qs.colors.onSelected,
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            Icon(painterResource(Icons.drawable.ic_chevron_down), null, Modifier.size(14.dp), tint = Qs.colors.onSelected)
        }
    }
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) {
        focus.clearFocus()
        anchor.open(labels.mapIndexed { i, text ->
            MorphMenuItem(
                label = text,
                checked = i == selected,
                role = app.qsmusic.core.designsystem.component.MenuItemRole.Radio,
            ) { select(i) }
        }, width = 242.dp, keyContent = chip)
    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.feedback_type), Modifier.weight(1f), fontSize = 15.sp, color = Qs.colors.label)
        Box(anchor.modifier.widthIn(max = 176.dp)) { chip() }
    }
}

@Composable
private fun TicketRow(ticket: JSONObject, category: String, status: String, open: () -> Unit) {
    val unread = ticket.getInt("unread") != 0
    val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ticket.getLong("updated")))
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        TicketHeading(ticket, category, status)
        Text(ticket.getString("summary").trim(), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            fontSize = 16.sp, lineHeight = 23.sp, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
            color = Qs.colors.label)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(date, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Qs.colors.label.copy(alpha = .65f))
            if (unread) Text("●  " + stringResource(R.string.feedback_unread),
                color = Qs.colors.action, style = MaterialTheme.typography.labelMedium)
            Icon(painterResource(Icons.drawable.ic_chevron_right), null,
                Modifier.padding(start = 8.dp).size(13.dp), tint = Qs.colors.label.copy(alpha = .65f))
        }
    }
}

@Composable
private fun TicketHeading(ticket: JSONObject, category: String, status: String) {
    val state = ticket.getInt("status")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(category + "  #" + ticket.getLong("id"), Modifier.weight(1f).padding(end = 10.dp),
            color = Qs.colors.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(Modifier.widthIn(max = 154.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state == 4) Icon(painterResource(Icons.drawable.ic_check), null,
                Modifier.padding(end = 4.dp).size(14.dp), tint = Qs.colors.label.copy(alpha = .65f))
            Text(status, style = MaterialTheme.typography.labelMedium,
                color = if (state == 2) Qs.colors.action else Qs.colors.label.copy(alpha = .65f))
        }
    }
}

@Composable
private fun Flight(modifier: Modifier) {
    val accent = Qs.colors.action
    val muted = Qs.colors.label.copy(alpha = .32f)
    Canvas(modifier) {
        scale(size.width / 112f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            val trail = Path().apply {
                moveTo(2f, 48f)
                cubicTo(30f, 49f, 43f, 17f, 29f, 20f)
                cubicTo(9f, 25f, 42f, 62f, 71f, 31f)
            }
            drawPath(trail, muted, style = Stroke(1.5f, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.4f, 5f))))
            val plane = Path().apply {
                moveTo(64f, 19f)
                lineTo(108f, 3f)
                lineTo(94f, 43f)
                lineTo(80f, 28f)
                close()
            }
            drawPath(plane, accent.copy(alpha = .10f))
            plane.moveTo(80f, 28f)
            plane.lineTo(108f, 3f)
            plane.moveTo(80f, 28f)
            plane.lineTo(79f, 39f)
            plane.lineTo(86f, 35f)
            drawPath(plane, accent.copy(alpha = .73f), style = Stroke(1.7f,
                join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}
