package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.*
import kotlin.math.roundToInt

private val presets = listOf("", "ED7215", "009980", "007AFF", "7954DC", "C43F91")
private fun String.swatch() = Color(0xFF000000.toInt() or ifEmpty { "FA2D48" }.toInt(16))

@Composable
fun PersonalizationScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    track: Track?,
    initialTab: Int = 0,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val prefs = settings.personalization
    val custom = prefs.accent !in presets && prefs.accent != Personalization.COVER
    var editing by rememberSaveable { mutableStateOf(false) }
    fun select(color: String) = viewModel.customize { it.copy(accent = color) }

    val sections = androidx.compose.ui.res.stringArrayResource(R.array.editor_sections)
    EditorPage(stringResource(R.string.personalize_title), contentPadding, onBack, sections.take(4) + UiText.Playlist(), initial = initialTab.coerceIn(0, 4)) { tab ->
        if (tab == 0) {
            SettingsGroup {
                AccentPreview(track?.coverUrl)
                Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    presets.forEach { code ->
                        val selected = prefs.accent == code
                        val name = code.ifEmpty { UiText.Default() }
                        Box(
                            Modifier.weight(1f).height(48.dp).clip(CircleShape)
                                .semantics { contentDescription = name }
                                .selectable(selected, role = Role.RadioButton) { select(code) },
                            contentAlignment = Alignment.Center,
                        ) {
                            val color = code.swatch()
                            val checkTint = app.qsmusic.core.designsystem.theme.QsColorContrast.pickReadableOnColor(color)
                            if (selected) Box(Modifier.size(42.dp).border(2.dp, Qs.colors.outline, CircleShape))
                            Box(
                                Modifier.size(32.dp).background(color, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        painterResource(Icons.drawable.ic_check),
                                        contentDescription = null,
                                        tint = checkTint,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsDivider(false)
                SettingsRow(UiText.CustomTimer(), value = if (custom) "#" + prefs.accent else null, onClick = { editing = true })
                SettingsDivider(false)
                SettingsChoiceRow(stringResource(R.string.personalize_cover), prefs.accent == Personalization.COVER,
                    { select(Personalization.COVER) }, showUnselected = true)
            }
            SettingsGroup {
                SettingAnchor("dark") {
                    SettingsMenuRow(UiText.DarkMode(), settings.themeMode, ThemeMode.entries, { it.label },
                        viewModel::setThemeMode)
                }
                SettingsDivider(false)
                SettingAnchor("soft") {
                    SettingsSwitchRow(stringResource(R.string.soften_dark_accent), prefs.softenDarkAccent,
                        { enabled -> viewModel.customize { it.copy(softenDarkAccent = enabled) } })
                }
                SettingsDivider(false)
                SettingAnchor("playing") {
                    SettingsSwitchRow(stringResource(R.string.highlight_track_row), prefs.highlightTrackRow,
                        { enabled -> viewModel.customize { it.copy(highlightTrackRow = enabled) } })
                }
                SettingsDivider(false)
                val glass = androidx.compose.ui.res.stringArrayResource(R.array.glass_levels)
                SettingAnchor("glass") {
                    SettingsMenuRow(stringResource(R.string.glass_transparency), settings.glassLevel,
                        glass.indices.toList(), { glass[it] }, viewModel::setGlassLevel)
                }
            }
        }
        if (tab == 0) ThemeActions(prefs, viewModel)
        if (tab == 1) SettingsGroup {
            SettingAnchor("mini") {
                SettingsMenuRow(stringResource(R.string.surface_material), settings.miniMaterial, NavBarMaterial.entries,
                    { it.label }, viewModel::setMiniMaterial)
            }
            SettingsDivider(false)
            SortableRows(prefs.mini.order, { action, shift ->
                viewModel.customize { it.copy(mini = it.mini.move(action, shift)) }
            }) { action ->
                val shown = action !in prefs.mini.hidden
                val (label, icon) = when (action) {
                    MiniAction.Previous -> UiText.PreviousSong() to Icons.drawable.ic_previous
                    MiniAction.PlayPause -> (UiText.Play() + " / " + UiText.Pause()) to Icons.drawable.ic_play
                    MiniAction.Next -> UiText.NextSong() to Icons.drawable.ic_next
                }
                Row(Modifier.weight(1f).fillMaxHeight().toggleable(shown, role = Role.Switch) { show ->
                    viewModel.customize {
                        val hidden = it.mini.hidden
                        it.copy(mini = it.mini.copy(hidden = if (show) hidden - action else hidden + action))
                    }
                }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(icon), null, Modifier.size(20.dp),
                        tint = if (shown) Qs.colors.action else Qs.colors.secondaryLabel)
                    Text(label, Modifier.weight(1f).padding(horizontal = 10.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                        color = if (shown) Qs.colors.label else Qs.colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    QsSwitch(shown)
                }
            }
            SettingsDivider(false)
            TextButton(onClick = { viewModel.customize { it.copy(mini = MiniControls()) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.action)
            }
        }
        if (tab == 2) SettingsGroup {
            SettingAnchor("nav") {
                SettingsMenuRow(UiText.NavigationBar(), settings.navStyle, NavStyle.entries, { it.label }, viewModel::setNavStyle)
            }
            SettingsDivider(false)
            SettingAnchor("bar") {
                SettingsMenuRow(stringResource(R.string.surface_material), settings.navBarMaterial, NavBarMaterial.entries,
                    { it.label }, viewModel::setNavBarMaterial)
            }
            SettingsDivider(false)
            SettingAnchor("retap") {
                SettingsMenuRow(UiText.TapActiveTabAgain(), settings.tabReselect, TabReselect.entries, { it.label }, viewModel::setTabReselect)
            }
        }
        if (tab == 2) SettingsGroup {
            SettingAnchor("startup") {
                SettingsMenuRow(sections[13], prefs.startup, prefs.visibleTabs, { it.title() }, { start ->
                    viewModel.customize { if (start in it.visibleTabs) it.copy(startup = start) else it }
                })
            }
            SettingsDivider(false)
            SortableRows(prefs.tabs, { tab, shift -> viewModel.customize { it.moveTab(tab, shift) } }) { tab ->
                val permanent = tab == NavigationTab.Me
                val shown = permanent || tab !in prefs.hiddenTabs
                Row(Modifier.weight(1f).fillMaxHeight().toggleable(shown, enabled = !permanent, role = Role.Switch) { show ->
                    viewModel.customize { it.showTab(tab, show) }
                }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val icon = when (tab) {
                        NavigationTab.Home -> Icons.drawable.ic_home
                        NavigationTab.Platforms -> Icons.drawable.ic_grid
                        NavigationTab.Library -> Icons.drawable.ic_library
                        NavigationTab.Search -> Icons.drawable.ic_search
                        NavigationTab.Me -> Icons.drawable.ic_person
                    }
                    Icon(painterResource(icon), null, Modifier.size(20.dp),
                        tint = if (shown) Qs.colors.action else Qs.colors.secondaryLabel)
                    Text(tab.title(), Modifier.weight(1f).padding(horizontal = 10.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                        color = if (shown) Qs.colors.label else Qs.colors.secondaryLabel,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    QsSwitch(shown, Modifier.graphicsLayer { alpha = if (permanent) .45f else 1f })
                }
            }
            SettingsDivider(false)
            TextButton(onClick = { viewModel.customize { it.copy(tabs = NavigationTab.entries, hiddenTabs = emptySet(), startup = NavigationTab.Home) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.action)
            }
        }
        if (tab == 3 || tab == 4) {
            val home = tab == 3
            val selectedTheme = if (home) prefs.homeTheme else prefs.playlistTheme
            SettingsGroup(title = if (home) UiText.HomeAppearance() else stringResource(R.string.playlist_appearance)) {
                val options = listOf(
                    app.qsmusic.core.model.HomeTheme.System to (UiText.FollowApp()),
                    app.qsmusic.core.model.HomeTheme.Light to (UiText.Light()),
                    app.qsmusic.core.model.HomeTheme.Dark to (UiText.Dark()),
                )
                options.forEachIndexed { idx, (mode, label) ->
                    if (idx > 0) SettingsDivider(false)
                    SettingsChoiceRow(label, selectedTheme == mode, onClick = {
                        viewModel.customize { if (home) it.copy(homeTheme = mode) else it.copy(playlistTheme = mode) }
                    })
                }
            }
            if (home) SettingsGroup {
                SettingsSwitchRow(stringResource(Icons.string.light_roam_motion), prefs.lightRoamMotion,
                    { enabled -> viewModel.customize { it.copy(lightRoamMotion = enabled) } })
            }
            if (home) SettingsGroup(title = stringResource(R.string.personalize_layout)) {
                SectionEditor(prefs, viewModel::customize)
                SettingsDivider(false)
                TextButton(onClick = { viewModel.customize { it.copy(order = HomeSection.entries, hidden = emptySet()) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                    Text(stringResource(R.string.personalize_reset), color = Qs.colors.action)
                }
            }
        }
    }
    if (editing) {
        val initial = if (custom || prefs.accent in presets.drop(1)) prefs.accent else "%06X".format(Qs.colors.accent.toArgb() and 0xFFFFFF)
        AccentSheet(initial, { editing = false }) { select(it); editing = false }
    }
}

@Composable
private fun AccentSheet(initial: String, close: () -> Unit, save: (String) -> Unit) {
    ColorPickerSheet(stringResource(R.string.personalize_accent), initial.swatch().toArgb(), false, close) {
        save(swatchHex(it))
    }
}

@Composable
private fun AccentPreview(artwork: String?) {
    val actionColor by androidx.compose.animation.animateColorAsState(Qs.colors.action, label = "accentSample")
    val brandColor = Qs.colors.controlTint
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(Qs.colors.selectedSurface.copy(alpha = 0.55f), Qs.colors.selectedSurface)))
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.personalize_accent), color = Qs.colors.onSelected, fontSize = 13.sp)
            Text("QsMusic", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Qs.colors.label,
                modifier = Modifier.padding(vertical = 3.dp))
            Box(Modifier.size(96.dp, 5.dp).background(actionColor.copy(alpha = 0.22f), CircleShape)) {
                Box(Modifier.size(60.dp, 5.dp).background(actionColor, CircleShape))
            }
        }
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterStart) {
            Canvas(Modifier.size(64.dp).align(Alignment.CenterEnd)) {
                val r = size.minDimension / 2
                drawCircle(Brush.sweepGradient(listOf(Color.Black, Color.DarkGray, Color.Black, Color.DarkGray, Color.Black)))
                repeat(10) { drawCircle(Color.White.copy(.13f), r * (.46f + .05f * it), style = Stroke(1f)) }
                drawCircle(brandColor, r * .4f)
                drawCircle(Color.Black, r * .075f)
            }
            if (!artwork.isNullOrBlank()) Artwork(artwork, 56.dp)
        }
    }
}

@Composable
private fun SectionEditor(prefs: Personalization, change: ((Personalization) -> Personalization) -> Unit) {
    val row: @Composable RowScope.(HomeSection) -> Unit = { section ->
        val visible = section !in prefs.hidden
        val enabled = !visible || prefs.visible.size > 1
        Row(Modifier.weight(1f).fillMaxHeight().toggleable(visible, enabled, Role.Switch) { show ->
            change { it.show(section, show) }
        }.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title(), Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                color = if (visible) Qs.colors.label else Qs.colors.secondaryLabel,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            QsSwitch(visible, Modifier.graphicsLayer { alpha = if (enabled) 1f else .5f })
        }
    }
    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        row(HomeSection.Today)
        Spacer(Modifier.width(48.dp))
    }
    SettingsDivider(false)
    SortableRows(prefs.order.drop(1), { section, shift -> change { it.move(section, shift) } }, row)
}

@Composable
private fun <T : Any> SortableRows(rows: List<T>, move: (T, Int) -> Unit, content: @Composable RowScope.(T) -> Unit) {
    val up = stringResource(R.string.personalize_up)
    val down = stringResource(R.string.personalize_down)
    val height = 54.dp
    var dragging by remember { mutableStateOf<T?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { height.toPx() }
    val divider = Qs.colors.separator.copy(alpha = .5f)
    val delta = (offset / step).roundToInt()
    val order = dragging?.let { item -> rows.toMutableList().apply {
        val from = indexOf(item)
        add((from + delta).coerceIn(indices), removeAt(from))
    } } ?: rows
    rows.forEachIndexed { index, section ->
        key(section) {
            val active = dragging == section
            Row(
                Modifier.fillMaxWidth().height(height).zIndex(if (active) 1f else 0f)
                    .graphicsLayer { translationY = if (active) offset else (order.indexOf(section) - index) * step }
                    .background(if (active) Qs.colors.secondaryBackground else Color.Transparent)
                    .drawBehind {
                        if (!active && index > 0 && dragging == null) {
                            val start = 16.dp.toPx()
                            val rtl = layoutDirection == LayoutDirection.Rtl
                            drawLine(divider, androidx.compose.ui.geometry.Offset(if (rtl) 0f else start, 0f),
                                androidx.compose.ui.geometry.Offset(if (rtl) size.width - start else size.width, 0f),
                                .5.dp.toPx())
                        }
                    }
                    .semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction(up) { move(section, -1); true })
                            if (index < rows.lastIndex) add(CustomAccessibilityAction(down) { move(section, 1); true })
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                content(section)
                Icon(painterResource(Icons.drawable.ic_drag), null,
                    Modifier.size(48.dp).pointerInput(rows, step) {
                        detectDragGestures(
                            onDragStart = { offset = 0f; dragging = section },
                            onDragCancel = { dragging = null },
                            onDragEnd = {
                                val shift = (offset / step).roundToInt()
                                dragging = null
                                if (shift != 0) move(section, shift)
                            },
                        ) { event, distance ->
                            event.consume()
                            offset = (offset + distance.y).coerceIn(-index * step, (rows.lastIndex - index) * step)
                        }
                    }.padding(13.dp), tint = Qs.colors.secondaryLabel)
            }
        }
    }
}

@Composable
fun PlayerStyleScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    cover: String?,
    onEffects: (Boolean) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val style = settings.personalization.player
    fun update(block: (PlayerStyle) -> PlayerStyle) {
        viewModel.customize { it.copy(player = block(it.player)) }
    }
    val tabs = androidx.compose.ui.res.stringArrayResource(R.array.editor_sections)
    EditorPage(stringResource(R.string.player_style_title), contentPadding, onBack, listOf(tabs[4], tabs[6])) { tab ->
        if (tab == 0) SettingsGroup {
            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(ArtworkShape.Square, ArtworkShape.Rounded, ArtworkShape.Soft, ArtworkShape.Circle).forEach { option ->
                    val (radius, name) = when (option) {
                        ArtworkShape.Square -> 0.dp to R.string.player_style_square
                        ArtworkShape.Rounded -> 3.dp to R.string.player_style_rounded
                        ArtworkShape.Soft -> 8.dp to R.string.player_style_soft
                        ArtworkShape.Circle -> 26.dp to R.string.player_style_circle
                    }
                    val label = stringResource(name)
                    val accent = Qs.colors.action
                    val selected = option == style.shape
                    val outline by androidx.compose.animation.animateColorAsState(
                        if (selected) accent else Color.Transparent, label = "artworkOutline")
                    Box(Modifier.weight(1f).height(68.dp).semantics { contentDescription = label }
                        .selectable(selected, role = Role.RadioButton) { update { it.copy(shape = option) } },
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(60.dp).border(2.dp, outline, RoundedCornerShape(radius + 4.dp)))
                        if (!cover.isNullOrBlank()) Artwork(cover, 52.dp, corner = radius)
                        else Canvas(Modifier.size(52.dp).clip(RoundedCornerShape(radius))) {
                            drawRect(Brush.linearGradient(listOf(accent, Color(0xFF261A51))))
                            val r = size.minDimension
                            val focus = androidx.compose.ui.geometry.Offset(.72f * r, .76f * r)
                            repeat(7) { drawCircle(Color.White.copy(.55f), (.18f + it * .094f) * r, focus, style = Stroke(1.dp.toPx())) }
                            drawCircle(Color.White, r * .07f, focus)
                        }
                    }
                }
            }
            SettingsDivider(false)
            SettingAnchor("showPlayingFrom") {
                SettingsSwitchRow(stringResource(R.string.player_header_0), style.showPlayingFrom,
                    { value -> update { it.copy(showPlayingFrom = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("showLyricsSource") {
                SettingsSwitchRow(stringResource(R.string.player_header_1), style.showLyricsSource,
                    { value -> update { it.copy(showLyricsSource = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("dimPlayerControls") {
                SettingsSwitchRow(stringResource(R.string.player_header_2), style.dimPlayerControls,
                    { value -> update { it.copy(dimPlayerControls = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("compact") {
                SettingsSwitchRow(stringResource(R.string.compact_cover), style.compactCover,
                    { value -> update { it.copy(compactCover = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("split") {
                SettingsSwitchRow(androidx.compose.ui.res.stringArrayResource(R.array.listening_options)[2],
                    settings.splitPlayer, viewModel::setSplitPlayer)
            }
            SettingsDivider(withIcon = false)
            SettingsRow(androidx.compose.ui.res.stringArrayResource(R.array.display_options)[11], onClick = { onEffects(false) })
            SettingsDivider(false)
            SettingAnchor("shrink") {
                SettingsSwitchRow(stringResource(R.string.player_style_shrink), style.shrink,
                    { value -> update { it.copy(shrink = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("blur") {
                SettingsSwitchRow(stringResource(R.string.track_blur), style.trackBlur,
                    { value -> update { it.copy(trackBlur = value) } })
            }
            SettingsDivider(false)
            SettingAnchor("video") {
                SettingsSwitchRow(UiText.AnimatedArtwork(), settings.animatedArtwork, viewModel::setAnimatedArtwork)
            }
            SettingsDivider(false)
            SettingsRow(UiText.Lyrics(), onClick = { onEffects(true) })
        }
        if (tab == 1) SettingsGroup(title = stringResource(R.string.player_style_buttons)) {
            SettingAnchor("volumeBar") {
                SettingsSwitchRow(stringResource(R.string.player_style_volume), style.volume,
                    { value -> update { it.copy(volume = value) } })
            }
            SettingsDivider(false)
            SortableRows(style.actions, { action, shift -> update { it.move(action, shift) } }) { action ->
                val (icon, label) = when (action) {
                    PlayerAction.Lyrics -> Icons.drawable.ic_lyrics to UiText.Lyrics()
                    PlayerAction.Tools -> Icons.drawable.ic_tools to UiText.Tools()
                    PlayerAction.Queue -> Icons.drawable.ic_queue to UiText.Queue()
                }
                Icon(painterResource(icon), null, Modifier.padding(start = 16.dp).size(22.dp), tint = Qs.colors.action)
                Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), color = Qs.colors.label)
            }
            SettingsDivider(false)
            TextButton(onClick = { update { it.copy(actions = PlayerAction.entries, volume = true) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.action)
            }
        }
    }
}
