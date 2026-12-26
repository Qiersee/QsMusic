package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.player.EqPresets
import app.qsmusic.core.designsystem.component.SettingsDivider
import app.qsmusic.core.designsystem.component.SettingsGroup
import app.qsmusic.core.designsystem.component.SettingsRow
import app.qsmusic.core.designsystem.component.SettingsSwitchRow
import app.qsmusic.core.designsystem.component.quantizeEqBandDb
import app.qsmusic.core.designsystem.component.qsAdjustableSlider
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.feature.settings.R as SettingsR
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import kotlin.math.abs
import kotlin.math.roundToInt

private val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

internal fun app.qsmusic.core.data.player.EqPresetDef.localizedName(): String = when (id) {
    "Flat" -> UiText.EqFlat()
    "Pop" -> UiText.EqPop()
    "Rock" -> UiText.EqRock()
    "Vocal" -> UiText.EqVocal()
    "Bass" -> UiText.EqBass()
    "Classical" -> UiText.EqClassical()
    "Electronic" -> UiText.EqElectronic()
    else -> label
}

@Composable
fun EqualizerScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var localBands by remember { mutableStateOf(settings.eqBands) }
    LaunchedEffect(settings.eqBands) {
        if (settings.eqBands.size == 10 && settings.eqBands != localBands) {
            localBands = settings.eqBands
        }
    }

    SettingsPage(UiText.EqTitle(), contentPadding, onBack) {
        SettingsGroup {
            SettingsSwitchRow(UiText.EqEnable(), settings.eqEnabled, viewModel::setEqEnabled)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (settings.eqEnabled) 1f else 0.45f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                UiText.EqPreset(),
                style = MaterialTheme.typography.labelLarge,
                color = Qs.colors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqPresets.ALL.forEach { preset ->
                    val selected = settings.eqPreset.equals(preset.id, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (selected) Qs.colors.action else Qs.colors.secondaryBackground)
                            .clickable(enabled = settings.eqEnabled) {
                                localBands = preset.bands
                                viewModel.setEqPreset(preset.id, preset.bands)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            preset.localizedName(),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) Qs.colors.onAction else Qs.colors.label,
                        )
                    }
                }
                if (settings.eqPreset.equals("Custom", ignoreCase = true)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Qs.colors.action)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            UiText.CustomTimer(),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = Qs.colors.onAction,
                        )
                    }
                }
            }
        }

        SettingsGroup {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (settings.eqEnabled) 1f else 0.42f)
                    .padding(horizontal = 10.dp, vertical = 14.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    localBands.forEach { db ->
                        val text = when {
                            abs(db) < 0.05f -> "0"
                            db > 0f -> "+${db.roundToInt()}"
                            else -> "${db.roundToInt()}"
                        }
                        Text(
                            text = text,
                            fontSize = 10.sp,
                            color = if (abs(db) > 0.1f) Qs.colors.action else Qs.colors.tertiaryLabel,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                val accent = Qs.colors.action
                val trackBg = Qs.colors.fill
                val hairline = Qs.colors.separator

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val padV = 14.dp.toPx()
                        val usableH = (h - padV * 2f).coerceAtLeast(1f)
                        val midY = padV + usableH * 0.5f

                        drawLine(hairline.copy(alpha = 0.5f), Offset(0f, padV), Offset(w, padV), strokeWidth = 1f)
                        drawLine(hairline, Offset(0f, midY), Offset(w, midY), strokeWidth = 1.5f)
                        drawLine(hairline.copy(alpha = 0.5f), Offset(0f, h - padV), Offset(w, h - padV), strokeWidth = 1f)

                        if (localBands.size == 10) {
                            val colW = w / 10f
                            val pts = localBands.mapIndexed { idx, db ->
                                val x = colW * (idx + 0.5f)
                                val frac = ((12f - db.coerceIn(-12f, 12f)) / 24f).coerceIn(0f, 1f)
                                Offset(x, padV + usableH * frac)
                            }
                            val path = Path().apply {
                                moveTo(pts[0].x, pts[0].y)
                                for (i in 0 until pts.size - 1) {
                                    val p0 = pts[i]
                                    val p1 = pts[i + 1]
                                    val cx = (p0.x + p1.x) * 0.5f
                                    cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = 0.35f),
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    }

                    val disabledHint = stringResource(SettingsR.string.eq_disabled_hint)
                    val resetBandLabel = stringResource(SettingsR.string.eq_reset_band)
                    Row(modifier = Modifier.fillMaxSize()) {
                        localBands.forEachIndexed { idx, db ->
                            val rawFreq = BAND_LABELS.getOrElse(idx) { "${idx + 1}" }
                            val freqLabel = if (rawFreq.endsWith("k", ignoreCase = true)) {
                                stringResource(SettingsR.string.eq_band_khz, rawFreq.dropLast(1))
                            } else {
                                stringResource(SettingsR.string.eq_band_hz, rawFreq)
                            }
                            val gainNumber = when {
                                abs(db) < 0.05f -> "0"
                                db > 0f -> if (db % 1f == 0f) "+${db.toInt()}" else "+%.1f".format(db)
                                else -> if (db % 1f == 0f) "${db.toInt()}" else "%.1f".format(db)
                            }
                            val gainState = stringResource(SettingsR.string.eq_gain_db, gainNumber)
                            BandSliderColumn(
                                db = db,
                                freqLabel = freqLabel,
                                gainState = gainState,
                                disabledHint = disabledHint,
                                resetBandLabel = resetBandLabel,
                                enabled = settings.eqEnabled,
                                accent = accent,
                                trackBg = trackBg,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                onTouchChange = { nextDb ->
                                    val snapped = if (abs(nextDb) < 0.45f) 0f else (nextDb * 2f).roundToInt() / 2f
                                    val updated = localBands.toMutableList().apply { this[idx] = snapped.coerceIn(-12f, 12f) }
                                    localBands = updated
                                    viewModel.setEqBands(updated)
                                },
                                onDiscreteChange = { nextDb ->
                                    val quantized = quantizeEqBandDb(nextDb)
                                    val updated = localBands.toMutableList().apply { this[idx] = quantized }
                                    localBands = updated
                                    viewModel.setEqBands(updated)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(modifier = Modifier.fillMaxWidth()) {
                    BAND_LABELS.forEach { freq ->
                        Text(
                            text = freq,
                            fontSize = 10.sp,
                            color = Qs.colors.secondaryLabel,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        SettingsGroup {
            SettingsRow(
                title = UiText.EqReset(),
                onClick = {
                    val flat = List(10) { 0f }
                    localBands = flat
                    viewModel.setEqPreset("Flat", flat)
                },
            )
        }
    }
}

@Composable
private fun BandSliderColumn(
    db: Float,
    freqLabel: String,
    gainState: String,
    disabledHint: String,
    resetBandLabel: String,
    enabled: Boolean,
    accent: Color,
    trackBg: Color,
    modifier: Modifier,
    onTouchChange: (Float) -> Unit,
    onDiscreteChange: (Float) -> Unit,
) {
    val (press, growth) = app.qsmusic.core.designsystem.component.rememberBarPress(enabled)
    val resetActions = remember(db, enabled, resetBandLabel) {
        if (enabled && abs(db) > 0.05f) {
            listOf(CustomAccessibilityAction(resetBandLabel) { onDiscreteChange(0f); true })
        } else {
            emptyList()
        }
    }
    Box(
        modifier = modifier
            .then(press)
            .qsAdjustableSlider(
                label = freqLabel,
                value = db,
                valueRange = -12f..12f,
                steps = 47,
                stepSize = 0.5f,
                stateText = gainState,
                enabled = enabled,
                disabledReason = disabledHint,
                vertical = true,
                snapTarget = 0f,
                snapEpsilon = 0.2f,
                extraCustomActions = resetActions,
                onSetValue = onDiscreteChange,
                shape = RoundedCornerShape(10.dp),
            )
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val padPx = 14.dp.toPx()
                detectTapGestures { pos ->
                    val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                    val frac = ((pos.y - padPx) / usable).coerceIn(0f, 1f)
                    onTouchChange(12f - frac * 24f)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val padPx = 14.dp.toPx()
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                    val frac = ((change.position.y - padPx) / usable).coerceIn(0f, 1f)
                    onTouchChange(12f - frac * 24f)
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padV = 14.dp.toPx()
            val usableH = (size.height - padV * 2f).coerceAtLeast(1f)
            val cx = size.width * 0.5f
            val midY = padV + usableH * 0.5f
            val frac = ((12f - db.coerceIn(-12f, 12f)) / 24f).coerceIn(0f, 1f)
            val knobY = padV + usableH * frac

            drawLine(
                color = trackBg,
                start = Offset(cx, padV),
                end = Offset(cx, size.height - padV),
                strokeWidth = (6f + 6f * growth).dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accent,
                start = Offset(cx, midY),
                end = Offset(cx, knobY),
                strokeWidth = (6f + 6f * growth).dp.toPx(),
                cap = StrokeCap.Round,
            )
            val w = (15 + 3 * growth).dp.toPx()
            val h = (21 + 4 * growth).dp.toPx()
            val pos = Offset(cx - w / 2, knobY - h / 2)
            val box = androidx.compose.ui.geometry.Size(w, h)
            val curve = androidx.compose.ui.geometry.CornerRadius(w / 2)
            drawRoundRect(Color.Black.copy(.18f), pos + Offset(0f, 1.dp.toPx()), box, curve)
            drawRoundRect(Color.White, pos, box, curve)
        }
    }
}
