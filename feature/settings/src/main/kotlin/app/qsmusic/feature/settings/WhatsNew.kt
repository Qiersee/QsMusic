package app.qsmusic.feature.settings

import android.content.Context
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.platform.LocalView
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import app.qsmusic.core.designsystem.component.QsGlasmioSheet
import app.qsmusic.core.designsystem.component.LocalSheetClose
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class HighlightTarget { Models, Playback, Library, Accounts, Changelog }

private val highlights = listOf(
    Sketch.Voice to HighlightTarget.Models,
    Sketch.Effects to null,
    Sketch.Model to HighlightTarget.Models,
    Sketch.Lyrics to null,
    Sketch.Notice to null,
    Sketch.Search to null,
    Sketch.Library to HighlightTarget.Library,
    Sketch.Loudness to HighlightTarget.Playback,
    Sketch.Network to null,
    Sketch.Touch to null,
    Sketch.UiPolish to null,
    Sketch.Radio to HighlightTarget.Accounts,
    Sketch.Retry to null,
    Sketch.Notes to HighlightTarget.Changelog,
)

@Composable
internal fun HighlightPreference(focus: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("release_highlights", Context.MODE_PRIVATE) }
    var enabled by remember { mutableStateOf(!prefs.getBoolean("disabled", false)) }
    val requester = remember { BringIntoViewRequester() }
    val viewport = LocalView.current
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(focus) {
        if (focus && !focused) {
            delay(300)
            // Account for the floating navigation and mini player above the bottom inset.
            requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, 1f, viewport.height * .48f))
            focused = true
        }
    }
    SettingsSwitchRow(stringArrayResource(R.array.release_highlights)[0], enabled, {
        enabled = it
        prefs.edit().putBoolean("disabled", !it).apply()
    }, modifier = Modifier.bringIntoViewRequester(requester))
}

@Composable
fun rememberPendingHighlights(ready: Boolean): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    var checked by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(ready, checked) {
        if (!ready || checked) return@LaunchedEffect
        val version = withContext(Dispatchers.IO) {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val prefs = context.getSharedPreferences("release_highlights", Context.MODE_PRIVATE)
            val seen = prefs.getLong("seen", 0L)
            if (info.firstInstallTime == info.lastUpdateTime || prefs.getBoolean("disabled", false)) {
                if (info.longVersionCode > seen) prefs.edit().putLong("seen", info.longVersionCode).apply()
                0L
            } else if (info.longVersionCode > seen) info.longVersionCode else 0L
        }
        if (version > 0L) delay(480)
        pending = version
        checked = true
    }
    if (pending == 0L) return null
    return {
        context.getSharedPreferences("release_highlights", Context.MODE_PRIVATE).edit()
            .putLong("seen", pending).apply()
        pending = 0
    }
}

@Composable
fun WhatsNewDialog(onClose: (HighlightTarget?) -> Unit) {
    val copy = stringArrayResource(R.array.release_highlights)
    var destination by remember { mutableStateOf<HighlightTarget?>(null) }
    QsGlasmioSheet(title = copy.first(), expandable = true, onDismissRequest = { onClose(destination) }) {
        val dismiss = LocalSheetClose.current
        val pencil = rememberPencilFrame()
        Column(Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, bottom = 16.dp)) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(highlights.size) { index ->
                    val (sketch, target) = highlights[index]
                    HighlightRow(sketch, pencil, copy[1 + index * 2], copy[2 + index * 2],
                        target?.let { page -> {
                            if (destination == null) {
                                destination = page
                                dismiss()
                            }
                        } })
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().clip(CircleShape).background(Qs.colors.action)
                .clickable(role = Role.Button) { dismiss() }.heightIn(min = 48.dp).padding(10.dp),
                contentAlignment = Alignment.Center) {
                Text(copy.last(), color = Qs.colors.onAction, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun HighlightRow(
    sketch: Sketch, pencil: IntState, title: String, summary: String? = null, open: (() -> Unit)? = null,
) {
    val ink = Qs.colors.label
    val action = if (open == null) Modifier else Modifier.clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = open)
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 760
    Row(Modifier.fillMaxWidth().then(action).padding(vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        ListeningSketch(Modifier.size(40.dp).offset(x = (-3).dp), pencil, sketch)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            if (summary != null) Text(summary, Modifier.padding(top = 3.dp), color = ink.copy(alpha = .68f),
                fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (open != null) {
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(app.qsmusic.core.designsystem.R.drawable.ic_chevron_right), null,
                Modifier.size(16.dp), tint = ink.copy(alpha = .45f))
        }
    }
}
