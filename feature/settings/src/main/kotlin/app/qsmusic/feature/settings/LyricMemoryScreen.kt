package app.qsmusic.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.alignment.LyricAlignment
import app.qsmusic.core.data.alignment.LyricMemory
import app.qsmusic.core.data.player.PlaybackMemory
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText
import app.qsmusic.core.model.PhoneNotices
import app.qsmusic.core.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@HiltViewModel
class LyricMemoryViewModel @Inject constructor(
    private val engine: LyricAlignment,
    private val playback: PlaybackMemory,
) : ViewModel() {
    val entries = MutableStateFlow<List<LyricMemory>?>(null)
    var failed by mutableStateOf(false)
        private set
    var deleting by mutableStateOf(false)
        private set
    private var loading: Job? = null

    init { reload() }

    fun reload() {
        loading?.cancel()
        loading = viewModelScope.launch {
            engine.version.collectLatest {
                failed = false
                try {
                    entries.value = engine.memories(playback.history.value, playback.loadSession()?.tracks.orEmpty())
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
            }
        }
    }

    fun remove(targets: List<LyricMemory>, success: String, partial: String) {
        if (deleting || targets.isEmpty()) return
        deleting = true
        viewModelScope.launch {
            try {
                val count = engine.deleteMemories(targets)
                if (count == targets.size) PhoneNotices.show(success, PhoneNotices.Kind.Done)
                else PhoneNotices.show(partial, PhoneNotices.Kind.Error)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { PhoneNotices.show(partial, PhoneNotices.Kind.Error) }
            finally {
                deleting = false
                reload()
            }
        }
    }
}

@Composable
fun LyricMemoryScreen(padding: PaddingValues, back: () -> Unit) {
    val vm = hiltViewModel<LyricMemoryViewModel>()
    val entries by vm.entries.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val reduced = rememberReducedMotion()
    var selecting by rememberSaveable { mutableStateOf(false) }
    val entryScale = animateFloatAsState(
        if (selecting) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = .67f, stiffness = 420f),
        label = "memorySelection",
    )
    var selected by remember { mutableStateOf(emptySet<LyricMemory>()) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(emptyList<LyricMemory>()) }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val heading = stringResource(R.string.lyric_memories)
    val unknown = stringResource(R.string.lyric_legacy)
    val visible = remember(entries, query) { entries.orEmpty().filter { it.matches(query) } }
    val chosen = remember(visible, selected) { visible.filter { it in selected } }
    val detail = entries?.firstOrNull { it.id == detailId }
    fun leaveSelection() {
        selecting = false
        selected = emptySet()
    }
    val goBack: () -> Unit = {
        when {
            detailId != null -> detailId = null
            selecting -> leaveSelection()
            else -> back()
        }
    }
    BackHandler(enabled = detail != null || selecting, onBack = goBack)
    if (confirm.isNotEmpty()) {
        val snapshot = confirm
        val size = formatCacheSize(snapshot.sumOf { it.bytes })
        val success = stringResource(R.string.cache_freed, size)
        val partial = stringResource(R.string.lyric_partial)
        QsConfirmSheet(
            title = snapshot.singleOrNull()?.let { it.name(unknown) } ?: heading,
            message = stringResource(R.string.lyric_delete, snapshot.size, size),
            confirmLabel = UiText.Delete(), destructive = true, confirmEnabled = !vm.deleting,
            onDismissRequest = { confirm = emptyList() },
            onConfirm = {
                confirm = emptyList()
                detailId = null
                leaveSelection()
                vm.remove(snapshot, success, partial)
            },
        )
    }
    if (detail != null) {
        MemoryDetail(padding, detail, unknown, goBack) { confirm = listOf(detail) }
        return
    }
    OnScrollToTop { list.animateScrollToItem(0) }
    GlassPage(goBack, padding, title = heading, background = Qs.colors.groupedBackground, actions = { glass ->
        if (!entries.isNullOrEmpty()) {
            GlassIconButton(glass, if (selecting) Icons.drawable.ic_close else Icons.drawable.ic_select,
                if (selecting) UiText.Cancel() else stringResource(R.string.lyric_manage), {
                    focus.clearFocus()
                    if (selecting) leaveSelection() else selecting = true
                }, enabled = !vm.deleting)
        }
    }) { inset ->
        val total = remember(visible) { visible.sumOf { it.bytes } }
        val bottom = inset.calculateBottomPadding()
        Column(Modifier.fillMaxSize().padding(top = inset.calculateTopPadding())
            .padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(12.dp))
            QsSearchField(query, {
                query = it
                selected = emptySet()
            }, stringResource(R.string.lyric_search), containerColor = groupCardColor,
                onSearch = { focus.clearFocus() })
            LaunchedEffect(query) { list.scrollToItem(0) }
            androidx.compose.animation.AnimatedVisibility(
                visible = selecting && visible.isNotEmpty(),
                enter = if (reduced) androidx.compose.animation.EnterTransition.None else
                    androidx.compose.animation.expandVertically(expandFrom = androidx.compose.ui.Alignment.Top,
                        animationSpec = spring(dampingRatio = .9f, stiffness = 460f)) +
                        androidx.compose.animation.fadeIn(),
                exit = if (reduced) androidx.compose.animation.ExitTransition.None else
                    androidx.compose.animation.shrinkVertically(shrinkTowards = androidx.compose.ui.Alignment.Top) +
                        androidx.compose.animation.fadeOut(),
            ) {
                Column {
                    Spacer(Modifier.height(12.dp))
                    SettingsGroup {
                        val all = chosen.size == visible.size
                        SettingsRow(if (all) UiText.DeselectAll() else UiText.SelectAll(),
                            value = stringResource(R.string.lyric_total, chosen.size, formatCacheSize(chosen.sumOf { it.bytes })),
                            showChevron = false, onClick = { selected = if (all) emptySet() else visible.toSet() })
                        if (chosen.isNotEmpty()) {
                            SettingsDivider(false)
                            SettingsRow(UiText.Delete(), destructive = true, onClick = {
                                focus.clearFocus()
                                confirm = chosen
                            })
                        }
                    }
                }
            }
            val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                contentPadding = PaddingValues(top = 16.dp, bottom = maxOf(bottom, keyboard) + 24.dp)) {
                if (vm.failed) {
                    item { SettingsGroup { SettingsRow(UiText.Retry(), subtitle = stringResource(R.string.cache_unavailable), onClick = vm::reload) } }
                } else if (visible.isEmpty()) {
                    item {
                        SettingsGroup {
                            SettingsRow(when {
                                entries == null || vm.deleting -> stringResource(R.string.cache_working)
                                query.isNotBlank() -> UiText.NoResults()
                                else -> stringResource(R.string.lyric_empty)
                            })
                        }
                    }
                } else {
                    item {
                        QsText(stringResource(R.string.lyric_total, visible.size, formatCacheSize(total)),
                            style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel,
                            modifier = Modifier.padding(start = 16.dp, bottom = 6.dp))
                    }
                    itemsIndexed(visible, key = { _, entry -> entry.id }) { i, entry ->
                        val top = if (i == 0) 24.dp else 0.dp
                        val end = if (i == visible.lastIndex) 24.dp else 0.dp
                        val checked = entry in selected
                        Column(Modifier.clip(RoundedCornerShape(top, top, end, end)).background(groupCardColor)) {
                            if (i > 0) SettingsDivider(false)
                            SettingsRow(entry.name(unknown), modifier = if (selecting) Modifier.semantics {
                                role = Role.Checkbox
                                toggleableState = ToggleableState(checked)
                            } else Modifier, subtitle = entry.byline(), value = formatCacheSize(entry.bytes),
                                showChevron = false, onClick = if (vm.deleting) null else ({
                                    focus.clearFocus()
                                    if (selecting) selected = if (checked) selected - entry else selected + entry
                                    else detailId = entry.id
                                })) {
                                val mark = animateFloatAsState(
                                    if (checked) 1f else 0f,
                                    if (reduced) snap() else spring(dampingRatio = .64f, stiffness = 580f),
                                    label = "memoryCheck",
                                )
                                Box(Modifier.size(20.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                    Icon(painterResource(Icons.drawable.ic_chevron_right), null,
                                        Modifier.size(15.dp).graphicsLayer {
                                            alpha = (1f - entryScale.value * 2f).coerceIn(0f, 1f)
                                        }, tint = Qs.colors.outline)
                                    Box(Modifier.size(18.dp).graphicsLayer {
                                        val amount = entryScale.value.coerceAtLeast(0f)
                                        alpha = amount.coerceAtMost(1f)
                                        scaleX = amount
                                        scaleY = amount
                                    }, contentAlignment = androidx.compose.ui.Alignment.Center) {
                                        Box(Modifier.fillMaxSize().graphicsLayer {
                                            alpha = (1f - mark.value).coerceIn(0f, 1f)
                                        }.border(1.5.dp, Qs.colors.tertiaryLabel, CircleShape))
                                        Icon(painterResource(Icons.drawable.ic_check), null,
                                            Modifier.fillMaxSize().graphicsLayer {
                                                scaleX = mark.value
                                                scaleY = mark.value
                                                alpha = mark.value.coerceIn(0f, 1f)
                                            }, tint = Qs.colors.action)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LyricMemory.name(unknown: String) = title.ifBlank { preview.ifBlank { unknown } }
private fun LyricMemory.byline() =
    listOfNotNull(artists.ifBlank { null }, source?.label).joinToString(" · ").ifBlank { null }

@Composable
private fun MemoryDetail(
    padding: PaddingValues, item: LyricMemory, unknown: String, back: () -> Unit, remove: () -> Unit,
) {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    SettingsPage(stringResource(R.string.lyric_memories), padding, back) {
        SettingsGroup {
            SettingsRow(item.name(unknown), subtitle = item.byline(), value = formatCacheSize(item.bytes))
            if (item.album.isNotBlank()) {
                SettingsDivider(false)
                SettingsRow(UiText.Album(), value = item.album)
            }
            if (item.preview.isNotBlank() && item.title.isNotBlank()) {
                SettingsDivider(false)
                SettingsRow(item.preview)
            }
        }
        SettingsGroup {
            SettingsRow(stringResource(R.string.lyric_data), subtitle =
                stringResource(R.string.lyric_counts, item.lines, item.words, item.translations))
            if (item.savedAt > 0L) {
                SettingsDivider(false)
                SettingsRow(stringResource(R.string.lyric_saved), value = date.format(Date(item.savedAt)))
            }
            SettingsDivider(false)
            SettingsRow(stringResource(R.string.lyric_used), value = date.format(Date(item.lastUsed)))
        }
        SettingsGroup { SettingsRow(UiText.Delete(), destructive = true, onClick = remove) }
        Spacer(Modifier.height(12.dp))
    }
}
