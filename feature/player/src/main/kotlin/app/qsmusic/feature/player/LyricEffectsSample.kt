package app.qsmusic.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.qsmusic.core.designsystem.component.LocalAmbientMotionPaused
import app.qsmusic.core.designsystem.theme.LocalFontScope
import app.qsmusic.core.designsystem.theme.Qs
import app.qsmusic.core.model.AppSettings
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.Lyrics
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val phraseLengths = longArrayOf(3100, 2800, 920, 1100)
private val cycleMs = phraseLengths.sum()
private val loopMs = 2 * cycleMs
private val firstMs = cycleMs + 940L

/** A self-contained clock keeps the display settings independent of the playback session. */
@Composable
fun LyricEffectsSample(settings: AppSettings) {
    val lyrics = remember { samplePhrases() }
    val clock = remember { mutableLongStateOf(firstMs + 1_030L) }
    val position = remember(clock) { { clock.longValue } }
    val density = LocalDensity.current
    val style = settings.personalization.player
    val owner = LocalLifecycleOwner.current
    val motion = rememberMotionEnabled()
    var visible by remember { mutableStateOf(false) }
    val paused by LocalAmbientMotionPaused.current
    val running = visible && motion && !paused
    LaunchedEffect(owner, running, settings.powerSaving) {
        if (!running) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val start = withFrameNanos { it }
            val progress = clock.longValue - firstMs
            while (isActive) {
                if (settings.powerSaving) delay(48)
                val elapsed = (withFrameNanos { it } - start) / 1_000_000L
                clock.longValue = firstMs + (progress + elapsed) % loopMs
            }
        }
    }
    val color = Qs.colors.accent
    val background = remember(color) {
        Brush.linearGradient(listOf(lerp(Color.Black, color, .45f), Color(0xFF171723)))
    }
    Box(Modifier.fillMaxWidth().height(190.dp).background(background).onGloballyPositioned {
        val bounds = it.boundsInWindow()
        visible = bounds.width > 1 && bounds.height > 1
    }) {
        val scale = (density.fontScale * style.lyricSize / 100f * .75f).coerceIn(.50f, 1.05f)
        CompositionLocalProvider(
            LocalFontScope provides "lyrics",
            LocalDensity provides Density(density.density, scale),
        ) {
            AppleLyrics(
                lineGap = (style.lineGap * .58f).roundToInt(),
                scrubbing = false,
                letterLyrics = settings.letterLyrics,
                effects = settings.lyricEffects,
                motionAllowed = motion,
                sweep = settings.lyricSweep,
                rebound = settings.lyricRebound,
                powerSaving = settings.powerSaving,
                lyrics = lyrics,
                positionProvider = position,
                readings = emptyMap(),
                showTranslation = settings.showTranslation,
                bottomInset = 0.dp,
                onRetry = {},
                onSeek = {},
                alignment = settings.lyricAlignment,
                interactive = false,
            )
        }
    }
}

private fun samplePhrases(): Lyrics {
    val phrases = listOf(
        listOf("听", "见", "风", "的", "声", "音"),
        listOf("Across ", "the ", "river"),
        listOf("穿", "过", "树", "影"),
        listOf("Morning ", "light"),
    )
    // Leave identical neighbours on each side of the loop. Reset during a steady note.
    val lines = List(18) { i ->
        val words = phrases[i % phrases.size]
        val index = i % phrases.size
        val start = i / phrases.size * cycleMs + phraseLengths.take(index).sum()
        val lineMs = phraseLengths[index]
        val lead = minOf(1_180L, lineMs * 2 / 3) / (words.size - 1)
        LyricLine(
            startMs = start,
            durationMs = lineMs,
            text = words.joinToString(""),
            words = words.mapIndexed { j, word ->
                val length = if (j == words.lastIndex) lineMs - j * lead else lead
                LyricWord(start + j * lead, length, word)
            },
            translation = if (i % phrases.size == 1) "越过河流" else null,
        )
    }
    return Lyrics(lines, isWordSynced = true)
}
