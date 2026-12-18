package app.qsmusic.feature.settings

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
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
        if (data.getInt("revision") > data.getInt("seen")) {
            client.get("/tickets/$id/seen", JSONObject().put("revision", data.getInt("revision")))
        }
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
        SettingsPage(title, contentPadding, back) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Qs.colors.accent)
            if (vm.error != 0 && vm.page != Page.DETAIL) Text(stringResource(vm.error), color = Qs.colors.accent)
            when (vm.page) {
                Page.NEW -> {
                    SettingsGroup {
                        CategorySelector(categories, vm.category, !vm.busy) {
                            focus.clearFocus()
                            vm.category = it
                        }
                        SettingsDivider()
                        Box(Modifier.fillMaxWidth()) {
                            Editor(vm.draft, R.string.feedback_body, !vm.busy) { vm.draft = it }
                            if (vm.draft.isEmpty()) Flight(Modifier.align(Alignment.BottomEnd)
                                .padding(end = 22.dp, bottom = 34.dp).size(112.dp, 58.dp))
                        }
                        vm.photo?.second?.let { Picture(it) }
                        SettingsRow(stringResource(R.string.feedback_photo), icon = if (vm.photo == null) Icons.drawable.ic_plus else Icons.drawable.ic_close,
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
                                onCheckedChange = { enabled -> vm.work { vm.diagnostic = if (enabled) vm.client.diagnostics() else null } })
                            vm.diagnostic?.let {
                                Text(if (it.isBlank()) stringResource(R.string.feedback_none) else it,
                                    Modifier.padding(16.dp), color = Qs.colors.secondaryLabel, style = MaterialTheme.typography.bodySmall)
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
                    Button(onClick = { vm.page = Page.NEW; vm.error = 0 }, enabled = !vm.busy,
                        modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Qs.colors.accent)) {
                        Icon(painterResource(Icons.drawable.ic_plus), null, Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(R.string.feedback_new))
                    }
                    SettingsGroup {
                        SettingsRow(stringResource(R.string.feedback_refresh), onClick = { vm.refresh() })
                        if (vm.items.isEmpty() && !vm.busy && vm.error == 0) SettingsRow(stringResource(R.string.feedback_empty))
                        vm.items.forEach { t ->
                            SettingsDivider()
                            val id = t.getLong("id")
                            val status = states[t.getInt("status")]
                            TicketRow(t, categories[t.getInt("category")], status) { vm.work { vm.open(id) } }
                        }
                        if (vm.more) SettingsRow(UiText.More(), onClick = { vm.refresh(true) })
                    }
                    if (vm.client.registered) SettingsGroup {
                        SettingsRow(stringResource(R.string.feedback_erase), destructive = true,
                            onClick = { if (!vm.busy) deleting = true })
                    }
                }
                Page.DETAIL -> vm.ticket?.let { t ->
                    val id = t.getLong("id")
                    SettingsGroup {
                        SettingsRow("#$id · " + categories[t.getInt("category")], value = states[t.getInt("status")],
                            subtitle = listOf(t.optString("fixed"), t.optString("device")).filter { it.isNotBlank() }.joinToString(" · "))
                        SettingsDivider()
                        SettingsRow(stringResource(R.string.feedback_refresh), onClick = { vm.work { vm.open(id) } })
                    }
                    Bubble(t)
                    vm.picture?.let { Picture(it) }
                    val messages = t.getJSONArray("messages")
                    repeat(messages.length()) { Bubble(messages.getJSONObject(it)) }
                    SettingsGroup { Editor(vm.reply, R.string.feedback_reply, !vm.busy) { vm.reply = it } }
                    if (vm.error != 0) Text(stringResource(vm.error), color = Qs.colors.accent)
                    Submit(vm.reply.isNotBlank() && !vm.busy, vm::send)
                    SettingsGroup {
                        SettingsRow(UiText.Delete(), destructive = true, onClick = { if (!vm.busy) deleting = true })
                    }
                }
            }
            Spacer(Modifier.imePadding().height(24.dp))
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(if (vm.page == Page.LIST) stringResource(R.string.feedback_erase) else UiText.Delete()) },
        text = { Text(stringResource(R.string.feedback_confirm)) },
        dismissButton = { TextButton({ deleting = false }) { Text(UiText.Cancel()) } },
        confirmButton = { TextButton({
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
        }) { Text(UiText.Delete(), color = Qs.colors.accent) } })
}

@Composable
private fun Submit(enabled: Boolean, send: () -> Unit) {
    Button(onClick = send, enabled = enabled, modifier = Modifier.fillMaxWidth().height(50.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Qs.colors.accent)) {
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
    TextField(text, { if (it.length <= 3000) change(it) }, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        minLines = if (hint == R.string.feedback_body) 5 else 3, maxLines = 9, placeholder = { Text(stringResource(hint), color = Qs.colors.label.copy(alpha = .62f)) },
        supportingText = { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Text(text.length.toString() + " / 3000") } },
        colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, cursorColor = Qs.colors.accent,
            focusedTextColor = Qs.colors.label, unfocusedTextColor = Qs.colors.label, focusedContainerColor = groupCardColor, unfocusedContainerColor = groupCardColor))
}

@Composable
private fun Bubble(data: JSONObject) {
    val admin = data.optInt("admin") == 1
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (admin) Alignment.Start else Alignment.End) {
        val author = stringResource(if (admin) R.string.feedback_developer else R.string.feedback_you)
        Text(author + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(data.getLong("created"))),
            style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
        Text(data.getString("body"), Modifier.widthIn(max = 340.dp).padding(top = 6.dp)
            .background(if (admin) groupCardColor else Qs.colors.accent.copy(alpha = .12f), RoundedCornerShape(18.dp))
            .padding(14.dp), color = Qs.colors.label)
    }
}

@Composable
private fun CategorySelector(labels: List<String>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    val anchor = rememberMorphAnchor()
    val focus = LocalFocusManager.current
    val label = labels[selected]
    val chip: @Composable () -> Unit = {
        Row(Modifier.background(Qs.colors.accent.copy(alpha = .10f), RoundedCornerShape(24.dp))
            .padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f, fill = false), color = Qs.colors.accent,
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.width(6.dp))
            Icon(painterResource(Icons.drawable.ic_chevron_down), null, Modifier.size(14.dp), tint = Qs.colors.accent)
        }
    }
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) {
        focus.clearFocus()
        anchor.open(labels.mapIndexed { i, text ->
            MorphMenuItem(text, checked = i == selected) { select(i) }
        }, width = 242.dp, keyContent = chip)
    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.feedback_type), Modifier.weight(1f), fontSize = 15.sp, color = Qs.colors.label)
        Box(anchor.modifier.widthIn(max = 176.dp)) { chip() }
    }
}

@Composable
private fun TicketRow(ticket: JSONObject, category: String, status: String, open: () -> Unit) {
    val unread = ticket.getInt("unread") != 0
    val date = DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ticket.getLong("updated")))
    Column(Modifier.fillMaxWidth().clickable(onClick = open).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("#" + ticket.getLong("id") + "  ·  " + category, Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = Qs.colors.secondaryLabel)
            Text(date, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel)
        }
        Text(ticket.getString("summary"), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Qs.colors.label)
        Text(if (unread) "● " + stringResource(R.string.feedback_unread) + " · " + status else status,
            style = MaterialTheme.typography.labelMedium, color = if (unread) Qs.colors.accent else Qs.colors.secondaryLabel)
    }
}

@Composable
private fun Flight(modifier: Modifier) {
    val accent = Qs.colors.accent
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
