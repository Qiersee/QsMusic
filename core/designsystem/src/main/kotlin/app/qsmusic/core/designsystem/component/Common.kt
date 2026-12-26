package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.designsystem.theme.Qs
import coil3.compose.AsyncImage

@Composable
fun Artwork(url: String?, size: Dp, modifier: Modifier = Modifier, corner: Dp = 6.dp) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(Qs.colors.fill),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(R.drawable.ic_music_note),
            contentDescription = null,
            tint = Qs.colors.tertiaryLabel,
            modifier = Modifier.size(size * 0.4f),
        )
        if (url != null) {
            AsyncImage(
                model = sizedCover(url, size),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun sizedCover(url: String, size: Dp): String = sizedCover(url, with(LocalDensity.current) { size.roundToPx() })

fun sizedCover(url: String, px: Int): String {
    if ("music.126.net" !in url || "?" in url) return url
    val bucket = COVER_BUCKETS.firstOrNull { it >= px } ?: return url
    return "$url?param=${bucket}y$bucket"
}

private val COVER_BUCKETS = listOf(128, 256, 400, 640, 1000, 1500)

@Composable
fun SourceBadge(source: Source) {
    PlatformLogo(source, size = 13.dp, color = Qs.colors.secondaryLabel)
}

@Composable
fun LargeTitle(
    text: String,
    modifier: Modifier = Modifier,
    thin: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
) {
    val style = if (thin) {
        MaterialTheme.typography.displaySmall.copy(
            fontSize = 35.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = (-0.4).sp,
        )
    } else {
        MaterialTheme.typography.displaySmall
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = if (thin) 14.dp else 12.dp, bottom = if (thin) 10.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, pageTitle = true, style = style, color = Qs.colors.label, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.headlineSmall, color = Qs.colors.label, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(
                action,
                style = MaterialTheme.typography.bodyLarge,
                color = Qs.colors.action,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
fun BackBar(label: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_back), UiText.Back(), tint = Qs.colors.action)
        Text(label, color = Qs.colors.action, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sources: List<Source> = listOf(track.source),
    isCurrent: Boolean = false,
    onDark: Boolean = false,
    menu: (() -> List<MorphMenuItem>)? = null,
) {
    val palette = if (onDark) app.qsmusic.core.designsystem.theme.qsColorsForSurface(isDark = true) else Qs.colors
    val shadow = if (onDark) Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1.5f), 4f) else null
    val rowBg = if (onDark) Color.White.copy(alpha = 0.10f) else palette.selectedSurface
    val titleColor = when {
        !isCurrent -> palette.label
        LocalHighlightTrackRow.current -> palette.onSelected
        else -> palette.action
    }
    val subColor = if (onDark) Color.White.copy(alpha = 0.78f) else palette.secondaryLabel
    val divColor = if (onDark) Color.White.copy(alpha = 0.14f) else palette.separator
    Column(
        modifier
            .currentTrack(isCurrent, rowBg)
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(track.coverUrl, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyLarge.copy(shadow = shadow),
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sources.forEach { PlatformLogo(it, size = 13.dp, color = subColor) }
                    Text(
                        listOf(track.artistText, track.album).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.copy(shadow = shadow),
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (menu != null) PlainMenuButton(subColor, menu, Modifier.padding(start = 4.dp).offset(x = 8.dp))
        }
        HorizontalDivider(
            modifier = Modifier.padding(start = 80.dp),
            thickness = 0.5.dp,
            color = divColor,
        )
    }
}

@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Qs.colors.label)
        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodyMedium, color = Qs.colors.secondaryLabel)
        if (action != null) {
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(Qs.colors.surfaceAlt)
            .qsFocusRing(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = Qs.colors.action,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(color = Qs.colors.action, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
    }
}
