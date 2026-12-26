package app.qsmusic.core.designsystem.component

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.designsystem.theme.QsColorContrast
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.designsystem.theme.qsColorsForSurface
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind

data class RecoveryActionSpec(
    val label: String,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val primary: Boolean = false,
)

@Composable
fun rememberReducedMotion(): Boolean {
    LocalReducedMotion.current?.let { return it }
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

@Composable
fun localizedFailureTitle(kind: FailureKind): String = stringResource(
    when (kind) {
        FailureKind.Network -> R.string.recovery_title_network
        FailureKind.Timeout -> R.string.recovery_title_timeout
        FailureKind.AuthRequired -> R.string.recovery_title_auth_required
        FailureKind.AuthExpired -> R.string.recovery_title_auth_expired
        FailureKind.PermissionRequired -> R.string.recovery_title_permission
        FailureKind.RateLimited -> R.string.recovery_title_rate_limited
        FailureKind.ServerUnavailable -> R.string.recovery_title_server
        FailureKind.NotFound -> R.string.recovery_title_missing
        FailureKind.Unsupported -> R.string.recovery_title_unsupported
        FailureKind.ParseError -> R.string.recovery_title_parse
        FailureKind.Unknown -> R.string.recovery_title_unknown
    },
)

@Composable
fun localizedFailureCategory(kind: FailureKind): String = stringResource(
    when (kind) {
        FailureKind.Network -> R.string.recovery_cat_network
        FailureKind.Timeout -> R.string.recovery_cat_timeout
        FailureKind.AuthRequired -> R.string.recovery_cat_auth_required
        FailureKind.AuthExpired -> R.string.recovery_cat_auth_expired
        FailureKind.PermissionRequired -> R.string.recovery_cat_permission
        FailureKind.RateLimited -> R.string.recovery_cat_rate_limited
        FailureKind.ServerUnavailable -> R.string.recovery_cat_server
        FailureKind.NotFound -> R.string.recovery_cat_not_found
        FailureKind.Unsupported -> R.string.recovery_cat_unsupported
        FailureKind.ParseError -> R.string.recovery_cat_parse
        FailureKind.Unknown -> R.string.recovery_cat_unknown
    },
)

@Composable
fun formatSanitizedDiagnostic(detail: DiagnosticDetail): String =
    detail.formatCompact(localizedFailureCategory(detail.kind))

@Composable
fun BrokenWaveMark(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .size(width = 64.dp, height = 34.dp)
            .clearAndSetSemantics { },
    ) {
        val w = size.width
        val h = size.height
        val cy = h * 0.5f
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val left = Path().apply {
            moveTo(w * 0.06f, cy)
            lineTo(w * 0.16f, cy)
            lineTo(w * 0.23f, cy - h * 0.34f)
            lineTo(w * 0.31f, cy + h * 0.30f)
            lineTo(w * 0.39f, cy - h * 0.14f)
            lineTo(w * 0.43f, cy)
        }
        val right = Path().apply {
            moveTo(w * 0.57f, cy)
            lineTo(w * 0.62f, cy + h * 0.22f)
            lineTo(w * 0.70f, cy - h * 0.36f)
            lineTo(w * 0.78f, cy + h * 0.26f)
            lineTo(w * 0.85f, cy)
            lineTo(w * 0.94f, cy)
        }
        drawPath(left, color = color.copy(alpha = 0.78f), style = stroke)
        drawPath(right, color = color.copy(alpha = 0.78f), style = stroke)
        // Small tilted break slash in the center gap
        drawLine(
            color = color.copy(alpha = 0.48f),
            start = Offset(w * 0.53f, cy - h * 0.24f),
            end = Offset(w * 0.47f, cy + h * 0.24f),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun RecoveryActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    primary: Boolean = false,
    onDark: Boolean = false,
    textOnly: Boolean = false,
) {
    val reducedMotion = rememberReducedMotion()
    val effectiveEnabled = enabled && !busy
    val shape = RoundedCornerShape(50)
    val palette = if (onDark) qsColorsForSurface(isDark = true) else Qs.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val restBg = when {
        primary -> palette.action
        onDark -> Color.White.copy(alpha = 0.14f)
        else -> palette.surfaceAlt
    }
    val restFg = when {
        primary -> palette.onAction
        onDark -> palette.label
        else -> palette.action
    }
    val bgColor = when {
        textOnly -> Color.Transparent
        !effectiveEnabled -> restBg.copy(alpha = if (primary) 0.48f else 0.55f)
        pressed -> QsColorContrast.pressedBackground(restBg, restFg)
        else -> restBg
    }
    val fgColor = if (effectiveEnabled && !(textOnly && pressed)) restFg else restFg.copy(alpha = 0.62f)
    val ringOnDark = if (primary) {
        QsColorContrast.relativeLuminance(palette.action) < 0.35
    } else {
        onDark || palette.isDark
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bgColor)
            .qsFocusRing(shape, onDark = ringOnDark)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = effectiveEnabled,
                role = Role.Button,
            ) {
                dispatchIfEnabled(effectiveEnabled, onClick)
            }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!reducedMotion) {
                    CircularProgressIndicator(
                        color = fgColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.recovery_retrying),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = fgColor,
                )
            }
        } else {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun RecoveryDiagnosticDisclosure(
    details: List<DiagnosticDetail>,
    onDark: Boolean = false,
    centered: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (details.isEmpty()) return
    var expanded by remember(details) { mutableStateOf(false) }
    val palette = if (onDark) qsColorsForSurface(isDark = true) else Qs.colors
    val fgMuted = palette.secondaryLabel
    val chipBg = if (onDark) Color.White.copy(alpha = 0.10f) else palette.surfaceAlt
    Column(
        modifier = modifier,
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(50))
                .qsFocusRing(RoundedCornerShape(50), onDark = onDark)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(if (expanded) R.string.recovery_hide_details else R.string.recovery_show_details),
                style = MaterialTheme.typography.labelMedium,
                color = fgMuted,
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(chipBg)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                details.forEach { d ->
                    Text(
                        text = formatSanitizedDiagnostic(d),
                        style = MaterialTheme.typography.bodySmall,
                        color = fgMuted,
                    )
                }
            }
        }
    }
}

@Composable
fun RecoveryFullState(
    title: String,
    message: String? = null,
    showBrokenWave: Boolean = true,
    primaryAction: RecoveryActionSpec? = null,
    secondaryAction: RecoveryActionSpec? = null,
    busy: Boolean = false,
    diagnostics: List<DiagnosticDetail> = emptyList(),
    onDark: Boolean = false,
    announceLive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = if (onDark) qsColorsForSurface(isDark = true) else Qs.colors
    val labelColor = palette.label
    val secondaryColor = palette.secondaryLabel
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 40.dp),
    ) {
        val stackButtons = maxWidth < 320.dp || fontScale >= 1.45f
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showBrokenWave) {
                BrokenWaveMark(color = secondaryColor)
                Spacer(Modifier.height(2.dp))
            }
            Column(
                modifier = if (announceLive) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = labelColor,
                    textAlign = TextAlign.Center,
                )
                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (primaryAction != null || secondaryAction != null) {
                Spacer(Modifier.height(4.dp))
                if (stackButtons) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        primaryAction?.let { act ->
                            RecoveryActionButton(
                                label = act.label,
                                onClick = act.onClick,
                                enabled = act.enabled,
                                busy = busy,
                                primary = act.primary,
                                onDark = onDark,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        secondaryAction?.let { act ->
                            RecoveryActionButton(
                                label = act.label,
                                onClick = act.onClick,
                                enabled = act.enabled && !busy,
                                busy = false,
                                primary = act.primary,
                                onDark = onDark,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        primaryAction?.let { act ->
                            RecoveryActionButton(
                                label = act.label,
                                onClick = act.onClick,
                                enabled = act.enabled,
                                busy = busy,
                                primary = act.primary,
                                onDark = onDark,
                            )
                        }
                        secondaryAction?.let { act ->
                            RecoveryActionButton(
                                label = act.label,
                                onClick = act.onClick,
                                enabled = act.enabled && !busy,
                                busy = false,
                                primary = act.primary,
                                onDark = onDark,
                            )
                        }
                    }
                }
            }
            if (diagnostics.isNotEmpty()) {
                RecoveryDiagnosticDisclosure(
                    details = diagnostics,
                    onDark = onDark,
                    centered = true,
                )
            }
        }
    }
}

@Composable
fun RecoveryInlineBanner(
    title: String,
    subtitle: String? = null,
    action: RecoveryActionSpec? = null,
    busy: Boolean = false,
    diagnostics: List<DiagnosticDetail> = emptyList(),
    onDismiss: (() -> Unit)? = null,
    onDark: Boolean = false,
    announceLive: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val palette = if (onDark) qsColorsForSurface(isDark = true) else Qs.colors
    val labelColor = palette.label
    val secondaryColor = palette.secondaryLabel
    val bgColor = if (onDark) palette.surface.copy(alpha = 0.95f) else palette.surfaceAlt.copy(alpha = 0.97f)
    val borderColor = if (onDark) Color.White.copy(alpha = 0.16f) else palette.outline.copy(alpha = 0.45f)
    val fontScale = LocalDensity.current.fontScale
    val dismissDesc = stringResource(R.string.recovery_dismiss)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(0.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = if (onDismiss != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        val stack = maxWidth < 340.dp || fontScale >= 1.4f
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (stack) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (announceLive) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = labelColor)
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = secondaryColor)
                        }
                    }
                    if (onDismiss != null) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .qsFocusRing(CircleShape, onDark = onDark)
                                .clickable(role = Role.Button, onClick = onDismiss)
                                .semantics { contentDescription = dismissDesc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_close), null, tint = secondaryColor, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                action?.let { act ->
                    RecoveryActionButton(
                        label = act.label,
                        onClick = act.onClick,
                        enabled = act.enabled,
                        busy = busy,
                        primary = act.primary,
                        onDark = onDark,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .then(if (announceLive) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = labelColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    action?.let { act ->
                        RecoveryActionButton(
                            label = act.label,
                            onClick = act.onClick,
                            enabled = act.enabled,
                            busy = busy,
                            primary = act.primary,
                            onDark = onDark,
                        )
                    }
                    if (onDismiss != null) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .qsFocusRing(CircleShape, onDark = onDark)
                                .clickable(role = Role.Button, onClick = onDismiss)
                                .semantics { contentDescription = dismissDesc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(R.drawable.ic_close), null, tint = secondaryColor, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            if (diagnostics.isNotEmpty()) {
                RecoveryDiagnosticDisclosure(details = diagnostics, onDark = onDark, centered = false)
            }
        }
    }
}

@Composable
fun RecoveryFooter(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    busy: Boolean = false,
    diagnostics: List<DiagnosticDetail> = emptyList(),
    onDark: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val palette = if (onDark) qsColorsForSurface(isDark = true) else Qs.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        RecoveryActionButton(
            label = retryLabel,
            onClick = onRetry,
            busy = busy,
            onDark = onDark,
        )
        if (diagnostics.isNotEmpty()) {
            RecoveryDiagnosticDisclosure(details = diagnostics, onDark = onDark, centered = true)
        }
    }
}
