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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import kotlinx.coroutines.launch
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

enum class HighlightTarget { Preference, Lyrics, Navigation }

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
fun WhatsNewHost(ready: Boolean, onOpenHighlight: (HighlightTarget) -> Unit) {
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
    if (pending != 0L && ready) WhatsNewDialog { tab ->
        context.getSharedPreferences("release_highlights", Context.MODE_PRIVATE).edit()
            .putLong("seen", pending).apply()
        pending = 0
        if (tab != null) onOpenHighlight(tab)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun WhatsNewDialog(onClose: (HighlightTarget?) -> Unit) {
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val copy = stringArrayResource(R.array.release_highlights)
    val ink = Qs.colors.label
    val paper = if (Qs.colors.isDark) Color(0xFF1C1C1E) else Color(0xFFFCFBF8)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    fun close(tab: HighlightTarget? = null) {
        if (closing) return
        closing = true
        scope.launch {
            try {
                sheet.hide()
                onClose(tab)
            } finally {
                closing = false
            }
        }
    }
    val host = LocalView.current.rootView
    val activity = androidx.activity.compose.LocalActivity.current
    DisposableEffect(host, activity) {
        var active = true
        var overlay: android.graphics.drawable.BitmapDrawable? = null
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            val radius = 6f * host.resources.displayMetrics.density
            host.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                radius, radius, android.graphics.Shader.TileMode.CLAMP))
        } else if (activity != null && host.width > 0 && host.height > 0) {
            // Android 10 and 11 use one downsampled frame from this activity's window.
            val step = 6f * host.resources.displayMetrics.density
            val frame = android.graphics.Bitmap.createBitmap((host.width / step).toInt().coerceAtLeast(1),
                (host.height / step).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            try {
                android.view.PixelCopy.request(activity.window, frame, { result ->
                    if (active && result == android.view.PixelCopy.SUCCESS) {
                        val drawable = android.graphics.drawable.BitmapDrawable(host.resources, frame)
                        drawable.setBounds(0, 0, host.width, host.height)
                        drawable.setFilterBitmap(true)
                        overlay = drawable
                        host.overlay.add(drawable)
                    }
                }, host.handler)
            } catch (_: IllegalArgumentException) {
                // The window may not have produced its first frame yet.
            }
        }
        onDispose {
            active = false
            overlay?.let { host.overlay.remove(it) }
            if (android.os.Build.VERSION.SDK_INT >= 31) host.setRenderEffect(null)
        }
    }
    ModalBottomSheet(
        sheetState = sheet,
        onDismissRequest = { if (!closing) onClose(null) },
        containerColor = paper,
        contentColor = ink,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp)
                .background(ink.copy(alpha = .19f), CircleShape))
        },
    ) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)) {
            val pencil = rememberPencilFrame()
            ListeningSketch(Modifier.size(84.dp).offset(x = (-6).dp), pencil, Sketch.Rocket)
            Text(copy[0], Modifier.padding(top = 4.dp), color = ink, fontSize = 25.sp,
                lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Text(version, Modifier.padding(top = 2.dp, bottom = 10.dp), color = ink.copy(alpha = .58f),
                fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
            HighlightRow(Sketch.Notice, pencil, copy[1], copy[2]) { close(HighlightTarget.Preference) }
            HighlightRow(Sketch.Lyrics, pencil, copy[3], copy[4]) { close(HighlightTarget.Lyrics) }
            HighlightRow(Sketch.Radio, pencil, copy[5], copy[6])
            HighlightRow(Sketch.Download, pencil, copy[7], copy[8])
            HighlightRow(Sketch.Navigation, pencil, copy[9], copy[10]) { close(HighlightTarget.Navigation) }
            HighlightRow(Sketch.Performance, pencil, copy[11])
            HighlightRow(Sketch.Repairs, pencil, copy[12])
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 14.dp)
            .clip(CircleShape).background(ink)
            .clickable(role = Role.Button) { close() }.heightIn(min = 48.dp).padding(10.dp),
            contentAlignment = Alignment.Center) {
            Text(copy[13], color = paper, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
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
