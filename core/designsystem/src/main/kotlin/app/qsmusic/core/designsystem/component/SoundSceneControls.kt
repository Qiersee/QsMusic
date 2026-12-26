package app.qsmusic.core.designsystem.component

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.qsmusic.core.designsystem.theme.QsColorContrast
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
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

private val presets = listOf(R.string.scene_room, R.string.scene_hall, R.string.scene_air,
    R.string.scene_echo, R.string.scene_warm, R.string.scene_clear)
private val shapes = listOf("9754321", "2479765", "1358753", "9216123", "9865421", "1245689")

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
    demo: Boolean = false,
) {
    QsGlasmioSheet(stringResource(R.string.scene_title), dismiss,
        titleAction = { SceneMasterSwitch(scenes, save) }) {
        Box(Modifier.fillMaxWidth().heightIn(max = 478.dp).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)) {
            SoundSceneControls(scenes, save, preview, demo = demo)
        }
    }
}

@Composable
fun SoundSceneControls(
    scenes: SoundScenes,
    save: (SoundScenes) -> Unit,
    preview: (SoundScenes?) -> Unit,
    panelTint: Color = Qs.colors.background,
    demo: Boolean = false,
) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val bus = SoundTarget.entries[index]
    val labels = listOf(stringResource(R.string.scene_mix), stringResource(R.string.scene_vocal),
        stringResource(R.string.scene_backing))
    var drag by remember(scenes.trackKey) { mutableStateOf<SoundScenes?>(null) }
    var released by remember(scenes.trackKey) { mutableStateOf<SoundScenes?>(null) }
    // Keep the last drag sample on screen while DataStore acknowledges it.
    LaunchedEffect(scenes, released) {
        if (released?.get(bus) == scenes[bus]) released = null
    }
    val state = (drag ?: released)?.let { scenes.with(bus, it[bus]) } ?: scenes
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
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.scene_preset), color = color.secondaryLabel,
                fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SoundPreset.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { item ->
                            val selected = scene.preset == item
                            val ink = if (selected) color.onSelected else color.label
                            val shape = RoundedCornerShape(16.dp)
                            Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 70.dp).clip(shape)
                                .background(if (selected) color.selectedSurface else color.fill)
                                .qsFocusRing(shape)
                                .selectable(selected, role = Role.RadioButton) {
                                    commit(scene.copy(preset = item, enabled = true))
                                }.padding(horizontal = 3.dp, vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                                Canvas(Modifier.size(34.dp, 20.dp)) {
                                    shapes[item.ordinal].forEachIndexed { i, height ->
                                        val x = (i + .5f) * size.width / 7f
                                        val delta = height.digitToInt() * size.height / 21f
                                        drawLine(ink.copy(alpha = if (selected) 1f else .60f),
                                            Offset(x, center.y - delta), Offset(x, center.y + delta),
                                            2.3.dp.toPx(), StrokeCap.Round)
                                    }
                                }
                                Text(stringResource(presets[item.ordinal]), fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = TextAlign.Center, color = ink)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 18.dp)) {
                Text(intensity, Modifier.weight(1f), color = color.label, fontSize = 15.sp)
                Text("${scene.amount}%", color = color.label, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            QsLevelBar(scene.amount.toFloat(), { value ->
                val next = state.with(bus, scene.copy(amount = value.roundToInt(), enabled = true))
                drag = next
                preview(next)
            }, Modifier.fillMaxWidth().semantics { contentDescription = intensity },
                valueRange = 0f..100f, onValueChangeFinished = {
                    drag?.let { released = it; save(it) }
                    drag = null
                })
        }
        if (demo || scenes.trackKey != null) {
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
