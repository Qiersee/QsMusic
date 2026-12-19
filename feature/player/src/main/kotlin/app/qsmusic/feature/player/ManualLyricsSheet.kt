package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.QsGlasmioSheet
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Track
import kotlinx.coroutines.launch

@Composable
internal fun ManualLyricsSheet(
    track: Track,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = Qs.colors.isDark
    val fieldBg = if (isDark) Color(0xFF2C2C2E) else Color(0xFFF2F2F7)

    var tab by remember { mutableIntStateOf(0) }
    val hasCustom = remember(track.key) { player.hasCustomLyrics(track.key) }

    var query by remember(track.key) {
        mutableStateOf("${track.title} ${track.artists.firstOrNull()?.name.orEmpty()}".trim())
    }
    var searching by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<LyricsRepository.LyricSearchCandidate>>(emptyList()) }
    var searchedOnce by remember { mutableStateOf(false) }

    var rawLrc by remember(track.key) { mutableStateOf(player.getCustomLrcText(track.key)) }

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            searching = true
            candidates = player.searchLyricsCandidates(q)
            searchedOnce = true
            searching = false
        }
    }

    LaunchedEffect(track.key) {
        runSearch()
    }

    QsGlasmioSheet(title = "手动匹配歌词", onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(fieldBg)
                    .padding(3.dp),
            ) {
                listOf("搜索歌词", "粘贴 LRC").forEachIndexed { idx, label ->
                    val selected = tab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) (if (isDark) Color(0xFF3A3A3C) else Color.White) else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) Qs.colors.label else Qs.colors.secondaryLabel,
                        )
                    }
                }
            }

            if (hasCustom) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Qs.colors.accent.copy(alpha = 0.12f))
                        .clickable {
                            player.clearCustomLyrics(track.key)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "当前正在使用自定义歌词",
                        style = MaterialTheme.typography.bodySmall,
                        color = Qs.colors.accent,
                    )
                    Text(
                        "恢复自动匹配",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.accent,
                    )
                }
            }

            if (tab == 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(fieldBg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Qs.colors.label),
                            cursorBrush = SolidColor(Qs.colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (query.isEmpty()) {
                                    Text("输入歌名或歌手关键词", style = MaterialTheme.typography.bodyMedium, color = Qs.colors.tertiaryLabel)
                                }
                                inner()
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Qs.colors.accent)
                            .clickable { runSearch() }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("搜索", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 320.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        searching -> CircularProgressIndicator(color = Qs.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                        candidates.isEmpty() && searchedOnce -> Text("未找到匹配歌词候选", style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel)
                        else -> LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            items(candidates, key = { "${it.source.name}:${it.id}" }) { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            player.applyLyricCandidate(track.key, item)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    PlatformLogo(item.source, size = 18.dp, color = Qs.colors.secondaryLabel)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            item.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = Qs.colors.label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val meta = listOf(item.artist, item.album).filter { it.isNotBlank() }.joinToString(" · ")
                                        if (meta.isNotEmpty()) {
                                            Text(
                                                meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Qs.colors.secondaryLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (item.durationMs > 0L) {
                                        val sec = (item.durationMs / 1000L).toInt()
                                        Text(
                                            "%d:%02d".format(sec / 60, sec % 60),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Qs.colors.tertiaryLabel,
                                        )
                                    }
                                }
                                HorizontalDivider(color = Qs.colors.separator.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(fieldBg)
                        .padding(12.dp),
                ) {
                    BasicTextField(
                        value = rawLrc,
                        onValueChange = { rawLrc = it },
                        visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = Qs.colors.label),
                        cursorBrush = SolidColor(Qs.colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (rawLrc.isEmpty()) {
                                Text(
                                    "[00:00.00] 在此粘贴 LRC 格式歌词文本…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Qs.colors.tertiaryLabel,
                                )
                            }
                            inner()
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(fieldBg)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clip.isNotBlank()) rawLrc = clip
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("从剪贴板粘贴", style = MaterialTheme.typography.labelLarge, color = Qs.colors.label)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Qs.colors.accent)
                            .clickable {
                                player.saveCustomLrc(track.key, rawLrc)
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("保存歌词", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    }
                }
            }
        }
    }
}
