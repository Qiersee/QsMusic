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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.lyrics.CandidateSearchResult
import app.qsmusic.core.data.lyrics.LyricApplyResult
import app.qsmusic.core.data.lyrics.LyricImportResult
import app.qsmusic.core.data.lyrics.LyricsRepository
import app.qsmusic.core.designsystem.R as DesignR
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.designsystem.component.RecoveryActionSpec
import app.qsmusic.core.designsystem.component.RecoveryFullState
import app.qsmusic.core.designsystem.component.RecoveryInlineBanner
import app.qsmusic.core.designsystem.component.qsFocusRing
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.Track
import app.qsmusic.feature.player.R as PlayerR
import kotlinx.coroutines.launch

@Composable
internal fun ManualLyricsContent(
    foreground: Color,
    track: Track,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
    isDarkSurface: Boolean = true,
    importTimedLabel: String? = null,
    onImportTimed: (() -> Unit)? = null,
    importLyricsLabel: String? = null,
    onImportLyrics: (() -> Unit)? = null,
    timedImportError: LyricImportResult? = null,
    timedImporting: Boolean = false,
    onClearTimedImportError: () -> Unit = {},
) {
    val context = LocalContext.current
    val words = androidx.compose.ui.res.stringArrayResource(PlayerR.array.player_lyrics_menu)
    val scope = rememberCoroutineScope()
    val sheetPalette = app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = isDarkSurface)
    val fieldBg = foreground.copy(alpha = if (isDarkSurface) .11f else .07f)
    val actionRingOnDark = app.qsmusic.core.designsystem.theme.QsColorContrast.relativeLuminance(sheetPalette.action) < 0.35
    val customVersion by player.customLyricsVersion.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) }
    val hasCustom = remember(track.key, customVersion) { player.hasCustomLyrics(track.key) }

    var query by remember(track.key) {
        mutableStateOf("${track.title} ${track.artists.firstOrNull()?.name.orEmpty()}".trim())
    }
    var searching by remember(track.key) { mutableStateOf(false) }
    var searchGeneration by remember(track.key) { mutableIntStateOf(0) }
    var candidates by remember(track.key) { mutableStateOf<List<LyricsRepository.LyricSearchCandidate>>(emptyList()) }
    var resultGeneration by remember(track.key) { mutableIntStateOf(0) }
    var searchError by remember(track.key) { mutableStateOf<DiagnosticDetail?>(null) }
    var searchedOnce by remember(track.key) { mutableStateOf(false) }

    var applyingId by remember(track.key) { mutableStateOf<String?>(null) }
    var applyError by remember(track.key) { mutableStateOf<String?>(null) }
    var applyDetail by remember(track.key) { mutableStateOf<DiagnosticDetail?>(null) }

    var rawLrc by remember(track.key) { mutableStateOf(player.getCustomLrcText(track.key)) }
    var lrcError by remember(track.key) { mutableStateOf<String?>(null) }
    var savingLrc by remember(track.key) { mutableStateOf(false) }

    val retryLabel = stringResource(DesignR.string.recovery_retry)
    val chooseAnotherLabel = stringResource(PlayerR.string.lyrics_import_choose_another)
    val unreadableMsg = stringResource(PlayerR.string.lyrics_import_unreadable)
    val invalidFormatMsg = stringResource(PlayerR.string.lyrics_import_invalid_format)
    val saveFailedMsg = stringResource(PlayerR.string.lyrics_import_save_failed)
    val applyEmptyMsg = stringResource(PlayerR.string.lyrics_apply_empty)
    val applyFailedMsg = stringResource(PlayerR.string.lyrics_apply_failed)
    val customSavedMsg = stringResource(PlayerR.string.lyrics_custom_saved)
    val appliedMsg = stringResource(PlayerR.string.lyrics_candidate_applied)
    val restoredAutoMsg = stringResource(PlayerR.string.lyrics_restored_auto)

    fun runSearch() {
        val q = query.trim()
        if (q.isEmpty() || searching) return
        val gen = ++searchGeneration
        searchError = null
        applyError = null
        applyDetail = null
        scope.launch {
            searching = true
            val res = player.searchLyricsCandidatesWithStatus(q)
            if (gen != searchGeneration) return@launch
            when (res) {
                is CandidateSearchResult.Success -> {
                    candidates = res.candidates
                    resultGeneration = gen
                    searchError = null
                }
                is CandidateSearchResult.Failed -> {
                    searchError = res.detail
                }
            }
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
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .qsFocusRing(shape = RoundedCornerShape(50), onDark = isDarkSurface)
                            .background(if (selected) foreground.copy(alpha = .16f) else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) foreground else foreground.copy(alpha = .72f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .qsFocusRing(shape = RoundedCornerShape(50), onDark = isDarkSurface)
                                .background(fieldBg)
                                .clickable(enabled = !timedImporting, onClick = onImportTimed)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                importTimedLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = if (timedImporting) foreground.copy(alpha = .5f) else foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (onImportLyrics != null && !importLyricsLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .qsFocusRing(shape = RoundedCornerShape(50), onDark = isDarkSurface)
                                .background(fieldBg)
                                .clickable(onClick = onImportLyrics)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                importLyricsLabel,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (timedImportError != null && timedImportError !is LyricImportResult.Saved) {
                val (msg, actionText) = when (timedImportError) {
                    LyricImportResult.UnreadableFile -> unreadableMsg to chooseAnotherLabel
                    LyricImportResult.InvalidFormat -> invalidFormatMsg to chooseAnotherLabel
                    LyricImportResult.SaveFailed -> saveFailedMsg to retryLabel
                    is LyricImportResult.Saved -> "" to ""
                }
                if (msg.isNotEmpty()) {
                    RecoveryInlineBanner(
                        title = msg,
                        action = onImportTimed?.let {
                            RecoveryActionSpec(label = actionText, onClick = it, primary = true)
                        },
                        onDismiss = onClearTimedImportError,
                        onDark = isDarkSurface,
                    )
                }
            }

            if (hasCustom) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .qsFocusRing(shape = RoundedCornerShape(12.dp), onDark = isDarkSurface)
                        .background(sheetPalette.selectedSurface)
                        .clickable {
                            player.restoreAutoLyrics(track.key, restoredAutoMsg)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        words[2],
                        style = MaterialTheme.typography.bodySmall,
                        color = sheetPalette.onSelected,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Text(
                        words[3],
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = sheetPalette.onSelected,
                    )
                }
            }

            if (tab == 0) {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val stackAction = maxWidth < 300.dp || fontScale >= 1.45f
                    val searchField: @Composable (Modifier) -> Unit = { mod ->
                        app.qsmusic.core.designsystem.component.QsSearchField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = words[4],
                            compact = true,
                            onDarkSurface = isDarkSurface,
                            containerColor = fieldBg,
                            refocusOnClear = true,
                            onClear = { query = "" },
                            onSearch = { runSearch() },
                            modifier = mod,
                        )
                    }
                    val searchActionButton: @Composable (Modifier) -> Unit = { mod ->
                        Box(
                            modifier = mod
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(50))
                                .qsFocusRing(shape = RoundedCornerShape(50), onDark = actionRingOnDark)
                                .background(if (searching) sheetPalette.action.copy(alpha = 0.55f) else sheetPalette.action)
                                .clickable(enabled = !searching) { runSearch() }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                app.qsmusic.core.model.UiText.Search(),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = sheetPalette.onAction,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (stackAction) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            searchField(Modifier.fillMaxWidth())
                            searchActionButton(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            searchField(Modifier.weight(1f))
                            searchActionButton(Modifier)
                        }
                    }
                }

                if (applyError != null) {
                    RecoveryInlineBanner(
                        title = applyError!!,
                        diagnostics = listOfNotNull(applyDetail),
                        onDismiss = {
                            applyError = null
                            applyDetail = null
                        },
                        onDark = isDarkSurface,
                    )
                }

                if (searchError != null && candidates.isNotEmpty()) {
                    RecoveryInlineBanner(
                        title = stringResource(PlayerR.string.lyrics_search_failed),
                        action = RecoveryActionSpec(label = retryLabel, onClick = { runSearch() }, primary = true),
                        diagnostics = listOf(searchError!!),
                        onDark = isDarkSurface,
                    )
                }

                when {
                    searching && candidates.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Qs.colors.action, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                    searchError != null && candidates.isEmpty() -> RecoveryFullState(
                        title = stringResource(PlayerR.string.lyrics_search_failed),
                        primaryAction = RecoveryActionSpec(label = retryLabel, onClick = { runSearch() }, primary = true),
                        diagnostics = listOf(searchError!!),
                        onDark = isDarkSurface,
                        showBrokenWave = true,
                    )
                    candidates.isEmpty() && searchedOnce -> Box(
                        modifier = Modifier.fillMaxWidth().revealMatches(resultGeneration).heightIn(min = 84.dp).padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(words[5], style = MaterialTheme.typography.bodyMedium, color = foreground.copy(alpha = .72f))
                    }
                    else -> Column(modifier = Modifier.fillMaxWidth().revealMatches(resultGeneration)) {
                        candidates.forEachIndexed { idx, item ->
                            val itemKey = "${item.source.name}:${item.id}"
                            val isApplying = applyingId == itemKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .qsFocusRing(shape = RoundedCornerShape(10.dp), onDark = isDarkSurface)
                                    .clickable(enabled = applyingId == null) {
                                        applyError = null
                                        applyDetail = null
                                        applyingId = itemKey
                                        scope.launch {
                                            val res = player.applyLyricCandidateWithResult(track.key, item)
                                            applyingId = null
                                            when (res) {
                                                is LyricApplyResult.Applied -> {
                                                    player.showMessage(appliedMsg)
                                                    onDismiss()
                                                }
                                                LyricApplyResult.EmptyCandidate -> {
                                                    applyError = applyEmptyMsg
                                                    applyDetail = null
                                                }
                                                is LyricApplyResult.Failed -> {
                                                    applyError = applyFailedMsg
                                                    applyDetail = res.detail
                                                }
                                            }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PlatformLogo(item.source, size = 18.dp, color = foreground.copy(alpha = .72f))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = foreground,
                                        maxLines = 2,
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
                                if (isApplying) {
                                    CircularProgressIndicator(
                                        color = Qs.colors.action,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                                    )
                                } else if (item.durationMs > 0L) {
                                    val sec = (item.durationMs / 1000L).toInt()
                                    Text(
                                        "%d:%02d".format(sec / 60, sec % 60),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = foreground.copy(alpha = .55f),
                                        modifier = Modifier.padding(start = 8.dp),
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
                if (lrcError != null) {
                    RecoveryInlineBanner(
                        title = lrcError!!,
                        onDismiss = { lrcError = null },
                        onDark = isDarkSurface,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 210.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .qsFocusRing(shape = RoundedCornerShape(12.dp), onDark = isDarkSurface)
                        .background(fieldBg)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    BasicTextField(
                        value = rawLrc,
                        onValueChange = {
                            rawLrc = it
                            if (lrcError != null) lrcError = null
                        },
                        visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = foreground),
                        cursorBrush = SolidColor(Qs.colors.action),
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
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .qsFocusRing(shape = RoundedCornerShape(24.dp), onDark = isDarkSurface)
                            .background(fieldBg)
                            .clickable {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (clip.isNotBlank()) {
                                    rawLrc = clip
                                    lrcError = null
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(words[7], style = MaterialTheme.typography.labelLarge, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .qsFocusRing(shape = RoundedCornerShape(24.dp), onDark = actionRingOnDark)
                            .background(sheetPalette.action)
                            .clickable(enabled = !savingLrc) {
                                lrcError = null
                                savingLrc = true
                                scope.launch {
                                    val res = player.saveCustomLrcWithResult(track.key, rawLrc)
                                    savingLrc = false
                                    when (res) {
                                        is LyricImportResult.Saved -> {
                                            player.showMessage(customSavedMsg)
                                            onDismiss()
                                        }
                                        LyricImportResult.InvalidFormat -> lrcError = invalidFormatMsg
                                        LyricImportResult.SaveFailed -> lrcError = saveFailedMsg
                                        LyricImportResult.UnreadableFile -> lrcError = unreadableMsg
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            words[8],
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = sheetPalette.onAction,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
