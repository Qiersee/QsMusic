package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    EditorPage(stringResource(R.string.personalize_title), contentPadding, onBack, sections.take(4), initial = initialTab.coerceIn(0, 3)) { tab ->
        if (tab == 0) {
            SettingsGroup {
                AccentPreview(track?.coverUrl)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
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
                            if (selected) Box(Modifier.size(42.dp).border(2.dp, color, CircleShape))
                            Box(Modifier.size(32.dp).background(color, CircleShape))
                        }
                    }
                }
                SettingsDivider(false)
                SettingsRow(UiText.CustomTimer(), value = if (custom) "#" + prefs.accent else null, onClick = { editing = true })
                SettingsDivider(false)
                SettingsChoiceRow(stringResource(R.string.personalize_cover), prefs.accent == Personalization.COVER,
                    { select(Personalization.COVER) })
            }
            SettingsGroup {
                SettingsMenuRow(UiText.DarkMode(), settings.themeMode, ThemeMode.entries, { it.label },
                    viewModel::setThemeMode, icon = R.drawable.pref_appearance)
                SettingsDivider(false)
                val glass = androidx.compose.ui.res.stringArrayResource(R.array.glass_levels)
                SettingsMenuRow(stringResource(R.string.glass_transparency), settings.glassLevel,
                    glass.indices.toList(), { glass[it] }, viewModel::setGlassLevel)
            }
        }
        if (tab == 0) ThemeActions(prefs, viewModel)
        if (tab == 1) SettingsGroup {
            SettingsMenuRow(stringResource(R.string.surface_material), settings.miniMaterial, NavBarMaterial.entries,
                { it.label }, viewModel::setMiniMaterial)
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
                        tint = if (shown) Qs.colors.accent else Qs.colors.secondaryLabel)
                    Text(label, Modifier.weight(1f).padding(horizontal = 10.dp),
                        color = if (shown) Qs.colors.label else Qs.colors.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    QsSwitch(shown)
                }
            }
            SettingsDivider(false)
            TextButton(onClick = { viewModel.customize { it.copy(mini = MiniControls()) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.accent)
            }
        }
        if (tab == 2) SettingsGroup {
            SettingsMenuRow(UiText.NavigationBar(), settings.navStyle, NavStyle.entries, { it.label }, viewModel::setNavStyle)
            SettingsDivider(false)
            SettingsMenuRow(stringResource(R.string.surface_material), settings.navBarMaterial, NavBarMaterial.entries,
                { it.label }, viewModel::setNavBarMaterial)
            SettingsDivider(false)
            SettingsMenuRow(UiText.TapActiveTabAgain(), settings.tabReselect, TabReselect.entries, { it.label }, viewModel::setTabReselect)
        }
        if (tab == 2) SettingsGroup {
            SettingsMenuRow(sections[13], prefs.startup, prefs.visibleTabs, { it.title() }, { start ->
                viewModel.customize { if (start in it.visibleTabs) it.copy(startup = start) else it }
            })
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
                        tint = if (shown) Qs.colors.accent else Qs.colors.secondaryLabel)
                    Text(tab.title(), Modifier.weight(1f).padding(horizontal = 10.dp),
                        color = if (shown) Qs.colors.label else Qs.colors.secondaryLabel,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    QsSwitch(shown, Modifier.graphicsLayer { alpha = if (permanent) .45f else 1f })
                }
            }
            SettingsDivider(false)
            TextButton(onClick = { viewModel.customize { it.copy(tabs = NavigationTab.entries, hiddenTabs = emptySet(), startup = NavigationTab.Home) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.accent)
            }
        }
        if (tab == 3) {
            val zh = androidx.compose.ui.platform.LocalContext.current.resources.configuration.locales[0].language == "zh"
            SettingsGroup(title = if (zh) "首页外观" else "Home appearance") {
                val options = listOf(
                    app.qsmusic.core.model.HomeTheme.System to (if (zh) "跟随全局" else "Follow app"),
                    app.qsmusic.core.model.HomeTheme.Light to (if (zh) "浅色" else "Light"),
                    app.qsmusic.core.model.HomeTheme.Dark to (if (zh) "深色" else "Dark"),
                )
                options.forEachIndexed { idx, (mode, label) ->
                    if (idx > 0) SettingsDivider(false)
                    SettingsChoiceRow(label, prefs.homeTheme == mode, onClick = {
                        viewModel.customize { it.copy(homeTheme = mode) }
                    })
                }
            }
            SettingsGroup(title = stringResource(R.string.personalize_layout)) {
                SectionEditor(prefs, viewModel::customize)
                SettingsDivider(false)
                TextButton(onClick = { viewModel.customize { it.copy(order = HomeSection.entries, hidden = emptySet()) } },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                    Text(stringResource(R.string.personalize_reset), color = Qs.colors.accent)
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
    fun hsv(value: String) = FloatArray(3).also { android.graphics.Color.colorToHSV(value.swatch().toArgb(), it) }
    var hex by rememberSaveable { mutableStateOf(initial) }
    var channels by rememberSaveable { mutableStateOf(hsv(initial)) }
    val color = Color.hsv(channels[0], channels[1], channels[2])
    QsGlasmioSheet(stringResource(R.string.personalize_accent), close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(44.dp).background(color, CircleShape)
                    .border(1.dp, Qs.colors.label.copy(.16f), CircleShape))
                androidx.compose.foundation.text.BasicTextField(hex, { value ->
                    val input = value.trim().removePrefix("#").uppercase()
                    if (input.length <= 6 && input.all { it in "0123456789ABCDEF" }) {
                        hex = input
                        if (input.length == 6) channels = hsv(input)
                    }
                }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    cursorBrush = SolidColor(Qs.colors.accent),
                    modifier = Modifier.weight(1f).semantics { contentDescription = "#RRGGBB" }
                        .background(Qs.colors.label.copy(.065f), RoundedCornerShape(14.dp)).padding(14.dp),
                    decorationBox = { field -> Row { Text("# ", color = Qs.colors.secondaryLabel); field() } })
                TextButton(enabled = hex.length == 6, onClick = { save(hex) }) {
                    Text(UiText.Save(), color = Qs.colors.label.copy(if (hex.length == 6) 1f else .35f))
                }
            }
            Spacer(Modifier.height(10.dp))
            val rails = listOf(
                (0..6).map { Color.hsv(it * 60f, 1f, 1f) },
                listOf(Color.White, Color.hsv(channels[0], 1f, 1f)),
                listOf(Color.Black, Color.hsv(channels[0], channels[1], 1f)),
            )
            rails.forEachIndexed { i, colors ->
                val max = if (i == 0) 360f else 1f
                val state = remember { SliderState(channels[i] / max) }
                SideEffect { state.value = channels[i] / max }
                val label = stringResource(R.string.surface_hsv).split('|')[i]
                Slider(state = state, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                    onValueChange = { v ->
                        val next = channels.copyOf().also { it[i] = v * max }
                        channels = next
                        hex = "%06X".format(Color.hsv(next[0], next[1], next[2]).toArgb() and 0xFFFFFF)
                    }, thumb = {
                        Box(Modifier.size(28.dp).background(color, CircleShape).border(3.dp, Color.White, CircleShape)
                            .border(1.dp, Color.Black.copy(.18f), CircleShape))
                    }, track = {
                        val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
                        Box(Modifier.fillMaxWidth().height(18.dp)
                            .background(Brush.horizontalGradient(if (rtl) colors.reversed() else colors), CircleShape))
                    })
            }
        }
    }
}

@Composable
private fun AccentPreview(artwork: String?) {
    val accent by androidx.compose.animation.animateColorAsState(Qs.colors.accent, label = "accentSample")
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.horizontalGradient(listOf(accent.copy(.09f), accent.copy(.26f))))
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.personalize_accent), color = accent, fontSize = 13.sp)
            Text("QsMusic", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Qs.colors.label,
                modifier = Modifier.padding(vertical = 3.dp))
            Box(Modifier.size(96.dp, 5.dp).background(accent.copy(.2f), CircleShape)) {
                Box(Modifier.size(60.dp, 5.dp).background(accent, CircleShape))
            }
        }
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterStart) {
            Canvas(Modifier.size(64.dp).align(Alignment.CenterEnd)) {
                val r = size.minDimension / 2
                drawCircle(Brush.sweepGradient(listOf(Color.Black, Color.DarkGray, Color.Black, Color.DarkGray, Color.Black)))
                repeat(10) { drawCircle(Color.White.copy(.13f), r * (.46f + .05f * it), style = Stroke(1f)) }
                drawCircle(accent, r * .4f)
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
                color = if (visible) Qs.colors.label else Qs.colors.secondaryLabel,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            QsSwitch(visible, Modifier.graphicsLayer { alpha = if (enabled) 1f else .5f })
        }
    }
    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        row(HomeSection.Today)
        Spacer(Modifier.width(48.dp))
    }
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
                    val accent = Qs.colors.accent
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
            SettingsSwitchRow(stringResource(R.string.compact_cover), style.compactCover,
                { value -> update { it.copy(compactCover = value) } })
            SettingsDivider(false)
            SettingsSwitchRow(androidx.compose.ui.res.stringArrayResource(R.array.listening_options)[2],
                settings.splitPlayer, viewModel::setSplitPlayer)
            SettingsDivider(withIcon = false)
            SettingsRow(androidx.compose.ui.res.stringArrayResource(R.array.display_options)[11], onClick = { onEffects(false) })
            SettingsDivider(false)
            SettingsSwitchRow(stringResource(R.string.player_style_shrink), style.shrink,
                { value -> update { it.copy(shrink = value) } })
            SettingsDivider(false)
            SettingsSwitchRow(UiText.AnimatedArtwork(), settings.animatedArtwork, viewModel::setAnimatedArtwork)
            SettingsDivider(false)
            SettingsRow(UiText.Lyrics(), onClick = { onEffects(true) })
        }
        if (tab == 1) SettingsGroup(title = stringResource(R.string.player_style_buttons)) {
            SettingsSwitchRow(stringResource(R.string.player_style_volume), style.volume,
                { value -> update { it.copy(volume = value) } })
            SettingsDivider(false)
            SortableRows(style.actions, { action, shift -> update { it.move(action, shift) } }) { action ->
                val (icon, label) = when (action) {
                    PlayerAction.Lyrics -> Icons.drawable.ic_lyrics to UiText.Lyrics()
                    PlayerAction.Tools -> Icons.drawable.ic_tools to UiText.Tools()
                    PlayerAction.Queue -> Icons.drawable.ic_queue to UiText.Queue()
                }
                Icon(painterResource(icon), null, Modifier.padding(start = 16.dp).size(22.dp), tint = Qs.colors.accent)
                Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), color = Qs.colors.label)
            }
            SettingsDivider(false)
            TextButton(onClick = { update { it.copy(actions = PlayerAction.entries, volume = true) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) {
                Text(stringResource(R.string.personalize_reset), color = Qs.colors.accent)
            }
        }
    }
}
