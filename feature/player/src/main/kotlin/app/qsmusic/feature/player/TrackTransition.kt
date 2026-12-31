package app.qsmusic.feature.player

import app.qsmusic.core.designsystem.component.rememberReducedMotion
import coil3.request.allowHardware
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.qsmusic.core.designsystem.component.sizedCover
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.Track
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.*

/** Build once per lyric revision. Seek in either direction without retaining the last frame's text. */
internal class InlineTimeline(private val lyrics: Lyrics) {
    private data class Cue(val index: Int, val start: Long, val end: Long, val text: String)
    private val cues = lyrics.lines.mapIndexedNotNull { index, line ->
        if (line.text.isBlank() || "纯音乐" in line.text) return@mapIndexedNotNull null
        val first = line.words.firstOrNull()?.startMs ?: line.startMs
        val end = line.words.maxOfOrNull { it.startMs + it.durationMs } ?: line.endMs
        if (end <= first) null else Cue(index, first, end, line.text)
    }.sortedBy { it.start }
    private val byLine = cues.associateBy { it.index }

    fun at(ms: Long): String {
        if (cues.isEmpty()) return ""
        val lead = byLine[lyrics.leadIndexAt(ms)]
        if (lead != null && ms >= lead.start && ms < lead.end) return lead.text
        val found = cues.binarySearchBy(ms) { it.start }
        val index = if (found >= 0) found else -found - 2
        val last = cues.getOrNull(index) ?: return ""
        if (ms < last.end) return last.text
        val next = cues.getOrNull(index + 1) ?: return ""
        return if (next.start - last.end <= 8_000L) last.text else ""
    }
}

@Composable
internal fun Modifier.trackTransition(key: String?, enabled: Boolean): Modifier {
    if (!enabled) return this
    var last by remember { mutableStateOf(key) }
    val phase = remember { Animatable(1f) }
    LaunchedEffect(key) {
        val change = last != null && key != null && last != key
        last = key
        if (change) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(295, easing = CubicBezierEasing(.18f, .76f, .24f, 1f)))
        } else phase.snapTo(1f)
    }
    return graphicsLayer {
        val fraction = 1f - phase.value
        alpha = 1f - .78f * fraction
        val r = 8.dp.toPx() * fraction
        renderEffect = if (r > .1f) BlurEffect(r, r, TileMode.Decal) else null
    }
}

// Only the large flying cover owns a retained frame. Queue cells must never borrow it.
@Composable
internal fun PlayerCover(track: Track, side: Dp, enabled: Boolean, modifier: Modifier) {
    if (!enabled) {
        Cover(track, side, modifier)
        return
    }
    val context = LocalContext.current
    val px = with(LocalDensity.current) { side.roundToPx() }.coerceAtLeast(64)
    val url = track.coverUrl?.takeIf { it.isNotBlank() }
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    val veil = remember { Animatable(0f) }
    val reveal = remember { Animatable(1f) }
    val drift = remember { Animatable(0f) }
    var settledUrl by remember { mutableStateOf<String?>(null) }
    // Lyric space changes animate the layout on every frame. Decode once per artwork.
    LaunchedEffect(url, track.key) {
        if (url == settledUrl && current != null && previous == null) {
            reveal.snapTo(1f)
            return@LaunchedEffect
        }
        val old = if (reveal.value < .5f) previous else current
        previous = old
        current = null
        reveal.snapTo(0f)
        val changed = old != null && settledUrl != url
        val soften = launch {
            if (changed) veil.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) else veil.snapTo(0f)
        }
        val flow = launch {
            if (changed) {
                drift.snapTo(0f)
                drift.animateTo(1f, infiniteRepeatable(tween(3300, easing = LinearEasing), RepeatMode.Reverse))
            }
        }
        // Some sources publish the track before they publish its artwork URL.
        if (old != null && url == null) delay(650)
        val next = url?.let {
            val request = ImageRequest.Builder(context).data(sizedCover(it, px)).size(px).allowHardware(false).build()
            withContext(Dispatchers.IO) {
                (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
            }
        }
        ensureActive()
        soften.join()
        current = next
        settledUrl = url
        if (changed || old == null) reveal.animateTo(1f, tween(365, easing = CubicBezierEasing(.22f, .7f, .24f, 1f))) else reveal.snapTo(1f)
        previous = null
        flow.cancel()
        veil.snapTo(0f)
    }
    Box(modifier.fillMaxSize().clipToBounds().background(PlayerPanel.group)) {
        previous?.let { frame ->
            Image(frame, null, Modifier.fillMaxSize().graphicsLayer {
                val f = veil.value
                val r = (18f + drift.value * 5f).dp.toPx() * f
                // Keep the frame fixed, gently vary the diffusion while waiting for artwork.
                renderEffect = if (r > .1f) BlurEffect(r, r * (1f + .15f * drift.value), TileMode.Clamp) else null
                alpha = 1f - reveal.value
            }, contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = reveal.value
            val r = 16.dp.toPx() * (1f - reveal.value)
            renderEffect = if (r > .1f) BlurEffect(r, r, TileMode.Clamp) else null
        }) {
            val frame = current
            if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else if (reveal.value > 0f) Cover(track.copy(coverUrl = null), side)
        }
    }
}

@Composable
internal fun Modifier.revealMatches(generation: Int): Modifier {
    if (generation == 0 || rememberReducedMotion()) return this
    val progress = remember(generation) { Animatable(0f) }
    LaunchedEffect(progress) {
        progress.animateTo(1f, tween(330, easing = CubicBezierEasing(.2f, .7f, .25f, 1f)))
    }
    return graphicsLayer {
        val remaining = 1f - progress.value
        alpha = progress.value
        translationY = 14.dp.toPx() * remaining
        val radius = 8.dp.toPx() * remaining
        renderEffect = if (radius > .1f) BlurEffect(radius, radius, TileMode.Decal) else null
    }
}
