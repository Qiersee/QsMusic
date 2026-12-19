package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.Track
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

@Composable
fun FadeInCover(url: String?, size: Dp, palette: TintPalette, modifier: Modifier = Modifier, corner: Dp = 10.dp) {
    val context = LocalContext.current
    Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(palette.placeholder)) {
        if (url != null) {
            val sized = sizedCover(url, size)
            AsyncImage(
                model = remember(sized) { ImageRequest.Builder(context).data(sized).crossfade(350).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun TintedCollectionHeader(
    palette: TintPalette,
    coverUrl: String?,
    title: String?,
    subtitle: String?,
    meta: String?,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    onSubtitle: (() -> Unit)? = null,
    playEnabled: Boolean = true,
    plusIcon: Int = R.drawable.ic_plus,
    plusDescription: String = UiText.AddToLibrary(),
    onPlus: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {

        Box(Modifier.padding(top = 4.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(232.dp)
                    .graphicsLayer {
                        translationY = 12.dp.toPx()
                        if (android.os.Build.VERSION.SDK_INT >= 31) {
                            renderEffect = BlurEffect(18.dp.toPx(), 18.dp.toPx(), TileMode.Decal)
                        } else {
                            shadowElevation = 14.dp.toPx()
                            shape = RoundedCornerShape(14.dp)
                        }
                    }
                    .background(Color.Black.copy(alpha = if (android.os.Build.VERSION.SDK_INT < 31) 0.08f else 0.32f), RoundedCornerShape(14.dp)),
            )
            FadeInCover(coverUrl, 250.dp, palette, Modifier.sharedCover(coverUrl))
        }
        Spacer(Modifier.height(20.dp))
        if (title == null) {
            Placeholder(palette, 150.dp, 20.dp)
            Spacer(Modifier.height(8.dp))
            Placeholder(palette, 90.dp, 18.dp)
        } else {
            Text(
                title,
                pageTitle = true,
                color = palette.label,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = 25.sp,
            )
            subtitle?.let {
                Text(
                    it,
                    color = palette.label,
                    fontSize = 20.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .then(if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        if (!meta.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(meta, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TintedCircleButton(palette, R.drawable.ic_shuffle, UiText.Shuffle(), onShuffle, enabled = playEnabled)
            WhitePlayCapsule(palette, onPlay, enabled = playEnabled)
            TintedCircleButton(palette, plusIcon, plusDescription, onPlus ?: {}, enabled = onPlus != null)
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource, enabled: Boolean): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s; alpha = if (enabled) 1f else 0.45f }
}

@Composable
fun TintedCircleButton(
    palette: TintPalette,
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction, enabled)
            .size(size)
            .clip(CircleShape)
            .background(if (filled) Color.White else palette.buttonFill)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription, tint = if (filled) palette.background else palette.label, modifier = Modifier.size(size * if (filled) 0.5f else 0.46f))
    }
}

@Composable
fun WhitePlayCapsule(palette: TintPalette, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .pressScale(interaction, enabled)
            .width(168.dp)
            .height(48.dp)
            .clip(CircleShape)
            .background(Color.White)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_play), null, tint = palette.background, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        Text(UiText.Play(), color = palette.background, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Placeholder(palette: TintPalette, width: Dp, height: Dp) {
    Box(Modifier.width(width).height(height).clip(RoundedCornerShape(5.dp)).background(palette.placeholder))
}

@Composable
fun TintedTrackRow(
    palette: TintPalette,
    number: Int,
    track: Track,
    onClick: () -> Unit,
    menu: () -> List<MorphMenuItem>,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    showArtist: Boolean = false,
) {
    val moreAnchor = rememberMorphAnchor()
    Column(modifier.background(if (isCurrent) palette.rowHighlight else Color.Transparent).clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 8.dp).height(if (showArtist) 60.dp else 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(14.dp), contentAlignment = Alignment.Center) {
                if (isCurrent) Box(Modifier.size(6.dp).clip(CircleShape).background(palette.accent))
            }
            Box(Modifier.widthIn(min = 30.dp), contentAlignment = Alignment.CenterStart) {
                Text("$number", color = palette.accent, fontSize = 16.sp)
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = palette.label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showArtist) Text(track.artistText, color = palette.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier
                    .size(40.dp)
                    .then(moreAnchor.modifier)
                    .clickable(interactionSource = null, indication = null) {
                        moreAnchor.open(menu(), bare = true) {
                            Icon(painterResource(R.drawable.ic_more), null, tint = palette.label, modifier = Modifier.size(20.dp))
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_more), UiText.More(), tint = palette.label, modifier = Modifier.size(20.dp))
            }
        }
        HorizontalDivider(Modifier.padding(start = 56.dp, end = 8.dp), thickness = 0.5.dp, color = palette.divider)
    }
}

@Composable
fun TintedTrackSkeleton(palette: TintPalette, rows: Int = 6) {
    Column {
        repeat(rows) { i ->
            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 20.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Placeholder(palette, 14.dp, 14.dp)
                Spacer(Modifier.width(22.dp))
                Placeholder(palette, (120 + (i * 37) % 90).dp, 14.dp)
            }
            HorizontalDivider(Modifier.padding(start = 56.dp, end = 8.dp), thickness = 0.5.dp, color = palette.divider)
        }
    }
}

@Composable
fun TintedFooter(palette: TintPalette, lines: List<String>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.filter { it.isNotBlank() }.forEach { Text(it, color = palette.secondary, fontSize = 14.sp) }
    }
}

@Composable
fun TintedSectionTitle(
    palette: TintPalette,
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 20.dp, end = 16.dp, top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = palette.label, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 21.sp))
        if (onClick != null) Icon(painterResource(R.drawable.ic_chevron_right), null, tint = palette.secondary, modifier = Modifier.size(22.dp))
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            trailing()
    }
}

}
@Composable
fun TintedAlbumCard(palette: TintPalette, coverUrl: String?, title: String, caption: String, onClick: () -> Unit, width: Dp = 160.dp) {
    Column(Modifier.width(width).clickable(interactionSource = null, indication = null, onClick = onClick)) {
        FadeInCover(coverUrl, width, palette, Modifier.sharedCover(coverUrl), corner = 8.dp)
        Spacer(Modifier.height(6.dp))
        Text(title, color = palette.label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption.isNotBlank()) Text(caption, color = palette.secondary, fontSize = 13.sp, maxLines = 1)
    }
}
