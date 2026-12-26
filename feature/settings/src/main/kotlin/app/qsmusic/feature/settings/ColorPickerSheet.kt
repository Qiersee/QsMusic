package app.qsmusic.feature.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import app.qsmusic.core.designsystem.R as Icons
import app.qsmusic.core.designsystem.component.*
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsColorContrast
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText
import kotlin.math.roundToInt

private val palette = listOf(
    "FFFFFF", "D5D5DA", "93939C", "45454F", "15151A", "000000",
    "FFB1BC", "FFD19C", "FFE69D", "ADEAC7", "A0D4FF", "D5B8FF",
    "FA2D48", "ED7215", "E6AC00", "009980", "007AFF", "7954DC",
    "A5163C", "AD490D", "89700B", "086254", "124E90", "57297C",
)

private fun channels(rgb: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(rgb, it) }

/** All drags edit a local draft. Only Save may reach the theme or lyrics repository. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorPickerSheet(title: String, initial: Int, lyrics: Boolean, close: () -> Unit, save: (Int) -> Unit) {
    var hex by rememberSaveable { mutableStateOf(swatchHex(initial)) }
    var hsv by rememberSaveable { mutableStateOf(channels(initial)) }
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val color = Color.hsv(hsv[0], hsv[1], hsv[2])
    val haptic = LocalHapticFeedback.current
    val valid = parseSwatch(hex)
    val original = remember(initial) { swatchHex(initial) }
    val restoreLabel = UiText.RestoreOriginalColor()
    val inputError = UiText.ColorHexHint()
    fun accept(value: Int) {
        hex = swatchHex(value)
        hsv = channels(value).also { if (it[1] == 0f) it[0] = hsv[0] }
    }
    fun adjust(h: Float = hsv[0], s: Float = hsv[1], v: Float = hsv[2]) {
        hsv = floatArrayOf(h, s, v)
        hex = swatchHex(Color.hsv(h, s, v).toArgb())
    }
    QsGlasmioSheet(title, close) {
        val focus = LocalFocusManager.current
        Column(
            // Glasmio already subtracts IME insets from its window.
            Modifier.fillMaxWidth().then(if (android.os.Build.VERSION.SDK_INT < 31) Modifier.imePadding() else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val sampleShape = RoundedCornerShape(14.dp)
                Box(Modifier.size(56.dp, 48.dp).qsFocusRing(sampleShape)
                    .semantics {
                        contentDescription = restoreLabel
                        stateDescription = "#$original"
                    }
                    .clickable(enabled = hex != original, role = Role.Button) {
                        focus.clearFocus()
                        accept(initial)
                        haptic.qsTick()
                    }, contentAlignment = Alignment.Center) {
                    Row(Modifier.size(56.dp, 44.dp).clip(sampleShape)
                        .border(1.dp, Qs.colors.separator, sampleShape)) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color(initial)), contentAlignment = Alignment.Center) {
                            if (hex != original) Icon(painterResource(Icons.drawable.ic_history), null,
                                Modifier.size(16.dp), tint = QsColorContrast.pickReadableOnColor(Color(initial)))
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().background(color))
                    }
                }
                BasicTextField(
                    value = hex, onValueChange = { raw ->
                        val next = raw.trim().removePrefix("#").uppercase()
                        if (next.length <= 6 && next.all { it in "0123456789ABCDEF" }) {
                            hex = next
                            parseSwatch(next)?.let(::accept)
                        }
                    }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Qs.colors.label),
                    cursorBrush = SolidColor(Qs.colors.action),
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = "#RRGGBB"
                        if (valid == null) error(inputError)
                    }
                        .background(Qs.colors.fill, RoundedCornerShape(14.dp)).padding(12.dp),
                    decorationBox = { field -> Row { Text("# ", color = Qs.colors.secondaryLabel); field() } },
                )
                TextButton(enabled = valid != null, onClick = {
                    valid?.let { haptic.qsCommit(); save(it) }
                }) { Text(UiText.Save(), color = if (valid != null) Qs.colors.action else Qs.colors.secondaryLabel) }
            }
            if (valid == null) Text(inputError, color = Qs.colors.danger, fontSize = 13.sp)
            if (lyrics) {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                    .background(if (color.luminance() < .18f) Color(0xFFF7F7F9) else Color(0xFF141418))
                    .padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(UiText.OverlayPreview(), color = color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
            val tabs = listOf(UiText.ColorSwatches(), UiText.ColorSpectrum(), UiText.ColorSliders())
            var direction by remember { mutableFloatStateOf(1f) }
            app.qsmusic.core.designsystem.component.QsSegmentedControl(tabs, mode) { i ->
                focus.clearFocus()
                direction = if (i > mode) 1f else -1f
                mode = i
            }
            Column(Modifier.fillMaxWidth().heightIn(min = 214.dp).qsDepthTransition(direction, mode),
                verticalArrangement = Arrangement.Center) {
                if (mode == 0) {
                    Column(Modifier.selectableGroup()) {
                        palette.chunked(6).forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                row.forEach { code ->
                                    val argb = parseSwatch(code)!!
                                    val swatch = Color(argb)
                                    val on = code == hex
                                    Box(Modifier.weight(1f).height(52.dp).qsFocusRing(CircleShape)
                                        .semantics { contentDescription = "#$code" }
                                        .selectable(on, role = Role.RadioButton) {
                                            focus.clearFocus()
                                            if (!on) { haptic.qsTick(); accept(argb) }
                                        }, contentAlignment = Alignment.Center) {
                                        Box(Modifier.size(36.dp).background(swatch, CircleShape)
                                            .border(1.dp, Qs.colors.label.copy(.12f), CircleShape), contentAlignment = Alignment.Center) {
                                            if (on) Icon(painterResource(Icons.drawable.ic_check), null, Modifier.size(18.dp),
                                                tint = QsColorContrast.pickReadableOnColor(swatch))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (mode == 1) {
                        Spectrum(hsv) { s, v -> adjust(s = s, v = v) }
                    }
                    val labels = listOf(UiText.OverlayHue(), UiText.OverlaySaturation(), UiText.OverlayBrightness())
                    val hues = remember { (0..6).map { Color.hsv(it * 60f, 1f, 1f) } }
                    repeat(if (mode == 1) 1 else 3) { i ->
                        val max = if (i == 0) 360f else 1f
                        val reading = if (i == 0) hsv[i].roundToInt().toString() + "°" else (hsv[i] * 100).roundToInt().toString() + "%"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(labels[i], color = Qs.colors.secondaryLabel, fontSize = 13.sp)
                            Text(reading, color = Qs.colors.label, fontSize = 13.sp)
                        }
                        val colors = when (i) {
                            0 -> hues
                            1 -> remember(hsv[0], hsv[2]) {
                                listOf(Color.hsv(hsv[0], 0f, hsv[2]), Color.hsv(hsv[0], 1f, hsv[2]))
                            }
                            else -> remember(hsv[0], hsv[1]) {
                                listOf(Color.Black, Color.hsv(hsv[0], hsv[1], 1f))
                            }
                        }
                        app.qsmusic.core.designsystem.component.QsLevelBar(value = hsv[i] / max, spectrum = Brush.horizontalGradient(colors), modifier = Modifier.fillMaxWidth().semantics {
                            contentDescription = labels[i]; stateDescription = reading
                        }, onValueChange = { f ->
                            val ch = hsv.copyOf().also { it[i] = f.coerceIn(0f, 1f) * max }
                            adjust(ch[0], ch[1], ch[2])
                        })
                    }
                }
            }
        }
    }
}

/** Saturation and brightness also have independent adjustable controls under Sliders. */
@Composable
private fun Spectrum(hsv: FloatArray, onPick: (Float, Float) -> Unit) {
    val latest by rememberUpdatedState(onPick)
    val white = remember { Brush.horizontalGradient(listOf(Color.White, Color.Transparent)) }
    val black = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black)) }
    val field = Modifier.fillMaxWidth().height(140.dp).padding(bottom = 10.dp)
        .clip(RoundedCornerShape(16.dp)).background(Color.hsv(hsv[0], 1f, 1f)).background(white).background(black)
    Canvas(field.pointerInput(Unit) {
        detectTapGestures { p -> latest((p.x / size.width).coerceIn(0f, 1f), 1f - (p.y / size.height).coerceIn(0f, 1f)) }
    }.pointerInput(Unit) {
        detectDragGestures { change, _ ->
            change.consume()
            latest((change.position.x / size.width).coerceIn(0f, 1f), 1f - (change.position.y / size.height).coerceIn(0f, 1f))
        }
    }) {
        val r = 10.dp.toPx()
        val inset = 13.dp.toPx()
        val center = Offset((hsv[1] * size.width).coerceIn(inset, size.width - inset),
            ((1f - hsv[2]) * size.height).coerceIn(inset, size.height - inset))
        drawCircle(Color.Black.copy(alpha = .5f), r, center, style = Stroke(5.dp.toPx()))
        drawCircle(Color.White, r, center, style = Stroke(3.dp.toPx()))
    }
}

