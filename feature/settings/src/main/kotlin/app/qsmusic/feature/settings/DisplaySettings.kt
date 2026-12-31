package app.qsmusic.feature.settings

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private fun SettingsViewModel.display(change: (DisplayOptions) -> DisplayOptions) {
    customize { it.copy(display = change(it.display)) }
}

private suspend fun importFace(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf("_display_name"), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }?.substringBeforeLast('.')?.take(45) ?: "Font"
    val dir = File(context.filesDir, "fonts").apply { mkdirs() }
    val temp = File.createTempFile("face", ".tmp", dir)
    try {
        checkNotNull(resolver.openInputStream(uri)).use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= 64L * 1024 * 1024)
                    output.write(buffer, 0, n)
                }
            }
        }
        android.graphics.fonts.Font.Builder(temp).build()
        Typeface.createFromFile(temp)
        val id = java.util.UUID.randomUUID().toString()
        check(temp.renameTo(File(dir, id)))
        context.getSharedPreferences("font_names", 0).edit().putString(id, name).apply()
        id
    } finally {
        temp.delete()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeRow(
    title: String, value: Int, min: Int, max: Int, step: Int, unit: String = "%",
    preview: (Int) -> Unit = {}, automatic: Boolean = false, save: (Int) -> Unit,
) {
    var draft by remember(value) { mutableIntStateOf(value) }
    var touched by remember(value) { mutableStateOf(false) }
    val accent by androidx.compose.animation.animateColorAsState(
        if (automatic) Qs.colors.secondaryLabel else Qs.colors.action, label = "rangeTint")
    val rail = Qs.colors.label.copy(.11f)
    val manualHint = if (automatic) stringResource(R.string.manual_gap_hint) else null
    val haptic = LocalHapticFeedback.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    fun adjust(delta: Int) {
        // An automatic gap can sit between two manual stops (for example 29 dp).
        val remainder = (draft - min) % step
        val next = (draft + when {
            remainder == 0 -> delta
            delta < 0 -> -remainder
            else -> step - remainder
        }).coerceIn(min, max)
        if (draft == next) return
        draft = next
        preview(next)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        save(next)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 6.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = if (automatic) accent else Qs.colors.label, fontSize = 16.sp)
            Text(draft.toString() + unit, color = accent, fontSize = 15.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AdjustButton("−", title, draft > min) { adjust(-step) }
            app.qsmusic.core.designsystem.component.QsLevelBar(value = draft.toFloat(), valueRange = min.toFloat()..max.toFloat(),
                steps = (max - min) / step - 1, onValueChange = {
                val next = (min + ((it - min) / step).roundToInt() * step).coerceIn(min, max)
                if (draft != next) {
                    touched = true
                    draft = next
                    preview(next)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }, onValueChangeFinished = {
                if (touched) save(draft)
                touched = false
            },
                modifier = Modifier.weight(1f).semantics { contentDescription = listOfNotNull(title, manualHint).joinToString(", ") },
                color = accent, rail = rail)
            AdjustButton("+", title, draft < max) { adjust(step) }
        }
    }
}

@Composable
private fun AdjustButton(symbol: String, title: String, enabled: Boolean, click: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = "$title $symbol" }
        .clickable(enabled = enabled, role = Role.Button, onClick = click), contentAlignment = Alignment.Center) {
        Text(symbol, fontSize = 21.sp, color = Qs.colors.label.copy(if (enabled) .78f else .22f))
    }
}

@Composable
private fun LyricSample(options: DisplayOptions, size: Int, gap: Float, alignment: LyricAlignment) {
    val accent = Qs.colors.action
    val align = when (alignment) {
        LyricAlignment.Start -> TextAlign.Start
        LyricAlignment.Center -> TextAlign.Center
        LyricAlignment.End -> TextAlign.End
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(190.dp).background(Brush.linearGradient(listOf(
        lerp(Color.Black, accent, .45f), Color(0xFF171723)
    ))).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val width = maxWidth.coerceAtMost(280.dp)
        val reach = when {
            alignment == LyricAlignment.Center -> .85f
            (alignment == LyricAlignment.Start) == (options.tilt >= 0) -> .72f
            else -> 1f
        }
        val drop = width * reach * kotlin.math.sin(kotlin.math.abs(options.tilt) * Math.PI / 180).toFloat()
        val fit = ((maxHeight - drop - 24.dp).value / (4 * 36f * size / 100 * density.fontScale + 6 * gap))
            .coerceIn(.12f, .58f)
        Column(Modifier.width(width).padding(bottom = drop),
            verticalArrangement = Arrangement.spacedBy((2 * gap * fit).dp)) {
            listOf("Morning Light", "Across the river", "听见风的声音", "Through the trees").forEachIndexed { index, line ->
                Text(line, Modifier.fillMaxWidth().graphicsLayer {
                    rotationZ = options.angle(index / 3f)
                    transformOrigin = TransformOrigin(options.lyricPivot, .5f)
                }, color = Color.White.copy(if (index == 1) 1f else .62f),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, textAlign = align,
                    fontSize = (size * .29f * fit).sp, lineHeight = (size * .36f * fit).sp,
                    scope = "lyrics", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LyricLayoutRows(
    style: PlayerStyle, draft: PlayerStyle, globalSize: Int, vm: SettingsViewModel, preview: (PlayerStyle) -> Unit,
) {
    SettingAnchor("scale") {
        RangeRow(stringResource(R.string.player_style_size), style.lyricSize, PlayerStyle.sizes.first,
            PlayerStyle.sizes.last, PlayerStyle.sizes.step, preview = { preview(draft.copy(lyricSize = it)) }) { size ->
            vm.customize { it.copy(player = it.player.copy(lyricSize = size)) }
        }
    }
    SettingsDivider(false)
    val gapLabel = stringResource(R.string.player_style_gap)
    SettingAnchor("adaptive") {
        SettingsSwitchRow(stringResource(R.string.lyric_adaptive_gap), draft.adaptiveLyricGap,
            { on -> vm.customize { it.copy(player = it.player.copy(adaptiveLyricGap = on)) } })
    }
    SettingsDivider(false)
    // Keep the same slider mounted. The animated thumb follows the scaled gap until
    // an edit takes over. Save manual mode and the new value in one transaction.
    val source = if (draft.adaptiveLyricGap) draft else style
    SettingAnchor("gap") {
        RangeRow(gapLabel, source.lyricGapDp(globalSize), 4, 72, 2, " dp",
            preview = { preview(draft.copy(lineGap = it / 2, adaptiveLyricGap = false)) },
            automatic = draft.adaptiveLyricGap) { gap ->
            vm.customize { it.copy(player = it.player.copy(lineGap = gap / 2, adaptiveLyricGap = false)) }
        }
    }
}

@Composable
fun LyricsSettings(
    padding: PaddingValues,
    back: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
    initialTab: Int = 0,
    effectsSample: @Composable (AppSettings) -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val style = settings.personalization.player
    val display = settings.personalization.display
    val words = stringArrayResource(R.array.display_options)
    var draft by remember(display) { mutableStateOf(display) }
    var layout by remember(style) { mutableStateOf(style) }
    fun change(block: (PlayerStyle) -> PlayerStyle) {
        vm.customize { it.copy(player = block(it.player)) }
    }
    EditorPage(UiText.Lyrics(), padding, back,
        listOf(stringResource(R.string.lyric_layout), words[24], stringResource(R.string.lyric_display)), initial = initialTab.coerceIn(0, 2),
        preview = { tab ->
            if (tab == 2) effectsSample(settings)
            else LyricSample(draft, layout.lyricSize, layout.lyricGapDp(display.size) / 2f, settings.lyricAlignment)
        }) { tab ->
        if (tab == 2) {
            SettingsGroup(title = stringResource(R.string.lyrics_motion_group)) {
                SettingAnchor("effects") {
                    SettingsSwitchRow(stringResource(app.qsmusic.core.data.R.string.lyric_effects), settings.lyricEffects, vm::setLyricEffects)
                }
                SettingsDivider(false)
                SettingAnchor("sweep") {
                    SettingsSwitchRow(stringResource(app.qsmusic.core.data.R.string.lyric_sweep), settings.lyricSweep, vm::setLyricSweep)
                }
                SettingsDivider(false)
                SettingAnchor("rebound") {
                    SettingsSwitchRow(stringResource(app.qsmusic.core.data.R.string.lyric_rebound), settings.lyricRebound, vm::setLyricRebound)
                }
                SettingsDivider(false)
                SettingAnchor("letters") {
                    SettingsSwitchRow(stringResource(R.string.player_letters), settings.letterLyrics, vm::setLetterLyrics)
                }
            }
            SettingsGroup(title = stringResource(R.string.lyrics_content_group)) {
                SettingAnchor("translation") {
                    SettingsSwitchRow(UiText.ShowTranslation(), settings.showTranslation, vm::setShowTranslation)
                }
                SettingsDivider(false)
                SettingAnchor("scriptTarget") {
                    val targets = stringArrayResource(R.array.lyric_script_targets)
                    SettingsMenuRow(stringResource(R.string.lyric_script_target), settings.lyricScriptTarget,
                        app.qsmusic.core.model.LyricScriptTarget.entries, { targets[it.ordinal] }, vm::setLyricScriptTarget)
                }
                SettingsDivider(false)
                SettingAnchor("inline") {
                    SettingsSwitchRow(UiText.ShowLyricsUnderSongTitle(), settings.inlineLyric, vm::setInlineLyric)
                }
                SettingsDivider(false)
                SettingAnchor("inlineDust") {
                    SettingsSwitchRow(stringResource(R.string.inline_lyric_dust), settings.inlineLyricDust, vm::setInlineLyricDust)
                }
            }
            SettingsGroup(title = stringResource(R.string.lyrics_controls_group)) {
                SettingAnchor("lyricOptions") {
                    SettingsSwitchRow(stringResource(R.string.show_lyric_options), settings.showLyricOptions,
                        vm::setShowLyricOptions)
                }
                SettingsDivider(false)
                SettingAnchor("openLyrics") {
                    SettingsSwitchRow(UiText.OpenPlayerWithLyrics(), settings.showLyricsByDefault, vm::setShowLyricsByDefault)
                }
                SettingsDivider(false)
                SettingAnchor("browse") {
                    SettingsSwitchRow(stringResource(R.string.lyrics_scroll_hide_controls),
                        settings.hideControlsOnLyricScroll, vm::setHideControlsOnLyricScroll)
                }
                SettingsDivider(false)
                SettingAnchor("pause") {
                    SettingsSwitchRow(stringResource(R.string.lyric_hide_paused), style.hidePausedLyricControls, { hide ->
                        change { it.copy(hidePausedLyricControls = hide) }
                    })
                }
            }
        } else SettingsGroup {
            when (tab) {
                0 -> {
                    LyricLayoutRows(style, layout, display.size, vm) { layout = it }
                    SettingsDivider(false)
                    SettingAnchor("alignment") {
                        SettingsMenuRow(UiText.LyricsAlignment(), settings.lyricAlignment, LyricAlignment.entries, { it.label }, vm::setLyricAlignment)
                    }
                }
                1 -> {
                    SettingAnchor("tilt") {
                        RangeRow(words[24], display.tilt, -12, 12, 1, "°", { draft = draft.copy(tilt = it) }) { v -> vm.display { it.copy(tilt = v) } }
                    }
                    SettingAnchor("start") {
                        RangeRow(words[25], display.start, 0, 90, 5, preview = { draft = draft.copy(start = it) }) { v -> vm.display { it.copy(start = v) } }
                    }
                    SettingAnchor("curve") {
                        RangeRow(words[26], display.curve, 25, 300, 25, preview = { draft = draft.copy(curve = it) }) { v -> vm.display { it.copy(curve = v) } }
                    }
                }
            }
            SettingsDivider(false)
            TextButton(onClick = {
                if (tab == 0) {
                    change { it.copy(lineGap = PlayerStyle.DEFAULT_HALF_GAP, lyricSize = PlayerStyle.DEFAULT_SCALE, adaptiveLyricGap = true) }
                    vm.setLyricAlignment(LyricAlignment.Start)
                } else vm.display { it.copy(tilt = 0, start = 30, curve = 100) }
            }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(words[27], color = Qs.colors.action) }
        }
    }
}

@Composable
fun FontSettings(padding: PaddingValues, back: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val options = settings.personalization.display
    val playerStyle = settings.personalization.player
    var layout by remember(playerStyle) { mutableStateOf(playerStyle) }
    var sample by remember(options) { mutableStateOf(options) }
    val labels = stringArrayResource(R.array.display_options)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf("titles") }
    var importScope by rememberSaveable { mutableStateOf("global") }
    var chinese by rememberSaveable { mutableStateOf(true) }
    var showPages by rememberSaveable { mutableStateOf(false) }
    val pages = linkedMapOf(
        "global" to labels[4], "lyrics" to UiText.Lyrics(), "titles" to labels[29],
        "home" to UiText.Home(), "platforms" to UiText.Platforms(), "library" to UiText.Library(),
        "search" to UiText.Search(), "me" to UiText.Me(), "playlist" to UiText.Playlist(),
        "artist" to UiText.Artists(), "artistSongs" to UiText.Artists() + " · " + UiText.Songs(),
        "album" to UiText.Album(), "tracks" to UiText.Songs(), "bili/up" to "Bilibili UP",
        "search/platform" to UiText.SearchResults(), "search/recognize" to UiText.IdentifyMusic(),
        "daily/archives" to UiText.DailyPlatformPicks(), "daily/archive" to labels[38],
        "stats" to UiText.ListeningStats(), "downloads" to UiText.Downloads(),
        "settings" to UiText.Settings(), "settings/display" to labels[0], "settings/effects" to labels[11], "settings/effects/lyrics" to UiText.Lyrics(),
        "settings/personalize" to stringResource(R.string.personalize_title),
        "settings/player-style" to stringResource(R.string.player_style_title),
        "settings/playback" to stringResource(R.string.audio_settings),
        "settings/floating_lyrics" to labels[31], "settings/eq" to labels[35],
        "settings/offline" to UiText.CacheAndDownloads(), "settings/priority" to labels[34],
        "settings/hidden" to UiText.PlaylistOrderAndVisibility(), "settings/feedback" to labels[32],
        "settings/logs" to UiText.Logs(), "settings/about" to UiText.About(),
        "settings/about/disclaimer" to labels[33], "settings/platform" to UiText.Source(),
    ).apply {
        for (key in listOf("netease", "spotify", "apple", "qq", "kugou", "youtube", "bilibili", "qishui")) {
            val brand = key.replaceFirstChar { it.uppercase() }
            put(key + "/login", brand + " · " + labels[37])
            put(when (key) {
                "netease" -> "settings/netease"
                "bilibili" -> "bilibili/settings"
                else -> key + "/account"
            }, brand + " · " + labels[36])
        }
    }
    fun selectFace(id: String, east: Boolean, key: String) {
        vm.display {
            val old = it.fonts[key] ?: FontPair()
            val next = if (east) old.copy(chinese = id) else old.copy(latin = id)
            it.copy(fonts = if (next == FontPair()) it.fonts - key else it.fonts + (key to next))
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { importFace(context, uri) }.onSuccess { revision++; selectFace(it, chinese, importScope) }
                .onFailure { app.qsmusic.core.model.PhoneNotices.show(labels[10], app.qsmusic.core.model.PhoneNotices.Kind.Error) }
        }
    }
    EditorPage(labels[0], padding, back, stringArrayResource(R.array.editor_sections).slice(7..9)) { tab ->
        val target = when (tab) { 0 -> "global"; 1 -> "lyrics"; else -> page }
        val key = if (target == "titles" || tab != 2) target else "title/" + target
        val pair = options.fonts[key] ?: FontPair()
        val names = remember(revision, target, labels[9], labels[29]) {
            val list = linkedMapOf("" to when {
                tab == 0 -> UiText.SystemDefault()
                key.startsWith("title/") -> labels[29]
                else -> labels[9]
            })
            if (tab != 0) list["system"] = UiText.SystemDefault()
            list.putAll(mapOf("sans" to "Sans Serif", "serif" to "Serif", "mono" to "Monospace", "script" to "Cursive"))
            context.getSharedPreferences("font_names", 0).all.forEach { (id, label) ->
                if (File(context.filesDir, "fonts/" + id).isFile) list[id] = label.toString()
            }
            list
        }
        SettingsGroup {
            if (tab == 2) {
                SettingsRow(labels[28], value = pages[target], onClick = { showPages = true })
                SettingsDivider(false)
            }
            val accent = Qs.colors.action
            val ratio = (sample.size.toFloat() / options.size) *
                (if (options.uiDensity == app.qsmusic.core.model.UiDensityMode.Custom) sample.scale.toFloat() / options.scale else 1f) *
                (if (tab == 1) layout.lyricSize / 100f else 1f)
            CompositionLocalProvider(app.qsmusic.core.designsystem.theme.LocalDisplay provides sample) {
                Column(Modifier.fillMaxWidth().background(accent.copy(.065f))
                    .padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Text(if (tab == 2) pages[target] ?: labels[29] else "聆听晨光", color = Qs.colors.label,
                        fontSize = (23f * ratio).sp, lineHeight = (30f * ratio).sp, scope = key,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (tab == 1) Spacer(Modifier.height(layout.lyricGapDp(options.size).dp))
                    Text("Morning Light  ·  晨光  07:26", color = Qs.colors.label.copy(.72f),
                        fontSize = (16f * ratio).sp, lineHeight = (23f * ratio).sp, scope = key,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            for (east in listOf(true, false)) {
                if (!east) SettingsDivider(false)
                SettingsMenuRow(if (east) labels[6] else labels[7], if (east) pair.chinese else pair.latin,
                    names.keys.toList() + "+", { if (it == "+") labels[8] else names[it] ?: UiText.SystemDefault() },
                    { id ->
                        if (id == "+") {
                            chinese = east
                            importScope = key
                            picker.launch(arrayOf("*/*"))
                        } else selectFace(id, east, key)
                    })
            }
        }
        if (tab == 1) SettingsGroup {
            LyricLayoutRows(playerStyle, layout, options.size, vm) { layout = it }
        }
        if (tab == 0) SettingsGroup {
            SettingAnchor("zoom") {
                val names = stringArrayResource(R.array.ui_density_modes)
                SettingsMenuRow(
                    stringResource(R.string.ui_density), options.uiDensity,
                    app.qsmusic.core.model.UiDensityMode.entries, { names[it.ordinal] },
                    { mode -> vm.display { it.copy(densityMode = mode) } },
                )
            }
            val reduced = app.qsmusic.core.designsystem.component.rememberReducedMotion()
            androidx.compose.animation.AnimatedVisibility(
                visible = options.uiDensity == app.qsmusic.core.model.UiDensityMode.Custom,
                enter = if (reduced) androidx.compose.animation.EnterTransition.None else
                    androidx.compose.animation.expandVertically(expandFrom = Alignment.Top) + androidx.compose.animation.fadeIn(),
                exit = if (reduced) androidx.compose.animation.ExitTransition.None else
                    androidx.compose.animation.shrinkVertically(shrinkTowards = Alignment.Top) + androidx.compose.animation.fadeOut(),
            ) {
                Column {
                    SettingsDivider(false)
                    RangeRow(labels[2], options.scale, 85, 120, 5, preview = { sample = sample.copy(scale = it) }) { v ->
                        vm.display { it.copy(scale = v) }
                    }
                }
            }
        }
        if (tab == 0) SettingsGroup {
            SettingAnchor("size") {
                RangeRow(labels[1], options.size, 80, 140, 5, preview = { sample = sample.copy(size = it) }) { v -> vm.display { it.copy(size = v) } }
            }
            SettingAnchor("weight") {
                RangeRow(labels[3], options.weight, -300, 300, 50, "", preview = { sample = sample.copy(weight = it) }) { v -> vm.display { it.copy(weight = v) } }
            }
            SettingsDivider(false)
            TextButton(onClick = { vm.display { it.copy(size = 100, weight = 0) } }, modifier = Modifier.fillMaxWidth()) {
                Text(labels[27], color = Qs.colors.action)
            }
        } else if (pair != FontPair()) {
            TextButton(onClick = { vm.display { it.copy(fonts = it.fonts - key) } }, modifier = Modifier.fillMaxWidth()) {
                Text(labels[27], color = Qs.colors.action)
            }
        }
    }
    if (showPages) QsGlasmioSheet(labels[28], { showPages = false }) {
        var query by rememberSaveable { mutableStateOf("") }
        val entries = pages.entries.filter { it.key != "global" && it.key != "lyrics" &&
            it.value.contains(query.trim(), ignoreCase = true) }
        androidx.compose.foundation.text.BasicTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
            cursorBrush = SolidColor(Qs.colors.action),
            visualTransformation = app.qsmusic.core.designsystem.theme.inputFonts(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                .background(Qs.colors.label.copy(.06f), CircleShape).padding(horizontal = 16.dp, vertical = 12.dp),
            decorationBox = { field ->
                if (query.isEmpty()) Text(UiText.Search(), color = Qs.colors.secondaryLabel)
                field()
            })
        val results = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(query) { results.scrollToItem(0) }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp), state = results) {
            if (entries.isEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(UiText.NoResults(), color = Qs.colors.secondaryLabel)
                }
            }
            items(entries.size, key = { entries[it].key }) { index ->
                val item = entries[index]
                SettingsChoiceRow(item.value, page == item.key, { page = item.key; showPages = false })
            }
        }
    }
}

@Composable
private fun ReactiveSlider(selected: Int, names: List<String>, preview: (Int) -> Unit, select: (Int) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val position by animateFloatAsState(drag ?: selected.toFloat(), spring(.58f, 360f), label = "intensity")
    val feedback = LocalHapticFeedback.current
    val latest by rememberUpdatedState(select)
    val show by rememberUpdatedState(preview)
    val committed by rememberUpdatedState(selected)
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(50.dp).clip(CircleShape)
        .background(Qs.colors.label.copy(.07f)).padding(3.dp)
        .pointerInput(rtl) {
            fun update(x: Float) {
                val value = ((if (rtl) 1f - x / size.width else x / size.width) * 5f - .5f).coerceIn(0f, 4f)
                if (drag?.roundToInt() != value.roundToInt()) feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                show(value.roundToInt())
                drag = value
            }
            detectHorizontalDragGestures(onDragStart = { update(it.x) },
                onDragEnd = { drag?.let { latest(it.roundToInt()) }; drag = null },
                onDragCancel = { show(committed); drag = null }) { change, _ -> change.consume(); update(change.position.x) }
        }) {
        val width = maxWidth / 5
        val accent = Qs.colors.action
        Box(Modifier.offset(x = width * position).width(width).fillMaxHeight()
            .graphicsLayer { scaleX = if (drag != null) 1.08f else 1f }.background(accent, CircleShape))
        Row {
            names.forEachIndexed { i, name ->
                val tint = lerp(Qs.colors.label, if (accent.luminance() > .36f) Color.Black else Color.White,
                    (1f - kotlin.math.abs(position - i)).coerceIn(0f, 1f))
                Column(Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = name }.selectable(selected == i, role = Role.RadioButton) {
                    feedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    select(i)
                }, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(i.toString(), color = tint, fontSize = 15.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

@Composable
fun MotionSettings(padding: PaddingValues, back: () -> Unit, preview: @Composable (DisplayOptions, Boolean) -> Unit,
    vm: SettingsViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val o = settings.personalization.display
    val words = stringArrayResource(R.array.display_options)
    val backgrounds = mapOf(
        PlayerBackground.Flow to stringResource(R.string.player_style_flow),
        PlayerBackground.Still to stringResource(R.string.player_style_still),
        PlayerBackground.Accent to stringResource(R.string.personalize_accent),
        PlayerBackground.Black to stringResource(R.string.player_style_black),
    )
    var draft by remember(o) { mutableStateOf(o) }
    EditorPage(words[11], padding, back, stringArrayResource(R.array.editor_sections).slice(10..11),
        preview = {
            Box(Modifier.fillMaxWidth().height(134.dp)) {
                when (settings.personalization.player.background) {
                    PlayerBackground.Black -> Box(Modifier.fillMaxSize().background(Color.Black))
                    PlayerBackground.Accent -> Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(lerp(Color.Black, Qs.colors.accent, .52f), Color.Black))))
                    else -> preview(draft, settings.personalization.player.background == PlayerBackground.Flow)
                }
            }
        }) { tab ->
        SettingsGroup {
            SettingAnchor("background") {
                SettingsMenuRow(stringResource(R.string.player_style_background), settings.personalization.player.background,
                    PlayerBackground.entries, { backgrounds.getValue(it) },
                    { mode -> vm.customize { it.copy(player = it.player.copy(background = mode)) } })
            }
            SettingsDivider(false)
            when (tab) {
                0 -> {
                    val levels = listOf(UiText.Off()) + words.slice(12..15)
                    Row(Modifier.padding(horizontal = 16.dp).padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text("Audio Reactive Background", Modifier.weight(1f, fill = false), fontSize = 14.sp, color = Qs.colors.label)
                            InfoButton("Audio Reactive Background", stringResource(R.string.reactive_info))
                        }
                        Text(levels[draft.intensity], Modifier.widthIn(max = 96.dp), color = Qs.colors.label,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    ReactiveSlider(o.intensity, levels, { level -> draft = draft.copy(intensity = level) }) { v ->
                        vm.display { it.copy(intensity = v) }
                    }
                    SettingsDivider(false)
                    SettingAnchor("zoomArt") {
                        RangeRow(words[16], o.zoom, 0, 200, 10, preview = { draft = draft.copy(zoom = it) }) { v -> vm.display { it.copy(zoom = v) } }
                    }
                    SettingAnchor("light") {
                        RangeRow(words[17], o.light, 0, 200, 10, preview = { draft = draft.copy(light = it) }) { v -> vm.display { it.copy(light = v) } }
                    }
                    SettingAnchor("response") {
                        RangeRow(words[18], o.response, 25, 200, 25, preview = { draft = draft.copy(response = it) }) { v -> vm.display { it.copy(response = v) } }
                    }
                }
                1 -> {
                    SettingAnchor("speed") {
                        RangeRow(words[20], o.speed, 0, 200, 10, preview = { draft = draft.copy(speed = it) }) { v -> vm.display { it.copy(speed = v) } }
                    }
                    SettingAnchor("drift") {
                        RangeRow(words[21], o.drift, 0, 150, 10, preview = { draft = draft.copy(drift = it) }) { v -> vm.display { it.copy(drift = v) } }
                    }
                    SettingAnchor("breath") {
                        RangeRow(words[22], o.breathing, 0, 200, 10, preview = { draft = draft.copy(breathing = it) }) { v -> vm.display { it.copy(breathing = v) } }
                    }
                    SettingsDivider(false)
                    SettingAnchor("reverse") {
                        SettingsSwitchRow(words[23], o.reverse, { v -> vm.display { it.copy(reverse = v) } })
                    }
                }
            }
            SettingsDivider(false)
            TextButton(onClick = { vm.display {
                val defaults = DisplayOptions()
                when (tab) {
                    0 -> it.copy(intensity = defaults.intensity, zoom = defaults.zoom, light = defaults.light, response = defaults.response)
                    else -> it.copy(speed = defaults.speed, drift = defaults.drift, breathing = defaults.breathing, reverse = defaults.reverse)
                }
            } }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text(words[27], color = Qs.colors.action) }
        }
    }
}
