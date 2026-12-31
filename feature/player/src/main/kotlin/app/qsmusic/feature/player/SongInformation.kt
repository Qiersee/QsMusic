package app.qsmusic.feature.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qsmusic.core.data.artist.SongInfo
import app.qsmusic.core.designsystem.component.Artwork
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.Track
import app.qsmusic.core.model.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun SongInformation(
    track: Track, settings: AppSettings, player: PlayerViewModel,
    background: Color, ink: Color, muted: Color, divider: Color,
) {
    var retry by remember { mutableIntStateOf(0) }
    val info by produceState(
        SongInfo(track.album, track.artistText, sources = setOf(track.source)), retry, settings.platformFeatures,
    ) {
        try {
            withTimeoutOrNull(10_000) {
                player.songInfo(track, settings).collect { value = it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Retain the last verified fields when a catalog fails.
        }
        value = value.copy(loading = false)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Artwork(track.coverUrl, size = 76.dp, corner = 12.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(track.title, color = ink, fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            if (info.artist.isNotBlank()) Text(info.artist, fontSize = 15.sp, color = muted)
        }
    }
    SheetGroup(background) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            val fields = listOfNotNull(
                stringResource(R.string.song_album) to info.album.ifBlank { "—" },
                stringResource(R.string.song_year) to (info.year?.toString() ?: "—"),
                info.label?.let { stringResource(R.string.song_label) to it },
                track.durationMs.takeIf { it > 0 }?.let {
                    val seconds = it / 1000
                    stringResource(R.string.song_duration) to "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                },
            )
            fields.forEachIndexed { index, (label, content) ->
                if (index > 0) HorizontalDivider(thickness = .5.dp, color = divider)
                Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.weight(.36f), color = muted, fontSize = 14.sp)
                    Text(content, Modifier.weight(.64f), color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
    info.description?.let { body ->
        SelectionContainer(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(body.trim(), fontSize = 15.sp, lineHeight = 23.sp, color = ink)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(info.sources.joinToString(" · ") { it.label }, Modifier.weight(1f), color = muted, fontSize = 13.sp)
        if (info.loading) CircularProgressIndicator(Modifier.size(16.dp), color = muted, strokeWidth = 2.dp)
        else if (info.description == null || info.year == null) {
            TextButton(onClick = { retry++ }) { Text(UiText.Retry(), color = ink, fontSize = 14.sp) }
        }
    }
}
