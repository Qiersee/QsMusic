package app.qsmusic.core.designsystem.component

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.designsystem.R
import app.qsmusic.core.model.Track
import app.qsmusic.core.designsystem.theme.Qs

private val OnDarkTextShadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1.5f), 4f)

@Composable
fun CollectionHeader(
    coverUrl: String?,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onSubtitle: (() -> Unit)? = null,
    meta: String? = null,
    description: String? = null,
    playEnabled: Boolean = true,
    onDark: Boolean = false,
    coverContent: (@Composable () -> Unit)? = null,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    val primary = if (onDark) Color.White else Qs.colors.label
    val secondary = if (onDark) Color.White.copy(alpha = 0.75f) else Qs.colors.secondaryLabel
    val subColor = if (onDark) Color.White.copy(alpha = 0.88f) else Qs.colors.accent
    val textShadow = if (onDark) OnDarkTextShadow else null
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(top = 8.dp).shadow(18.dp, RoundedCornerShape(10.dp), clip = false)) {
            if (coverContent != null) coverContent()
            else Artwork(coverUrl, 250.dp, Modifier.sharedCover(coverUrl), corner = 10.dp)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            title,
            pageTitle = true,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold, shadow = textShadow),
            color = primary,
            textAlign = TextAlign.Center,
        )
        subtitle?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Normal, shadow = textShadow),
                color = subColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .then(if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        meta?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium, shadow = textShadow), color = secondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        PlayShuffleButtons(onPlay, onShuffle, enabled = playEnabled, onDark = onDark)
        description?.let {
            Spacer(Modifier.height(14.dp))
            ExpandableText(it, color = secondary, moreColor = primary)
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun PlayShuffleButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onDark: Boolean = false,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        WideButton(UiText.Play(), R.drawable.ic_play, onPlay, Modifier.weight(1f), enabled, onDark)
        WideButton(UiText.Shuffle(), R.drawable.ic_shuffle, onShuffle, Modifier.weight(1f), enabled, onDark)
    }
}

@Composable
private fun WideButton(text: String, icon: Int, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, onDark: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tint = if (onDark) Color.White else Qs.colors.accent
    val bg = if (onDark) Color.White.copy(alpha = 0.16f) else Qs.colors.fill
    Row(
        modifier
            .graphicsLayer {
                val s = if (pressed) 0.96f else 1f
                scaleX = s; scaleY = s
                alpha = if (enabled) 1f else 0.45f
            }
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = tint, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, shadow = if (onDark) OnDarkTextShadow else null))
    }
}

@Composable
fun ExpandableText(
    text: String,
    modifier: Modifier = Modifier,
    collapsedLines: Int = 3,
    color: androidx.compose.ui.graphics.Color = Qs.colors.secondaryLabel,
    moreColor: androidx.compose.ui.graphics.Color = Qs.colors.label,
) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().animateContentSize().clickable(interactionSource = null, indication = null) { expanded = !expanded }) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (!expanded) Text(UiText.More(), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = moreColor)
    }
}

@Composable
fun NumberedTrackRow(
    number: Int,
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArtist: Boolean = false,
    isCurrent: Boolean = false,
) {
    Column(modifier.clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.widthIn(min = 28.dp), contentAlignment = Alignment.CenterStart) {
                if (isCurrent) {
                    Icon(painterResource(R.drawable.ic_volume_up), null, tint = Qs.colors.accent, modifier = Modifier.size(16.dp))
                } else {
                    Text("$number", style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isCurrent) Qs.colors.accent else Qs.colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showArtist) {
                    Text(track.artistText, style = MaterialTheme.typography.bodySmall, color = Qs.colors.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 56.dp), thickness = 0.5.dp, color = Qs.colors.separator.copy(alpha = 0.4f))
    }
}

@Composable
fun CollectionFooter(lines: List<String>, modifier: Modifier = Modifier, onDark: Boolean = false) {
    val color = if (onDark) Color.White.copy(alpha = 0.72f) else Qs.colors.secondaryLabel
    val shadow = if (onDark) OnDarkTextShadow else null
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        lines.filter { it.isNotBlank() }.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, shadow = shadow), color = color)
        }
    }
}

fun songsSummary(tracks: List<Track>): String {
    val minutes = (tracks.sumOf { it.durationMs } / 60_000).toInt()
    return if (minutes >= 60) UiText.SongCount(tracks.size) + " · " + UiText.Hours(minutes / 60) + " " + UiText.Minutes(minutes % 60) else UiText.SongCount(tracks.size) + " · " + UiText.Minutes(minutes)
}
