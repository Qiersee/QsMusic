package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.qsmusic.core.designsystem.theme.QsColorContrast
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.*
import kotlin.math.roundToInt

private val presets = SoundPreset.entries.associateWith { preset -> when (preset) {
    SoundPreset.Room -> R.string.scene_room to R.drawable.ic_scene_room
    SoundPreset.Hall -> R.string.scene_hall to R.drawable.ic_scene_hall
    SoundPreset.Air -> R.string.scene_air to R.drawable.ic_scene_air
    SoundPreset.Echo -> R.string.scene_echo to R.drawable.ic_scene_echo
    SoundPreset.Warm -> R.string.scene_warm to R.drawable.ic_scene_warm
    SoundPreset.Clear -> R.string.scene_clear to R.drawable.ic_scene_clear
    SoundPreset.Bass -> R.string.scene_bass to R.drawable.ic_scene_bass
    SoundPreset.Presence -> R.string.scene_presence to R.drawable.ic_scene_presence
    SoundPreset.Close -> R.string.scene_close to R.drawable.ic_scene_close
    SoundPreset.Soft -> R.string.scene_soft to R.drawable.ic_scene_soft
    SoundPreset.Surround -> R.string.scene_surround to R.drawable.ic_scene_surround
    SoundPreset.Chorus -> R.string.scene_chorus to R.drawable.ic_scene_chorus
    SoundPreset.Live -> R.string.scene_live to R.drawable.ic_scene_live
    SoundPreset.Vinyl -> R.string.scene_vinyl to R.drawable.ic_scene_vinyl
    SoundPreset.Tape -> R.string.scene_tape to R.drawable.ic_scene_tape
    SoundPreset.LoFi -> R.string.scene_lofi to R.drawable.ic_scene_lofi
} }

@Composable
private fun sceneOffTrack() = if (Qs.colors.isDark) Color.White.copy(alpha = .18f) else Color.Black.copy(alpha = .13f)

@Composable
fun SceneMasterSwitch(scenes: SoundScenes, save: (SoundScenes) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val label = stringResource(R.string.scene_master)
    Box(Modifier.size(48.dp).qsFocusRing(RoundedCornerShape(16.dp))
        .semantics { contentDescription = label }
        .toggleable(scenes.enabled, interaction, indication = null, role = Role.Switch) {
            save(scenes.master(it))
        }, contentAlignment = Alignment.Center) {
        QsSwitch(scenes.enabled, pressed = interaction, offTrack = sceneOffTrack(), whiteThumb = true)
    }
}

@Composable
fun SoundSceneSheet(
    scenes: SoundScenes,
    dismiss: () -> Unit,
    save: (SoundScenes) -> Unit,
    preview: (SoundScenes?) -> Unit = {},
) {
    QsGlasmioSheet(stringResource(R.string.scene_title), dismiss,
        titleAction = { SceneMasterSwitch(scenes, save) }) {
        Box(Modifier.fillMaxWidth().heightIn(max = 478.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)) {
            SoundSceneControls(scenes, save, preview)
        }
    }
}

@Composable
fun SoundSceneControls(
    scenes: SoundScenes,
    save: (SoundScenes) -> Unit,
    preview: (SoundScenes?) -> Unit,
    panelTint: Color = Qs.colors.background,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val bus = SoundTarget.entries[index]
    val labels = listOf(stringResource(R.string.scene_mix), stringResource(R.string.scene_vocal),
        stringResource(R.string.scene_backing))
    var drag by remember(scenes.trackKey) { mutableStateOf<SoundScenes?>(null) }
    var released by remember(scenes.trackKey) { mutableStateOf<SoundScenes?>(null) }
    // Keep the last drag sample on screen while DataStore acknowledges it.
    LaunchedEffect(scenes, released) {
        if (released?.let { it[bus] == scenes[bus] && it.strength == scenes.strength && it.speedPercent == scenes.speedPercent } == true) released = null
    }
    val state = (drag ?: released)?.let {
        val base = scenes.copy(speedPercent = it.speedPercent)
        if (scenes.combined) base.copy(strength = it.strength) else base.with(bus, it[bus])
    } ?: scenes
    val scene = state[bus]
    val color = Qs.colors
    val intensity = stringResource(R.string.scene_intensity)
    fun commit(next: SoundScene) {
        drag = null
        released = null
        save(state.with(bus, next))
    }
    DisposableEffect(scenes.trackKey) {
        onDispose { if (drag != null) preview(null) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Use the same cover-derived surface as the glass below. Soften only the fill, not the label.
        val selected = remember(panelTint, color.isDark) {
            lerp(panelTint, if (color.isDark) Color.White else Color.Black, if (color.isDark) .23f else .12f)
        }
        val selectedInk = remember(selected, color.label) {
            QsColorContrast.solveReadableForeground(color.label, listOf(selected), color.isDark,
                QsColorContrast.pickReadableOnColor(selected))
        }
        QsSegmentedControl(listOf(stringResource(R.string.scene_recipes), stringResource(R.string.scene_manual)),
            if (state.combined) 0 else 1, selected, selectedInk, pressFeedback = false) { next ->
            drag = null
            released = null
            preview(null)
            save(state.copy(combined = next == 0))
        }
        if (state.combined) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.scene_mix), color = color.secondaryLabel,
                    fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
                key(state.trackKey, state.recipe) {
                    CompareOriginal(state.trackKey, state.activeMix || state.speedActive)
                }
            }
            RecipeGrid(state) { preset ->
                drag = null
                released = null
                save(state.copy(recipe = preset, speedPercent = null))
            }

        } else {
            QsSegmentedControl(labels, index, selected, selectedInk, pressFeedback = false) {
                drag?.let(save)
                drag = null
                released = null
                index = it
            }
            Column(Modifier.fillMaxWidth().qsDepthTransition(1f, bus)) {
                SettingsSwitchRow(stringResource(R.string.scene_title),
                    scene.enabled, { commit(scene.copy(enabled = it)) },
                    Modifier.background(color.fill, RoundedCornerShape(16.dp)), offTrack = sceneOffTrack(), whiteThumb = true)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.scene_preset), color = color.secondaryLabel,
                        fontSize = 13.sp, modifier = Modifier.weight(1f).padding(start = 4.dp))
                    key(scenes.trackKey, state.enabled) {
                        CompareOriginal(state.trackKey, state.activeMix || state.hasStems || state.speedActive)
                    }
                }
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoundPreset.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { item ->
                                var tap by remember { mutableIntStateOf(0) }
                                val selected = scene.preset == item
                                val ink = if (selected) color.onSelected else color.label
                                val shape = RoundedCornerShape(16.dp)
                                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 62.dp).clip(shape)
                                    .background(if (selected) color.selectedSurface else color.fill)
                                    .qsFocusRing(shape)
                                    .selectable(selected, interactionSource = null, indication = null, role = Role.RadioButton) {
                                        tap++
                                        if (!selected || !scene.enabled) commit(scene.copy(preset = item, enabled = true))
                                    }.padding(horizontal = 3.dp, vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                                    val (label, icon) = presets.getValue(item)
                                    PresetIcon(icon, ink.copy(alpha = if (selected) 1f else .8f), tap)
                                    Text(stringResource(label), fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        textAlign = TextAlign.Center, color = ink)
                                }
                            }
                        }
                    }
                }
            }
        }
        val value = if (state.combined) state.strength else scene.amount
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(intensity, Modifier.weight(1f), color = color.label, fontSize = 15.sp)
                Text("${value}%", color = color.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            QsLevelBar(value.toFloat(), { level ->
                val next = if (state.combined) state.copy(strength = level.roundToInt())
                    else state.with(bus, scene.copy(amount = level.roundToInt(), enabled = true))
                drag = next
                preview(next)
            }, Modifier.fillMaxWidth().semantics { contentDescription = intensity },
                valueRange = 0f..100f, onValueChangeFinished = {
                    drag?.let { released = it; save(it) }
                    drag = null
                })
        }
        if (state.speedSupported) {
            val speedLabel = stringResource(R.string.scene_speed)
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    Text(speedLabel, Modifier.weight(1f), color = color.label, fontSize = 15.sp)
                    Text("${state.speed}×", color = color.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                QsLevelBar(state.speed, { value ->
                    val next = state.copy(speedPercent = (value * 100).roundToInt().coerceIn(50, 200))
                    drag = next
                    preview(next)
                }, Modifier.fillMaxWidth().semantics { contentDescription = speedLabel },
                    valueRange = .5f..2f, steps = 29, onValueChangeFinished = {
                        drag?.let { released = it; save(it) }
                        drag = null
                    })
                SettingsSwitchRow(stringResource(R.string.scene_follow_pitch), state.pitchFollowsSpeed,
                    { save(state.copy(pitchFollowsSpeed = it)) },
                    Modifier.background(color.fill, RoundedCornerShape(16.dp)), offTrack = sceneOffTrack(), whiteThumb = true)
            }
        } else {
            Text(stringResource(R.string.scene_external), color = color.secondaryLabel,
                fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (scenes.trackKey != null) {
            Text(stringResource(R.string.scene_scope), color = color.secondaryLabel,
                fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
            QsSegmentedControl(
                listOf(stringResource(R.string.scene_global), stringResource(R.string.scene_track)),
                state.scope.ordinal, selected, selectedInk, pressFeedback = false,
            ) { save(state.copy(scope = SceneScope.entries[it])) }
            SettingsSwitchRow(stringResource(R.string.scene_remember), state.rememberTrack,
                { save(state.copy(rememberTrack = it)) },
                Modifier.background(color.fill, RoundedCornerShape(16.dp)),
                offTrack = sceneOffTrack(), whiteThumb = true)
        }
    }
}

@Composable
private fun CompareOriginal(track: String?, enabled: Boolean) {
    val token = remember(track) { SceneComparison(track) }
    var held by remember { mutableStateOf(false) }
    var timed by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(token) {
        resumed = true
        onPauseOrDispose {
            resumed = false
            held = false
            timed = false
            token.stop()
        }
    }
    LaunchedEffect(timed) {
        if (timed) {
            kotlinx.coroutines.delay(3000)
            timed = false
        }
    }
    val active = enabled && resumed && (held || timed)
    DisposableEffect(active, token) {
        if (active) token.start()
        onDispose { token.stop() }
    }
    val color = Qs.colors
    val action = stringResource(R.string.scene_compare)
    val shape = RoundedCornerShape(50)
    Box(Modifier.heightIn(min = 48.dp).widthIn(max = 190.dp)
        .qsFocusRing(shape)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (!enabled) disabled()
            else onClick(action) { timed = !timed; true }
        }
        .onFocusChanged { if (!it.isFocused) held = false }
        .onPreviewKeyEvent {
            if (!enabled || it.key !in listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionCenter)) false
            else {
                timed = false
                held = it.type == KeyEventType.KeyDown
                true
            }
        }
        .focusable(enabled)
        .pointerInput(enabled, resumed) {
            if (enabled && resumed) detectTapGestures(onPress = {
                timed = false
                held = true
                try { tryAwaitRelease() } finally { held = false }
            })
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.background(if (active) color.selectedSurface else color.fill, shape)
            .padding(horizontal = 14.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            // Reserve the longer label so the hit area stays still during a hold.
            for (original in listOf(false, true)) {
                val shown = original == active
                Text(stringResource(if (original) R.string.scene_original else R.string.scene_hold),
                    modifier = if (shown) Modifier else Modifier.clearAndSetSemantics {},
                    color = when {
                        !shown -> Color.Transparent
                        active -> color.onSelected
                        enabled -> color.label
                        else -> color.secondaryLabel
                    }, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun RecipeGrid(state: SoundScenes, select: (MixPreset) -> Unit) {
    val color = Qs.colors
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MixPreset.entries.chunked(2).forEach { group ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in group) {
                    val (name, icon) = when (preset) {
                        MixPreset.ShortVideo -> R.string.scene_video to R.drawable.ic_scene_video
                        MixPreset.Slowed -> R.string.scene_slowed to R.drawable.ic_scene_slowed
                        MixPreset.SpedUp -> R.string.scene_faster to R.drawable.ic_scene_faster
                        MixPreset.DeepBass -> R.string.scene_deep to R.drawable.ic_scene_deep
                    }
                    var tap by remember { mutableIntStateOf(0) }
                    val on = state.recipe == preset
                    val ink = if (on) color.onSelected else color.label
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 76.dp).clip(shape)
                        .background(if (on) color.selectedSurface else color.fill)
                        .qsFocusRing(shape).selectable(on, interactionSource = null, indication = null, role = Role.RadioButton) {
                            tap++
                            if (!on) select(preset)
                        }
                        .padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                        PresetIcon(icon, ink, tap)
                        val shown = if (on) state.speed else preset.rate
                        val rate = if (shown == 1f) "" else "  ${shown}×"
                        Text(stringResource(name) + rate, fontSize = 14.sp, textAlign = TextAlign.Center,
                            color = ink, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}
