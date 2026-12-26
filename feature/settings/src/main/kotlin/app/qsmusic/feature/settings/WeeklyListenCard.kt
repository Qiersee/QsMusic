package app.qsmusic.feature.settings

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import app.qsmusic.core.designsystem.component.qsTick
import app.qsmusic.core.designsystem.theme.QsText as Text
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.UiText
import app.qsmusic.core.recommend.DailyListenStat
import app.qsmusic.core.recommend.WeeklyListenSummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun WeeklyListenCard(
    summary: WeeklyListenSummary,
    totalListenMs: Long,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = Qs.colors.isDark
    val cardBg = if (isDark) Qs.colors.secondaryBackground else Qs.colors.background
    val accent = Qs.colors.controlTint
    val haptic = LocalHapticFeedback.current

    val days = remember(summary.days) {
        if (summary.days.size == 7) summary.days
        else {
            val today = LocalDate.now()
            val monday = today.with(DayOfWeek.MONDAY)
            (0..6).map { offset ->
                val d = monday.plusDays(offset.toLong())
                DailyListenStat(d, d.dayOfWeek.value, 0L, isToday = d == today, isFuture = d.isAfter(today))
            }
        }
    }

    var selectedIndex by remember(days.firstOrNull()?.date) {
        mutableStateOf(days.indexOfFirst { it.isToday }.takeIf { it >= 0 } ?: 0)
    }
    var chartVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { chartVisible = true }

    val activeDay = days.getOrElse(selectedIndex) { days.first() }
    val chartMaxMs = remember(days) { computeNiceScaleMaxMs(days.maxOfOrNull { it.listenMs } ?: 0L) }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val scaleLabel = remember(chartMaxMs, locale) { formatScaleLabel(chartMaxMs, locale) }
    val dateFormat = remember(locale) {
        DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL).withLocale(locale)
    }

    val glow = if (app.qsmusic.core.designsystem.component.rememberReducedMotion()) null else {
        rememberInfiniteTransition(label = "weeklyTopGlow").animateFloat(
            initialValue = 0f, targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
            label = "weeklyTopGlowPhase",
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(cardBg)
            .drawBehind {
                val flowPhase = glow?.value ?: 0f
                val w = size.width
                val h = size.height
                val primaryAlpha = if (isDark) 0.14f else 0.085f
                val secondaryAlpha = if (isDark) 0.09f else 0.055f

                val c1 = Offset(
                    x = w * (0.28f + 0.24f * sin(flowPhase)),
                    y = h * (0.04f + 0.06f * cos(flowPhase * 0.8f)),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        0f to accent.copy(alpha = primaryAlpha),
                        0.65f to accent.copy(alpha = primaryAlpha * 0.28f),
                        1f to Color.Transparent,
                        center = c1,
                        radius = w * 0.72f,
                    ),
                )

                val c2 = Offset(
                    x = w * (0.74f + 0.20f * cos(flowPhase + 1.4f)),
                    y = h * (0.08f + 0.07f * sin(flowPhase * 1.1f + 0.7f)),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        0f to accent.copy(alpha = secondaryAlpha),
                        0.65f to accent.copy(alpha = secondaryAlpha * 0.22f),
                        1f to Color.Transparent,
                        center = c2,
                        radius = w * 0.62f,
                    ),
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenStats)
                .padding(start = 18.dp, end = 14.dp, top = 15.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = UiText.Last7Days(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Qs.colors.secondaryLabel,
                modifier = Modifier.weight(1f),
            )
            if (summary.weekTotalMs > 0L) {
                Text(
                    text = formatShortListenTime(summary.weekTotalMs),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = Qs.colors.tertiaryLabel,
                )
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Qs.colors.tertiaryLabel,
                modifier = Modifier.size(16.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenStats)
                .padding(horizontal = 18.dp, vertical = 4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val badgeBg by animateColorAsState(
                    targetValue = if (activeDay.isToday) accent.copy(alpha = if (isDark) 0.22f else 0.12f)
                    else Qs.colors.fill.copy(alpha = 0.65f),
                    animationSpec = tween(220),
                    label = "dayBadgeBg",
                )
                val badgeText by animateColorAsState(
                    targetValue = if (activeDay.isToday) accent else Qs.colors.secondaryLabel,
                    animationSpec = tween(220),
                    label = "dayBadgeText",
                )
                val badgeLabel = if (activeDay.isToday) {
                    UiText.Today()
                } else {
                    val weekday = activeDay.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                    val md = activeDay.date.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "Md"), locale))
                    "$weekday · $md"
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(badgeBg)
                        .padding(horizontal = 9.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = badgeText,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            AnimatedContent(
                targetState = activeDay,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                label = "heroListenDuration",
            ) { day ->
                val numberColor = if (day.isToday) accent else Qs.colors.label
                val unitColor = if (day.isToday) accent.copy(alpha = 0.72f) else Qs.colors.secondaryLabel
                HeroThinDurationText(
                    ms = day.listenMs,
                    numberColor = numberColor,
                    unitColor = unitColor,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text(scaleLabel, fontSize = 10.sp, color = Qs.colors.secondaryLabel,
                    modifier = Modifier.align(Alignment.End).padding(bottom = 3.dp))
                Box(Modifier.fillMaxWidth()) {
            val guideColor = Qs.colors.separator.copy(alpha = if (isDark) 0.28f else 0.22f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp),
            ) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                drawLine(
                    color = guideColor,
                    start = Offset(0f, 1.dp.toPx()),
                    end = Offset(size.width, 1.dp.toPx()),
                    strokeWidth = 0.75.dp.toPx(),
                    pathEffect = dash,
                )
                drawLine(
                    color = guideColor,
                    start = Offset(0f, size.height * 0.5f),
                    end = Offset(size.width, size.height * 0.5f),
                    strokeWidth = 0.75.dp.toPx(),
                    pathEffect = dash,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                days.forEachIndexed { index, day ->
                    val isSelected = index == selectedIndex
                    val targetFraction = if (!chartVisible || day.listenMs <= 0L) {
                        0f
                    } else {
                        (day.listenMs.toFloat() / chartMaxMs.toFloat()).coerceIn(0.08f, 1f)
                    }
                    val barFraction by animateFloatAsState(
                        targetValue = targetFraction,
                        animationSpec = spring(dampingRatio = 0.80f, stiffness = 240f),
                        label = "weekBar$index",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = when {
                            day.isToday -> accent
                            isSelected -> Qs.colors.label
                            day.isFuture -> Qs.colors.tertiaryLabel
                            else -> Qs.colors.secondaryLabel
                        },
                        animationSpec = tween(200),
                        label = "dayLabel$index",
                    )

                    val weekdayShort = remember(day.date, locale) {
                        day.date.dayOfWeek.getDisplayName(TextStyle.NARROW, locale)
                    }

                    val dayLabel = day.date.format(dateFormat)
                    val duration = when {
                        day.isFuture -> UiText.FutureDay()
                        day.listenMs in 1..59999 -> UiText.Seconds((day.listenMs / 1000L).coerceAtLeast(1L))
                        else -> UiText.Minutes(day.listenMs / 60000L)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = "$dayLabel · $duration"
                                selected = isSelected
                            }
                            .clickable(
                                role = Role.Button,
                                enabled = !day.isFuture,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (!isSelected) haptic.qsTick()
                                selectedIndex = index
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(16.dp)
                                .height(102.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Qs.colors.fill.copy(
                                        alpha = when {
                                            day.isFuture -> 0.14f
                                            day.isToday -> if (isDark) 0.42f else 0.36f
                                            else -> if (isDark) 0.30f else 0.26f
                                        },
                                    ),
                                ),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            if (barFraction > 0.005f) {
                                val barBrush = when {
                                    day.isToday -> Brush.verticalGradient(
                                        0f to accent,
                                        1f to accent.copy(alpha = 0.68f),
                                    )
                                    isSelected -> Brush.verticalGradient(
                                        0f to Qs.colors.label.copy(alpha = 0.80f),
                                        1f to Qs.colors.label.copy(alpha = 0.50f),
                                    )
                                    else -> Brush.verticalGradient(
                                        0f to accent.copy(alpha = if (isDark) 0.44f else 0.34f),
                                        1f to accent.copy(alpha = if (isDark) 0.24f else 0.18f),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(barFraction)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(barBrush),
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = weekdayShort,
                            modifier = Modifier.clearAndSetSemantics { },
                            fontSize = 12.sp,
                            fontWeight = if (day.isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = labelColor,
                        )

                        Spacer(Modifier.height(4.dp))

                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        day.isToday && isSelected -> accent
                                        isSelected -> Qs.colors.label
                                        day.isToday -> accent.copy(alpha = 0.45f)
                                        else -> Color.Transparent
                                    },
                                ),
                        )
                    }
                }
            }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        HorizontalDivider(
            thickness = 0.5.dp,
            color = Qs.colors.separator.copy(alpha = if (isDark) 0.32f else 0.24f),
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenStats)
                .padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_stats),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = UiText.ListeningStats(),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Qs.colors.label,
                modifier = Modifier.weight(1f),
            )
            if (totalListenMs > 0L) {
                Text(
                    text = formatShortListenTime(totalListenMs),
                    fontSize = 13.sp,
                    color = Qs.colors.secondaryLabel,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Qs.colors.tertiaryLabel,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun HeroThinDurationText(
    ms: Long,
    numberColor: Color,
    unitColor: Color,
) {
    val unitHour = remember { UiText.Hours("").trim() }
    val unitMinute = remember { UiText.Minutes("").trim() }
    val unitSecond = remember { UiText.Seconds("").trim() }

    val parts = remember(ms, unitHour, unitMinute, unitSecond) {
        val totalMins = (ms / 60_000L).coerceAtLeast(0L)
        when {
            ms <= 0L -> listOf("0" to unitMinute)
            totalMins == 0L -> listOf("${(ms / 1000L).coerceAtLeast(1L)}" to unitSecond)
            totalMins < 60L -> listOf("$totalMins" to unitMinute)
            else -> {
                val h = totalMins / 60L
                val m = totalMins % 60L
                if (m > 0L) listOf("$h" to unitHour, "$m" to unitMinute)
                else listOf("$h" to unitHour)
            }
        }
    }

    val text = buildAnnotatedString {
        parts.forEachIndexed { idx, (num, unit) ->
            if (idx > 0) append(" ")
            withStyle(
                SpanStyle(
                    color = numberColor,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.ExtraLight,
                    letterSpacing = (-1.6).sp,
                    fontFeatureSettings = "tnum",
                ),
            ) {
                append(num)
            }
            if (unit.isNotEmpty()) {
                append(" ")
                withStyle(
                    SpanStyle(
                        color = unitColor,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp,
                    ),
                ) {
                    append(unit)
                }
            }
        }
    }

    Text(
        text = text,
        lineHeight = 50.sp,
        maxLines = 1,
    )
}

private fun computeNiceScaleMaxMs(maxMs: Long): Long {
    val minScale = 30 * 60_000L
    if (maxMs <= minScale) return minScale
    val mins = (maxMs + 59_999L) / 60_000L
    val step = when {
        mins <= 60L -> 15L
        mins <= 180L -> 30L
        else -> 60L
    }
    val niceMins = ((mins + step - 1L) / step) * step
    return niceMins * 60_000L
}

private fun formatScaleLabel(ms: Long, locale: Locale): String {
    val mins = ms / 60_000L
    val number = java.text.NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    return if (mins < 60) UiText.Minutes(number.format(mins)) else UiText.Hours(number.format(mins / 60.0))
}
