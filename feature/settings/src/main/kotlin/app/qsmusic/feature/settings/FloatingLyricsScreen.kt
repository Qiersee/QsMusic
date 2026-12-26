package app.qsmusic.feature.settings

import androidx.compose.ui.semantics.*
import app.qsmusic.core.designsystem.component.rememberOverlayControl
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import app.qsmusic.core.designsystem.component.qsTap
import app.qsmusic.core.designsystem.component.qsFocusRing
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.foundation.layout.heightIn
import app.qsmusic.core.model.UiText
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsMenuRow
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.LyricAlignment
import kotlin.math.roundToInt

private val FLOATING_LYRIC_COLORS = listOf(
    0xFFFFFFFF.toInt(),
    0xFF111111.toInt(),
    0xFFFF375F.toInt(),
    0xFF38BDF8.toInt(),
    0xFF34D399.toInt(),
    0xFFFBBF24.toInt(),
    0xFFFB7299.toInt(),
    0xFFC084FC.toInt(),
)

@Composable
fun FloatingLyricsScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val overlay = rememberOverlayControl(settings.desktopLyrics) { viewModel.setDesktopLyrics(it) }

    val isPresetColor = settings.floatingLyricColor in FLOATING_LYRIC_COLORS
    var customPickerOpen by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    if (customPickerOpen) {
        ColorPickerSheet(UiText.OverlayTextColor(), settings.floatingLyricColor, true, { customPickerOpen = false }) {
            viewModel.setFloatingLyricColor(it)
            customPickerOpen = false
        }
    }

    val textColor by animateColorAsState(Color(settings.floatingLyricColor), tween(180), label = "flColor")
    val bgAlpha by animateFloatAsState(settings.floatingLyricBgAlpha, tween(160), label = "flAlpha")
    val widthFrac by animateFloatAsState(settings.floatingLyricWidthFrac, spring(dampingRatio = 0.85f, stiffness = 420f), label = "flWidth")
    val fontSp by animateFloatAsState(settings.floatingLyricFontSp, tween(140), label = "flFont")
    val padV by animateDpAsState(settings.floatingLyricPaddingV.dp, tween(140), label = "flPadV")
    val align = when (settings.floatingLyricAlign) {
        LyricAlignment.Start -> TextAlign.Start
        LyricAlignment.Center -> TextAlign.Center
        LyricAlignment.End -> TextAlign.End
    }

    SettingsPage(UiText.OverlayLyrics(), contentPadding, onBack) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(if (Qs.colors.isDark) Color(0xFF1F2430) else Color(0xFFD6DCE8))
                .padding(vertical = 22.dp, horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(widthFrac)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF121216).copy(alpha = bgAlpha))
                    .border(
                        width = 0.8.dp,
                        color = Color.White.copy(alpha = bgAlpha * 0.28f),
                        shape = RoundedCornerShape(18.dp),
                    )
                    .padding(horizontal = 16.dp, vertical = padV),
            ) {
                Text(
                    text = UiText.OverlayPreview(),
                    color = textColor,
                    fontSize = fontSp.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = align,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        shadow = if (settings.floatingLyricShadow) {
                            androidx.compose.ui.graphics.Shadow(
                                color = Color(settings.floatingLyricShadowColor),
                                offset = androidx.compose.ui.geometry.Offset(0f, 3f),
                                blurRadius = 8f,
                            )
                        } else null,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (settings.showTranslation) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = UiText.OverlayTranslationPreview(),
                        color = textColor.copy(alpha = 0.8f),
                        fontSize = (fontSp * 0.78f).coerceAtLeast(10f).sp,
                        textAlign = align,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        SettingsGroup {
            SettingsSwitchRow(
                title = UiText.OverlayEnable(),
                checked = overlay.enabled,
                subtitle = if (overlay.needsPermission) UiText.OverlayPermission() else null,
                onCheckedChange = overlay.change,
            )
            SettingsDivider(withIcon = false)
            SettingsSwitchRow(UiText.OverlayLock(), settings.desktopLyricsLocked, viewModel::setDesktopLyricsLocked)
        }

        SettingsGroup(title = UiText.Appearance()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(UiText.OverlayTextColor(), style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label)
                    Text(
                        String.format("#%06X", 0xFFFFFF and settings.floatingLyricColor),
                        style = MaterialTheme.typography.labelMedium,
                        color = Qs.colors.secondaryLabel,
                    )
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup()) {
                        FLOATING_LYRIC_COLORS.forEach { argb ->
                            val selected = settings.floatingLyricColor == argb
                            Box(Modifier.size(48.dp).qsFocusRing(CircleShape)
                                .semantics { contentDescription = String.format("#%06X", argb and 0xffffff) }
                                .selectable(selected, role = Role.RadioButton) {
                                    if (!selected) { haptic.qsTap(); viewModel.setFloatingLyricColor(argb) }
                                }, contentAlignment = Alignment.Center) {
                                Box(Modifier.size(24.dp).clip(CircleShape).background(Color(argb))
                                    .border(if (selected) 2.dp else .8.dp,
                                        if (selected) Qs.colors.onSelected else Qs.colors.separator, CircleShape))
                            }
                        }
                    }
                    Box(Modifier.size(48.dp).qsFocusRing(CircleShape)
                        .semantics { contentDescription = UiText.PickColor() }
                        .clickable(role = Role.Button) { haptic.qsTap(); customPickerOpen = true },
                        contentAlignment = Alignment.Center) {
                        Box(Modifier.size(28.dp).background(Brush.sweepGradient(listOf(Color.Red, Color.Yellow,
                            Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)), CircleShape)
                            .padding(4.dp).background(if (isPresetColor) Qs.colors.secondaryBackground
                                else Color(settings.floatingLyricColor), CircleShape))
                    }
                }
            }
            SettingsDivider(withIcon = false)
            SettingsMenuRow(
                UiText.OverlayAlign(),
                settings.floatingLyricAlign,
                LyricAlignment.entries,
                { it.label },
                viewModel::setFloatingLyricAlign,
            )
            SettingsDivider(withIcon = false)
            SettingsSwitchRow(UiText.OverlayShadow(), settings.floatingLyricShadow, viewModel::setFloatingLyricShadow)
            AnimatedVisibility(
                visible = settings.floatingLyricShadow,
                enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 500f)),
            ) {
                EffectColorRow(
                    label = UiText.OverlayShadowColor(),
                    selectedArgb = settings.floatingLyricShadowColor,
                    onSelect = viewModel::setFloatingLyricShadowColor,
                )
            }
            SettingsDivider(withIcon = false)
            SettingsSwitchRow(UiText.OverlayStroke(), settings.floatingLyricStroke, viewModel::setFloatingLyricStroke)
            AnimatedVisibility(
                visible = settings.floatingLyricStroke,
                enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 500f)),
            ) {
                EffectColorRow(
                    label = UiText.OverlayStrokeColor(),
                    selectedArgb = settings.floatingLyricStrokeColor,
                    onSelect = viewModel::setFloatingLyricStrokeColor,
                )
            }
        }

        SettingsGroup(title = UiText.OverlayLayout()) {
            FloatingSliderRow(
                title = UiText.OverlayOpacity(),
                valueText = "${(settings.floatingLyricBgAlpha * 100f).roundToInt()}%",
                value = settings.floatingLyricBgAlpha,
                range = 0f..1f,
                onValueChange = viewModel::setFloatingLyricBgAlpha,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = UiText.OverlayWidth(),
                valueText = "${(settings.floatingLyricWidthFrac * 100f).roundToInt()}%",
                value = settings.floatingLyricWidthFrac,
                range = 0.45f..0.98f,
                onValueChange = viewModel::setFloatingLyricWidthFrac,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = UiText.OverlayFont(),
                valueText = "${settings.floatingLyricFontSp.roundToInt()} sp",
                value = settings.floatingLyricFontSp,
                range = 11f..24f,
                onValueChange = viewModel::setFloatingLyricFontSp,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = UiText.OverlayHeight(),
                valueText = "${settings.floatingLyricPaddingV} dp",
                value = settings.floatingLyricPaddingV.toFloat(),
                range = 2f..22f,
                onValueChange = { viewModel.setFloatingLyricPaddingV(it.roundToInt()) },
            )
        }

        SettingsGroup(title = UiText.OverlayPlacement()) {
            val moves = listOf(
                Triple("←", UiText.NudgeLeft(), -2 to 0),
                Triple("↑", UiText.NudgeUp(), 0 to -2),
                Triple("↓", UiText.NudgeDown(), 0 to 2),
                Triple("→", UiText.NudgeRight(), 2 to 0),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                    .onPreviewKeyEvent { event ->
                        if (!event.isCtrlPressed || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val index = when (event.key) {
                            Key.DirectionLeft -> 0
                            Key.DirectionUp -> 1
                            Key.DirectionDown -> 2
                            Key.DirectionRight -> 3
                            else -> return@onPreviewKeyEvent false
                        }
                        val (x, y) = moves[index].third
                        viewModel.moveLyricsPosition(x, y)
                        true
                    },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                moves.forEach { (arrow, label, delta) ->
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                            .background(Qs.colors.fill)
                            .semantics { contentDescription = label }
                            .clickable(role = Role.Button) { viewModel.moveLyricsPosition(delta.first, delta.second) },
                        contentAlignment = Alignment.Center,
                    ) { Text(arrow, fontSize = 20.sp, color = Qs.colors.label) }
                }
            }
            SettingsDivider(withIcon = false)
            SettingsRow(title = UiText.OverlayCenter(), onClick = {
                viewModel.resetLyricsPosition()
                app.qsmusic.core.model.PhoneNotices.show(UiText.OverlayCentered(), app.qsmusic.core.model.PhoneNotices.Kind.Lyrics)
            })
        }

        SettingsGroup {
            SettingsRow(
                title = UiText.OverlayReset(),
                onClick = {
                    customPickerOpen = false
                    viewModel.resetFloatingLyrics()
                    app.qsmusic.core.model.PhoneNotices.show(UiText.OverlayResetDone(), app.qsmusic.core.model.PhoneNotices.Kind.Lyrics)
                },
            )
        }
    }
}

@Composable
private fun EffectColorRow(
    label: String,
    selectedArgb: Int,
    onSelect: (Int) -> Unit,
) {
    val swatches = listOf(
        0xFF000000.toInt(),
        0xFFFFFFFF.toInt(),
        0xFFFF375F.toInt(),
        0xFF38BDF8.toInt(),
        0xFF34D399.toInt(),
        0xFFFBBF24.toInt(),
        0xFFC084FC.toInt(),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Qs.colors.secondaryLabel)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            swatches.forEach { argb ->
                val selected = (selectedArgb and 0xFFFFFF) == (argb and 0xFFFFFF)
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(if (selected) Qs.colors.selectedSurface else Color.Transparent)
                        .clickable { onSelect(argb) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(
                                width = if (selected) 2.dp else 0.8.dp,
                                color = if (selected) Qs.colors.onSelected else Qs.colors.separator,
                                shape = CircleShape,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun FloatingSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label)
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel)
        }
        app.qsmusic.core.designsystem.component.QsLevelBar(
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = title; stateDescription = valueText },
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}
