package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.component.GlassMenuButton
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.MorphMenuItem
import app.qsmusic.core.designsystem.component.OnScrollToTop
import app.qsmusic.core.designsystem.component.PlainMenuButton
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsMenuRow
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.CacheLimit
import app.qsmusic.core.model.DownloadFormat
import app.qsmusic.core.model.DownloadItem
import app.qsmusic.core.model.DownloadStatus
import app.qsmusic.core.model.UiText

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    bytes > 0 -> "%.0f KB".format(bytes / 1024.0)
    else -> "0 MB"
}

private fun folderName(uri: String?): String {
    if (uri == null) return UiText.DefaultFolder()
    return runCatching {
        DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifBlank { UiText.InternalStorage() }
    }.getOrDefault(uri)
}

private sealed interface Location {
    data object Default : Location
    data object Choose : Location
    data class Current(val uri: String) : Location
}

@Composable
fun OfflineSettingsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenDownloads: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val usage by viewModel.cacheUsage.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) { viewModel.refreshCacheUsage() }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            viewModel.setDownloadDir(uri.toString())
        }
    }
    SettingsPage(UiText.CacheAndDownloads(), contentPadding, onBack) {
        SettingsGroup(title = UiText.ListenAndCache()) {
            SettingsSwitchRow(UiText.CacheWhilePlaying(), settings.cacheEnabled, viewModel::setCacheEnabled, icon = R.drawable.ic_cache)
            AnimatedVisibility(
                settings.cacheEnabled,
                enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = 500f)) + fadeIn(tween(220, delayMillis = 60)),
                exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = 600f)) + fadeOut(tween(140)),
            ) {
                Column {
                    SettingsDivider()
                    SettingsMenuRow(UiText.CacheLimit(), settings.cacheLimit, CacheLimit.entries, { it.label }, viewModel::setCacheLimit, icon = R.drawable.ic_stats)
                    SettingsDivider()
                    SettingsMenuRow(
                        UiText.CacheQuality(), settings.cacheQuality, listOf<AudioQuality?>(null) + AudioQuality.entries,
                        { it?.label ?: UiText.SameAsPlayback() }, viewModel::setCacheQuality, icon = R.drawable.ic_music_note,
                    )
                }
            }
            SettingsDivider()
            SettingsRow(
                UiText.CacheUsed(), icon = R.drawable.ic_library,
                value = if (settings.cacheEnabled) formatBytes(usage) + " / " + settings.cacheLimit.label else formatBytes(usage),
            )
            AnimatedVisibility(usage > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    SettingsDivider()
                    SettingsRow(UiText.ClearCache(), destructive = true, onClick = {
                        viewModel.clearCache()
                        Toast.makeText(context, UiText.CacheCleared(), Toast.LENGTH_SHORT).show()
                    })
                }
            }
        }
        SettingsGroup(title = UiText.Downloads()) {
            SettingsMenuRow(UiText.DownloadFormat(), settings.downloadFormat, DownloadFormat.entries, { it.label }, viewModel::setDownloadFormat, icon = R.drawable.ic_music_note, showCheck = false)
            SettingsDivider()
            SettingsMenuRow(UiText.DownloadQuality(), settings.downloadQuality, AudioQuality.entries, { it.label }, viewModel::setDownloadQuality, icon = R.drawable.ic_stats)
            SettingsDivider()
            val current: Location = settings.downloadDir?.let { Location.Current(it) } ?: Location.Default
            SettingsMenuRow(
                UiText.SaveTo(), current,
                listOfNotNull(Location.Default, (current as? Location.Current), Location.Choose),
                { loc ->
                    when (loc) {
                        Location.Default -> UiText.DefaultFolder()
                        Location.Choose -> UiText.ChooseFolder()
                        is Location.Current -> folderName(loc.uri)
                    }
                },
                { loc ->
                    when (loc) {
                        Location.Default -> viewModel.setDownloadDir(null)
                        Location.Choose -> pickFolder.launch(settings.downloadDir?.let(Uri::parse))
                        is Location.Current -> Unit
                    }
                },
                icon = R.drawable.ic_download,
            )
            SettingsDivider()
            val active = downloads.count { it.status == DownloadStatus.Queued || it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Converting }
            SettingsRow(
                UiText.ManageDownloads(), icon = R.drawable.ic_list,
                value = if (active > 0) UiText.DownloadingCount(active) else downloads.count { it.status == DownloadStatus.Done }.takeIf { it > 0 }?.toString(),
                onClick = onOpenDownloads,
            )
        }
    }
}

@Composable
fun DownloadsScreen(contentPadding: PaddingValues, onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val items by viewModel.downloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    OnScrollToTop { listState.animateScrollToItem(0) }
    val open = { item: DownloadItem ->
        viewModel.openDownload(item)?.let { intent ->
            try { context.startActivity(intent) } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, UiText.NoAppCanOpenThisFile(), Toast.LENGTH_SHORT).show()
            }
        }
        Unit
    }
    val sorted = items.sortedWith(compareBy<DownloadItem> { if (it.status == DownloadStatus.Done) 1 else 0 }.thenByDescending { it.createdAt })
    GlassPage(
        onBack, contentPadding, title = UiText.Downloads(), background = Qs.colors.groupedBackground,
        actions = { backdrop ->
            if (items.any { it.status == DownloadStatus.Done || it.status == DownloadStatus.Failed }) {
                GlassMenuButton(backdrop, R.drawable.ic_more, UiText.More(), items = {
                    listOf(MorphMenuItem(UiText.ClearFinished(), R.drawable.ic_trash, destructive = true) { viewModel.clearFinishedDownloads() })
                })
            }
        },
    ) { padding ->
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(painterResource(R.drawable.ic_download), null, tint = Qs.colors.tertiaryLabel, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(UiText.NoDownloads(), style = MaterialTheme.typography.titleMedium, color = Qs.colors.secondaryLabel)
                }
            }
            return@GlassPage
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp, start = 16.dp, end = 16.dp),
        ) {
            items(sorted, key = { it.id }) { item ->
                DownloadRow(
                    item,
                    modifier = Modifier.animateItem(),
                    onOpen = { open(item) },
                    onCancel = { viewModel.cancelDownload(item.id) },
                    onRetry = { viewModel.retryDownload(item.id) },
                    onRemove = { deleteFile -> viewModel.removeDownload(item.id, deleteFile) },
                    first = item == sorted.first(),
                    last = item == sorted.last(),
                )
            }
        }
    }
}

@Composable
private fun DownloadRow(
    item: DownloadItem,
    modifier: Modifier,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: (Boolean) -> Unit,
    first: Boolean,
    last: Boolean,
) {
    val shape = RoundedCornerShape(
        topStart = if (first) 14.dp else 0.dp, topEnd = if (first) 14.dp else 0.dp,
        bottomStart = if (last) 14.dp else 0.dp, bottomEnd = if (last) 14.dp else 0.dp,
    )
    val active = item.status == DownloadStatus.Queued || item.status == DownloadStatus.Downloading || item.status == DownloadStatus.Converting
    Column(modifier.clip(shape).background(if (Qs.colors.isDark) Qs.colors.secondaryBackground else androidx.compose.ui.graphics.Color.White)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = item.status == DownloadStatus.Done, onClick = onOpen)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(item.track.coverUrl, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.track.title, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlatformLogo(item.track.source, size = 12.dp, color = Qs.colors.secondaryLabel)
                    val format = item.format.extension?.uppercase() ?: item.fileName?.substringAfterLast('.', "")?.uppercase().orEmpty()
                    val status = when (item.status) {
                        DownloadStatus.Queued -> UiText.Waiting()
                        DownloadStatus.Downloading -> UiText.DownloadingPercent((item.progress * 100).toInt())
                        DownloadStatus.Converting -> UiText.ConvertingPercent((item.progress * 100).toInt())
                        DownloadStatus.Done -> listOf(format, formatBytes(item.sizeBytes)).filter { it.isNotBlank() }.joinToString(" · ")
                        DownloadStatus.Failed -> item.error ?: UiText.DownloadFailed()
                    }
                    Text(
                        status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.status == DownloadStatus.Failed) Qs.colors.accent else Qs.colors.secondaryLabel,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                active -> ProgressStop(item.progress, item.status == DownloadStatus.Queued, onCancel)
                item.status == DownloadStatus.Failed -> {
                    Box(Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onRetry), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_repeat), UiText.Retry(), tint = Qs.colors.accent, modifier = Modifier.size(20.dp))
                    }
                    PlainMenuButton(Qs.colors.secondaryLabel, items = {
                        listOf(MorphMenuItem(UiText.RemoveFromList(), R.drawable.ic_close) { onRemove(false) })
                    })
                }
                else -> PlainMenuButton(Qs.colors.secondaryLabel, items = {
                    listOf(
                        MorphMenuItem(UiText.Open(), R.drawable.ic_play) { onOpen() },
                        MorphMenuItem(UiText.RemoveFromList(), R.drawable.ic_close) { onRemove(false) },
                        MorphMenuItem(UiText.DeleteFile(), R.drawable.ic_trash, destructive = true) { onRemove(true) },
                    )
                })
            }
        }
        if (!last) HorizontalDivider(Modifier.padding(start = 68.dp), thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.4f))
    }
}

@Composable
private fun ProgressStop(progress: Float, waiting: Boolean, onCancel: () -> Unit) {
    val p by animateFloatAsState(progress, spring(dampingRatio = 1f, stiffness = 200f), label = "dlProgress")
    val spin = if (waiting) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "dlWait")
        transition.animateFloat(
            0f, 360f,
            androidx.compose.animation.core.infiniteRepeatable(tween(1100, easing = androidx.compose.animation.core.LinearEasing)),
            label = "dlSpin",
        ).value
    } else 0f
    val accent = Qs.colors.accent
    val track = Qs.colors.fill
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onCancel), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(26.dp)) {
            val stroke = 2.4.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
            if (waiting) drawArc(accent, spin - 90f, 70f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            else drawArc(accent, -90f, 360f * p.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val s = size.width * 0.3f
            drawRoundRect(accent, Offset((size.width - s) / 2f, (size.height - s) / 2f), Size(s, s), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
        }
    }
}
