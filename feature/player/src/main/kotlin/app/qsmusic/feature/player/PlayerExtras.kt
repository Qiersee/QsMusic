package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.designsystem.component.PlatformLogo
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.Source
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StarButton(
    liked: Boolean,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val glow = remember { Animatable(1f) }
    val pop = remember { Animatable(1f) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(liked) {
        if (!settled) { settled = true; return@LaunchedEffect }
        if (liked) {
            launch { glow.snapTo(0f); glow.animateTo(1f, tween(620, easing = FastOutSlowInEasing)) }
            pop.animateTo(0.78f, tween(80, easing = FastOutSlowInEasing))
            pop.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 560f))
        } else {
            pop.animateTo(0.88f, tween(70, easing = FastOutSlowInEasing))
            pop.animateTo(1f, spring(dampingRatio = 0.65f, stiffness = 600f))
        }
    }
    Box(
        modifier
            .size(44.dp)
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { contentDescription = if (liked) UiText.RemoveFromFavorites() else UiText.Favorite() },
        contentAlignment = Alignment.Center,
    ) {
        val g = glow.value
        if (g < 0.999f) {
            Canvas(
                Modifier
                    .size(40.dp)
                    .graphicsLayer {
                        val k = 0.65f + g * 0.95f
                        scaleX = k; scaleY = k
                        val env = if (g < 0.18f) g / 0.18f else (1f - g) / 0.82f
                        alpha = env.coerceIn(0f, 1f) * 0.65f
                        renderEffect = BlurEffect(6.dp.toPx(), 6.dp.toPx(), TileMode.Decal)
                    },
            ) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.25f), Color.Transparent),
                        center = center,
                        radius = size.minDimension / 2,
                    ),
                )
            }
        }
        val fill by animateFloatAsState(if (liked) 1f else 0f, tween(180), label = "starFill")
        Box(Modifier.size(23.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
            Icon(painterResource(R.drawable.ic_star_outline), null, tint = Color.White, modifier = Modifier.matchParentSize().graphicsLayer { alpha = 1f - fill })
            Icon(painterResource(R.drawable.ic_star), null, tint = Color.White, modifier = Modifier.matchParentSize().graphicsLayer { alpha = fill })
        }
    }
}

@Composable
internal fun PlayingFrom(
    context: PlayContext?,
    source: Source?,
    compactProgress: Float,
    lyricSource: Source? = null,
    lyricSourceSplit: Float = 0f,
    clickable: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (context == null && (lyricSource == null || lyricSourceSplit <= 0.01f)) return
    val density = LocalDensity.current
    val singleLine = with(density) { 14.sp.toDp() + 3.dp + 18.sp.toDp() > 42.dp }
    val p = if (singleLine) 1f else compactProgress.coerceIn(0f, 1f)
    val split = lyricSourceSplit.coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(44.dp)
            .then(
                if (clickable && onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else Modifier,
            ),
    ) {
        val maxW = constraints.maxWidth.toFloat()
        if (context != null && p < 0.99f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 300.dp)
                    .graphicsLayer {
                        alpha = (1f - p * 1.6f).coerceIn(0f, 1f)
                        val s = 1f - 0.08f * p
                        scaleX = s; scaleY = s
                    },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    source?.let {
                        PlatformLogo(it, size = 11.dp, color = Color.White.copy(alpha = 0.70f))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        "Playing From",
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = 1,
                    )
                }
                Text(
                    context.label,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.94f),
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Bold,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (p > 0.01f) {
            val compactAlpha = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
            var rightBadgeW by remember { mutableIntStateOf(0) }
            var leftRowW by remember { mutableIntStateOf(0) }
            val rightReservePx = if (lyricSource != null) {
                (rightBadgeW.takeIf { it > 0 }?.toFloat() ?: with(density) { 68.dp.toPx() }) + with(density) { 12.dp.toPx() }
            } else 0f
            val availableLeftDp = with(density) {
                (maxW - rightReservePx * split).coerceAtLeast(80.dp.toPx()).toDp()
            }
            if (context != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .widthIn(max = availableLeftDp)
                        .onSizeChanged { leftRowW = it.width }
                        .graphicsLayer {
                            alpha = compactAlpha
                            translationX = ((maxW - leftRowW) / 2f).coerceAtLeast(0f) * (1f - split)
                        },
                ) {
                    source?.let {
                        PlatformLogo(it, size = 12.dp, color = Color.White.copy(alpha = 0.78f))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        if (singleLine) context.label else "Playing From · ${context.label}",
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (lyricSource != null && split > 0.01f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(if (context == null) Alignment.Center else Alignment.CenterEnd)
                        .onSizeChanged { rightBadgeW = it.width }
                        .graphicsLayer {
                            alpha = compactAlpha * split
                            translationX = (1f - split) * 10.dp.toPx()
                        },
                ) {
                    Text(
                        "Lyrics",
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(5.dp))
                    PlatformLogo(lyricSource, size = 12.dp, color = Color.White.copy(alpha = 0.82f))
                }
            }
        }
    }
}
