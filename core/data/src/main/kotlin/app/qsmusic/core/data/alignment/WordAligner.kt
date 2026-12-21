package app.qsmusic.core.data.alignment

import app.qsmusic.core.model.*
import com.k2fsa.sherpa.onnx.ForcedAligner
import com.k2fsa.sherpa.onnx.ForcedAlignerConfig
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.roundToLong

internal class WordAligner(folder: File) : AutoCloseable {
    private val aligner = ForcedAligner(config = ForcedAlignerConfig(
        modelDir = folder.path, lexicon = File(folder, "lexicon.txt").path,
    ))

    private fun infer(audio: FloatArray, text: String, offset: Long): List<Boundary> {
        val stream = aligner.createStream()
        try {
            stream.acceptWaveform(audio, 16000)
            val result = aligner.compute(stream, text)
            return result.tiers.firstOrNull { it.name == "words" }?.intervals.orEmpty()
                .filter { it.text.isNotBlank() }.map {
                    Boundary(it.text, offset + (it.start * 1000).roundToLong(), offset + (it.end * 1000).roundToLong())
                }
        } finally { stream.release() }
    }

    suspend fun align(
        audio: FloatArray, model: AlignmentModel, lines: List<LyricLine>, timed: Boolean,
        progress: (Int) -> Unit,
    ): List<LyricLine> {
        val duration = audio.size / 16L
        val tokenSets = lines.map { Timing.tokens(it.text, model) }
        fun transcript(index: Int) = tokenSets[index].joinToString(
            if (model == AlignmentModel.Mandarin) "" else " "
        ) { it.value.replace('’', '\'') }
        if (!timed) {
            require(duration <= 300000 && tokenSets.sumOf { it.size } in 1..1500)
            val bounds = infer(audio, lines.indices.joinToString(" ") { transcript(it) }, 0)
            check(bounds.size == tokenSets.sumOf { it.size })
            var from = 0
            return lines.mapIndexed { i, line ->
                currentCoroutineContext().ensureActive()
                val until = from + tokenSets[i].size
                val words = Timing.words(line.text, model, bounds.subList(from, until))
                from = until
                check(words.isNotEmpty())
                val start = words.first().startMs
                line.copy(startMs = start, durationMs = words.last().startMs + words.last().durationMs - start, words = words)
            }
        }
        return lines.mapIndexed { i, line ->
            currentCoroutineContext().ensureActive()
            progress(10 + 89 * i / lines.size)
            val start = line.startMs.coerceIn(0, duration)
            val next = lines.getOrNull(i + 1)?.startMs ?: duration
            val end = minOf(next, duration, start + 30000)
            if (line.words.isNotEmpty() || end - start < 300 || tokenSets[i].size !in 1..120 || next - start > 30000 && i < lines.lastIndex)
                return@mapIndexed line
            val segment = audio.copyOfRange(start.toInt() * 16, end.toInt() * 16)
            val bounds = try { infer(segment, transcript(i), start) } catch (_: RuntimeException) { return@mapIndexed line }
            val words = Timing.words(line.text, model, bounds)
            if (words.isEmpty() || words.last().startMs >= end) line
            else line.copy(words = words, durationMs = maxOf(line.durationMs, words.last().startMs + words.last().durationMs - start))
        }
    }

    override fun close() = aligner.release()
}
