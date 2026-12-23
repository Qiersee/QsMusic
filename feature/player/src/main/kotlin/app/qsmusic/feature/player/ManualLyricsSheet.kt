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
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.Track
import kotlinx.coroutines.launch

@Composable
internal fun ManualLyricsContent(
    foreground: Color,
    track: Track,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
    importTimedLabel: String? = null,
    onImportTimed: (() -> Unit)? = null,
    importLyricsLabel: String? = null,
    onImportLyrics: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val words = androidx.compose.ui.res.stringArrayResource(app.qsmusic.feature.player.R.array.player_lyrics_menu)
    val scope = rememberCoroutineScope()
    val fieldBg = foreground.copy(alpha = .09f)

    var tab by remember { mutableIntStateOf(0) } // 0 = 搜索匹配, 1 = 粘贴 LRC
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

    androidx.compose.runtime.key(track.key) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部两段切换
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(fieldBg)
                    .padding(3.dp),
            ) {
                listOf(words[0], words[1]).forEachIndexed { idx, label ->
                    val selected = tab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) foreground.copy(alpha = .16f) else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) foreground else foreground.copy(alpha = .72f),
                        )
                    }
                }
            }

            if (onImportTimed != null || onImportLyrics != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onImportTimed != null && !importTimedLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(fieldBg)
                                .clickable(onClick = onImportTimed)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                importTimedLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (onImportLyrics != null && !importLyricsLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(fieldBg)
                                .clickable(onClick = onImportLyrics)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                importLyricsLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
                        words[2],
                        style = MaterialTheme.typography.bodySmall,
                        color = Qs.colors.accent,
                    )
                    Text(
                        words[3],
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Qs.colors.accent,
                    )
                }
            }

            if (tab == 0) {
                // 搜索框
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(fieldBg)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = foreground),
                            cursorBrush = SolidColor(Qs.colors.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner ->
                                if (query.isEmpty()) {
                                    Text(words[4], style = MaterialTheme.typography.bodyMedium, color = foreground.copy(alpha = .55f))
                                }
                                inner()
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Qs.colors.accent)
                            .clickable { runSearch() }
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(app.qsmusic.core.model.UiText.Search(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    }
                }

                // 候选列表（直接随外层 Sheet 滚动，避免嵌套 LazyColumn 被截断）
                when {
                    searching -> Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Qs.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                    candidates.isEmpty() && searchedOnce -> Box(
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(words[5], style = MaterialTheme.typography.bodyMedium, color = foreground.copy(alpha = .72f))
                    }
                    else -> Column(modifier = Modifier.fillMaxWidth()) {
                        candidates.forEachIndexed { idx, item ->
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
                                PlatformLogo(item.source, size = 18.dp, color = foreground.copy(alpha = .72f))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = foreground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = listOf(item.artist, item.album).filter { it.isNotBlank() }.joinToString(" · ")
                                    if (meta.isNotEmpty()) {
                                        Text(
                                            meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = foreground.copy(alpha = .72f),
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
                                        color = foreground.copy(alpha = .55f),
                                    )
                                }
                            }
                            if (idx < candidates.lastIndex) {
                                HorizontalDivider(color = foreground.copy(alpha = .11f))
                            }
                        }
                    }
                }
            } else {
                // 粘贴 LRC 编辑区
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
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = foreground),
                        cursorBrush = SolidColor(Qs.colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                        decorationBox = { inner ->
                            if (rawLrc.isEmpty()) {
                                Text(
                                    "[00:00.00] " + words[6],
                                    style = MaterialTheme.typography.bodySmall,
                                    color = foreground.copy(alpha = .55f),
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
                        Text(words[7], style = MaterialTheme.typography.labelLarge, color = foreground)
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
                        Text(words[8], style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = Color.White)
                    }
                }
            }
        }
    }
}
