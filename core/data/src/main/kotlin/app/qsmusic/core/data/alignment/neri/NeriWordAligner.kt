package app.qsmusic.core.data.alignment.neri

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.data.alignment.AlignmentTimeline
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.pytorch.executorch.DType
import org.pytorch.executorch.EValue
import org.pytorch.executorch.Module
import org.pytorch.executorch.Tensor
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * End-to-end on-device singing word-level lyric aligner powered by `cwuom/neri-lyric-alignment` v3
 * running directly on ExecuTorch 1.5.1 (Mandarin + Cantonese + Japanese + English on mixed audio).
 */
internal class NeriWordAligner(private val modelDir: File) {
    private val primaryModel = File(modelDir, "nla-t-v3.pte")
    private val secondaryModel = File(modelDir, "nla-c-v3.pte")
    private val pronFile = File(modelDir, "nla-pron-v3.bin")

    private fun directFloatBuffer(count: Int): FloatBuffer =
        ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()

    suspend fun align(
        audio16k: FloatArray,
        lines: List<LyricLine>,
        timed: Boolean,
        onProgress: (Int) -> Unit,
    ): List<LyricLine> {
        val pron = NeriPronunciationTable.load(pronFile)
        val recorder = NeriMelRecorder(audio16k)
        if (recorder.windowCount == 0) return lines

        val modelFiles = listOfNotNull(
            primaryModel.takeIf { it.isFile && it.length() > 0L },
            secondaryModel.takeIf { it.isFile && it.length() > 0L },
        )
        check(modelFiles.isNotEmpty()) { "Missing nla-t-v3.pte" }

        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val scoreList = ArrayList<NeriCtcAligner.FrameScores>(modelFiles.size)
        val inputBuf = directFloatBuffer(NeriMelRecorder.MEL_BANDS * NeriMelRecorder.WINDOW_MEL_FRAMES)
        val inputTensor = Tensor.fromBlob(
            inputBuf,
            longArrayOf(1L, NeriMelRecorder.MEL_BANDS.toLong(), NeriMelRecorder.WINDOW_MEL_FRAMES.toLong()),
        )
        val fallbackOut = directFloatBuffer(NeriMelRecorder.SCORE_FRAMES_PER_WINDOW * NeriCtcAligner.SCORE_COLUMNS)

        val totalSteps = modelFiles.size * recorder.windowCount
        var completedSteps = 0

        for (file in modelFiles) {
            currentCoroutineContext().ensureActive()
            val packed = ShortArray(recorder.totalScoreFrames * NeriCtcAligner.SYMBOL_COUNT)
            val voicing = FloatArray(recorder.totalScoreFrames)

            val module = Module.load(file.absolutePath, Module.LOAD_MODE_MMAP, threads)
            try {
                module.loadMethod("forward")
                for (w in 0 until recorder.windowCount) {
                    currentCoroutineContext().ensureActive()
                    recorder.writeWindow(w, inputBuf)
                    val outTensor = module.forward(EValue.from(inputTensor)).firstOrNull()?.toTensor()
                        ?: error("ExecuTorch model returned no tensor")
                    check(outTensor.dtype() == DType.FLOAT) { "Unexpected dtype ${outTensor.dtype()}" }
                    val rawBuf = (outTensor.getRawDataBuffer() as? FloatBuffer)?.takeIf { it.isDirect }
                        ?: fallbackOut.also { it.clear(); outTensor.copyDataInto(it); it.rewind() }

                    val dstStart = w * NeriMelRecorder.CORE_SCORE_FRAMES
                    val count = min(NeriMelRecorder.CORE_SCORE_FRAMES, recorder.totalScoreFrames - dstStart)
                    if (count > 0) {
                        NeriCtcAligner.packWindowScores(
                            src = rawBuf,
                            srcFrameOffset = NeriMelRecorder.CONTEXT_SCORE_FRAMES,
                            dstFrameOffset = dstStart,
                            frameCount = count,
                            symbols = NeriCtcAligner.SYMBOL_COUNT,
                            stride = NeriCtcAligner.SCORE_COLUMNS,
                            packed = packed,
                            voicing = voicing,
                        )
                    }
                    completedSteps++
                    onProgress((completedSteps * 85 / totalSteps).coerceIn(1, 85))
                }
            } finally {
                module.destroy()
            }
            scoreList.add(NeriCtcAligner.FrameScores(packed, recorder.totalScoreFrames, NeriCtcAligner.SYMBOL_COUNT, voicing))
        }

        currentCoroutineContext().ensureActive()
        val scripts = lines.map { NeriScript.ScriptCount(NeriScript.pronounceable(it.text)) }
        val languages = NeriScript.detectLanguages(scripts)

        val primaryPlan = buildPlan(lines, scripts, languages, pron) ?: return lines
        val cantonesePlan = if (pron.hasCantonese && languages.any { it == NeriLanguage.MANDARIN }) {
            buildPlan(lines, scripts, languages.map { if (it == NeriLanguage.MANDARIN) NeriLanguage.CANTONESE else it }, pron)
        } else null

        fun runTiming(plan: AlignPlan): NeriCtcAligner.SongTiming {
            val lineStarts = if (timed) IntArray(plan.lineIndices.size) { i ->
                lines[plan.lineIndices[i]].startMs.toInt()
            } else IntArray(0)
            return if (scoreList.size >= 2) NeriCtcAligner.timeSongTwice(scoreList[0], scoreList[1], plan.lyrics, lineStarts)
            else NeriCtcAligner.timeSong(scoreList[0], plan.lyrics, lineStarts)
        }

        val primaryTiming = runTiming(primaryPlan)
        onProgress(92)
        val chosen = if (cantonesePlan != null) {
            currentCoroutineContext().ensureActive()
            val yueTiming = runTiming(cantonesePlan)
            if (scoreTiming(yueTiming) > scoreTiming(primaryTiming) + 0.015f) {
                cantonesePlan to yueTiming
            } else {
                primaryPlan to primaryTiming
            }
        } else {
            primaryPlan to primaryTiming
        }
        onProgress(100)

        return applyTiming(lines, chosen.first, chosen.second, audio16k.size / 16L)
    }

    private fun scoreTiming(timing: NeriCtcAligner.SongTiming): Float {
        if (timing.confidence.isEmpty()) return 0f
        val trustedCount = timing.trusted.count { it }
        val avgConf = timing.confidence.average().toFloat()
        return trustedCount.toFloat() / timing.confidence.size * 0.5f + avgConf
    }

    private class PlanLine(
        val lineIndex: Int,
        val unitEndsInText: IntArray,
        val activeUnits: IntArray,
    )

    private class AlignPlan(
        val lyrics: NeriCtcAligner.NeriLyrics,
        val lineIndices: IntArray,
        val planLines: List<PlanLine>,
    )

    private fun buildPlan(
        lines: List<LyricLine>,
        scripts: List<NeriScript.ScriptCount>,
        languages: List<NeriLanguage>,
        pron: NeriPronunciationTable,
    ): AlignPlan? {
        val symList = ArrayList<Int>(2048)
        val unitEndList = ArrayList<Int>(1024)
        val lineEndList = ArrayList<Int>(lines.size)
        val asideList = ArrayList<Boolean>(1024)
        val lineIndices = ArrayList<Int>(lines.size)
        val planLines = ArrayList<PlanLine>(lines.size)

        for (idx in lines.indices) {
            val text = lines[idx].text
            if (text.isBlank() || !scripts[idx].readable) continue
            val unitEnds = NeriScript.splitUnits(text)
            if (unitEnds.isEmpty()) continue
            val brackets = NeriScript.bracketedUnits(text, unitEnds)
            val pronText = NeriScript.pronounceable(text)
            val unitSyms = pron.read(pronText, unitEnds, languages[idx])

            val activeUnits = ArrayList<Int>(unitEnds.size)
            for (u in unitEnds.indices) {
                if (unitSyms[u].isNotEmpty()) activeUnits.add(u)
            }
            if (activeUnits.isEmpty()) continue
            val allAsides = activeUnits.all { brackets[it] }

            val keptActiveUnits = ArrayList<Int>(activeUnits.size)
            for (u in activeUnits) {
                for (s in unitSyms[u]) {
                    if (s in 1 until NeriCtcAligner.SYMBOL_COUNT) symList.add(s)
                }
                if (symList.size == (unitEndList.lastOrNull() ?: 0)) continue
                unitEndList.add(symList.size)
                asideList.add(if (allAsides) false else brackets[u])
                keptActiveUnits.add(u)
            }
            if (keptActiveUnits.isEmpty()) continue
            lineEndList.add(unitEndList.size)
            lineIndices.add(idx)
            planLines.add(PlanLine(idx, unitEnds, IntArray(keptActiveUnits.size) { keptActiveUnits[it] }))
        }
        if (lineEndList.isEmpty()) return null
        val lyrics = NeriCtcAligner.NeriLyrics(
            symbols = IntArray(symList.size) { symList[it] },
            unitEnds = IntArray(unitEndList.size) { unitEndList[it] },
            lineEnds = IntArray(lineEndList.size) { lineEndList[it] },
            asides = if (asideList.any { it }) BooleanArray(asideList.size) { asideList[it] } else BooleanArray(0),
        )
        if (!lyrics.valid(NeriCtcAligner.SYMBOL_COUNT)) return null
        return AlignPlan(lyrics, IntArray(lineIndices.size) { lineIndices[it] }, planLines)
    }

    private fun applyTiming(
        original: List<LyricLine>,
        plan: AlignPlan,
        timing: NeriCtcAligner.SongTiming,
        duration: Long,
    ): List<LyricLine> {
        val result = original.toMutableList()
        for ((i, planLine) in plan.planLines.withIndex()) {
            val line = original[planLine.lineIndex]
            val first = plan.lyrics.firstUnit(i)
            val start = timing.startMs[first].toLong()
            val end = minOf(timing.endMs[plan.lyrics.lineEnds[i] - 1].toLong(), duration)
            if (start < 0 || end <= start) continue
            val words = if (!timing.trusted[i]) emptyList() else AlignmentTimeline.words(
                line.text, planLine.unitEndsInText, planLine.activeUnits, first,
                timing.startMs, timing.endMs, duration,
            )
            result[planLine.lineIndex] = line.copy(startMs = start, durationMs = end - start, words = words)
        }
        return result
    }
}
