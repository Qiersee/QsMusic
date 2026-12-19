package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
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

    val isPresetColor = settings.floatingLyricColor in FLOATING_LYRIC_COLORS
    var customPickerOpen by remember { mutableStateOf(!isPresetColor) }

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

    SettingsPage("悬浮歌词", contentPadding, onBack) {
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
                    text = "这一句是悬浮歌词预览",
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
                        text = "Floating lyrics live preview",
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
                title = "启用悬浮歌词",
                checked = settings.desktopLyrics,
                onCheckedChange = { want ->
                    if (want && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                        Toast.makeText(context, "请先授予「悬浮窗」权限", Toast.LENGTH_SHORT).show()
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    } else {
                        viewModel.setDesktopLyrics(want)
                    }
                },
            )
            SettingsDivider(withIcon = false)
            SettingsSwitchRow("固定位置", settings.desktopLyricsLocked, viewModel::setDesktopLyricsLocked)
        }

        SettingsGroup(title = "外观") {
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
                    Text("文字颜色", style = MaterialTheme.typography.bodyLarge, color = Qs.colors.label)
                    Text(
                        String.format("#%06X", 0xFFFFFF and settings.floatingLyricColor),
                        style = MaterialTheme.typography.labelMedium,
                        color = Qs.colors.secondaryLabel,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FLOATING_LYRIC_COLORS.forEach { argb ->
                        val selected = settings.floatingLyricColor == argb && !customPickerOpen
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(if (selected) Qs.colors.accent.copy(alpha = 0.22f) else Color.Transparent)
                                .clickable {
                                    customPickerOpen = false
                                    viewModel.setFloatingLyricColor(argb)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (selected) 2.dp else 0.8.dp,
                                        color = if (selected) Qs.colors.accent else Qs.colors.separator,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                    val customSelected = customPickerOpen || !isPresetColor
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (customSelected) Qs.colors.accent.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable { customPickerOpen = !customPickerOpen },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.sweepGradient(
                                        listOf(
                                            Color.Red,
                                            Color.Yellow,
                                            Color.Green,
                                            Color.Cyan,
                                            Color.Blue,
                                            Color.Magenta,
                                            Color.Red,
                                        ),
                                    ),
                                )
                                .border(
                                    width = if (customSelected) 2.dp else 0.8.dp,
                                    color = if (customSelected) Qs.colors.accent else Qs.colors.separator,
                                    shape = CircleShape,
                                ),
                        )
                    }
                }

                AnimatedVisibility(
                    visible = customPickerOpen,
                    enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                    exit = fadeOut(tween(140)) + shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 500f)),
                ) {
                    CustomColorPalette(
                        currentArgb = settings.floatingLyricColor,
                        onColorChange = viewModel::setFloatingLyricColor,
                    )
                }
            }
            SettingsDivider(withIcon = false)
            SettingsMenuRow(
                "对齐方式",
                settings.floatingLyricAlign,
                LyricAlignment.entries,
                { it.label },
                viewModel::setFloatingLyricAlign,
            )
            SettingsDivider(withIcon = false)
            SettingsSwitchRow("字体阴影", settings.floatingLyricShadow, viewModel::setFloatingLyricShadow)
            AnimatedVisibility(
                visible = settings.floatingLyricShadow,
                enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 500f)),
            ) {
                EffectColorRow(
                    label = "阴影颜色",
                    selectedArgb = settings.floatingLyricShadowColor,
                    onSelect = viewModel::setFloatingLyricShadowColor,
                )
            }
            SettingsDivider(withIcon = false)
            SettingsSwitchRow("字体描边", settings.floatingLyricStroke, viewModel::setFloatingLyricStroke)
            AnimatedVisibility(
                visible = settings.floatingLyricStroke,
                enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.95f, stiffness = 500f)),
            ) {
                EffectColorRow(
                    label = "描边颜色",
                    selectedArgb = settings.floatingLyricStrokeColor,
                    onSelect = viewModel::setFloatingLyricStrokeColor,
                )
            }
        }

        SettingsGroup(title = "布局与透明度") {
            FloatingSliderRow(
                title = "背景透明度",
                valueText = "${(settings.floatingLyricBgAlpha * 100f).roundToInt()}%",
                value = settings.floatingLyricBgAlpha,
                range = 0f..1f,
                onValueChange = viewModel::setFloatingLyricBgAlpha,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = "歌词宽度",
                valueText = "${(settings.floatingLyricWidthFrac * 100f).roundToInt()}%",
                value = settings.floatingLyricWidthFrac,
                range = 0.45f..0.98f,
                onValueChange = viewModel::setFloatingLyricWidthFrac,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = "歌词字号",
                valueText = "${settings.floatingLyricFontSp.roundToInt()} sp",
                value = settings.floatingLyricFontSp,
                range = 11f..24f,
                onValueChange = viewModel::setFloatingLyricFontSp,
            )
            SettingsDivider(withIcon = false)
            FloatingSliderRow(
                title = "歌词高度",
                valueText = "${settings.floatingLyricPaddingV} dp",
                value = settings.floatingLyricPaddingV.toFloat(),
                range = 2f..22f,
                onValueChange = { viewModel.setFloatingLyricPaddingV(it.roundToInt()) },
            )
        }

        SettingsGroup {
            SettingsRow(
                title = "重置悬浮歌词",
                onClick = {
                    customPickerOpen = false
                    viewModel.resetFloatingLyrics()
                    Toast.makeText(context, "已重置位置与样式", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

@Composable
private fun CustomColorPalette(
    currentArgb: Int,
    onColorChange: (Int) -> Unit,
) {
    val hsv = remember { FloatArray(3) }
    var hue by remember {
        android.graphics.Color.colorToHSV(currentArgb, hsv)
        mutableFloatStateOf(hsv[0])
    }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }

    LaunchedEffect(currentArgb) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(currentArgb, arr)
        if (arr[1] > 0.01f) hue = arr[0]
        sat = arr[1]
        value = arr[2]
    }

    fun emit(h: Float, s: Float, v: Float) {
        val c = android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))
        onColorChange(c)
    }

    val hueGradient = remember {
        Brush.horizontalGradient(
            listOf(
                Color.Red,
                Color.Yellow,
                Color.Green,
                Color.Cyan,
                Color.Blue,
                Color.Magenta,
                Color.Red,
            ),
        )
    }
    val pureHueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Qs.colors.fill.copy(alpha = 0.65f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ColorGradientBar(
            label = "色相",
            fraction = hue / 360f,
            brush = hueGradient,
            onFraction = { f -> hue = f * 360f; emit(hue, sat, value) },
        )
        ColorGradientBar(
            label = "饱和度",
            fraction = sat,
            brush = Brush.horizontalGradient(listOf(Color.White, pureHueColor)),
            onFraction = { f -> sat = f; emit(hue, sat, value) },
        )
        ColorGradientBar(
            label = "亮度",
            fraction = value,
            brush = Brush.horizontalGradient(listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, 1f))))),
            onFraction = { f -> value = f; emit(hue, sat, value) },
        )
    }
}

@Composable
private fun ColorGradientBar(
    label: String,
    fraction: Float,
    brush: Brush,
    onFraction: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Qs.colors.secondaryLabel)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(brush)
                .border(0.6.dp, Qs.colors.separator, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        onFraction((pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        onFraction((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0.05f, 1f))
                    .height(24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .padding(end = 3.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(1.5.dp, Color.Black.copy(alpha = 0.35f), CircleShape),
                )
            }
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
                        .background(if (selected) Qs.colors.accent.copy(alpha = 0.22f) else Color.Transparent)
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
                                color = if (selected) Qs.colors.accent else Qs.colors.separator,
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
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Qs.colors.accent,
                activeTrackColor = Qs.colors.accent,
                inactiveTrackColor = Qs.colors.fill,
            ),
        )
    }
}
