package app.qsmusic.core.data.alignment

import app.qsmusic.core.data.alignment.neri.NeriCtcAligner
import app.qsmusic.core.data.alignment.neri.NeriLanguage
import app.qsmusic.core.data.alignment.neri.NeriMelRecorder
import app.qsmusic.core.data.alignment.neri.NeriScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class NeriAlignerTest {
    @Test
    fun melRecorderProducesNormalizedWindowWithTonePeak() {
        val sr = NeriMelRecorder.SAMPLE_RATE
        val audio = FloatArray(sr * 2) { i -> (0.25 * sin(2.0 * PI * 1000.0 * i / sr)).toFloat() }
        val rec = NeriMelRecorder(audio)
        assertEquals(1, rec.windowCount)
        assertEquals(100, rec.totalScoreFrames)

        val buf = ByteBuffer.allocateDirect(NeriMelRecorder.MEL_BANDS * NeriMelRecorder.WINDOW_MEL_FRAMES * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        rec.writeWindow(0, buf)

        // Check mid-tone frame (t = CONTEXT_MEL_FRAMES + 50 = 250): 1 kHz band must clearly exceed floor
        var maxBand = -1
        var maxVal = Float.NEGATIVE_INFINITY
        var minVal = Float.POSITIVE_INFINITY
        for (b in 0 until NeriMelRecorder.MEL_BANDS) {
            val v = buf.get(b * NeriMelRecorder.WINDOW_MEL_FRAMES + 250)
            if (v > maxVal) { maxVal = v; maxBand = b }
            if (v < minVal) minVal = v
        }
        assertTrue("Expected tone peak in mid mel band, got band=$maxBand val=$maxVal min=$minVal", maxBand in 20..50 && maxVal - minVal > 1.5f)
    }

    @Test
    fun ctcAlignerRecoversSyntheticWordOnsetsAndVoicingEnd() {
        val frames = 150 // 3.0 seconds @ 50 fps
        val symbols = NeriCtcAligner.SYMBOL_COUNT
        val stride = NeriCtcAligner.SCORE_COLUMNS
        val raw = ByteBuffer.allocateDirect(frames * stride * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        // Word 0: symbol 10 at frames 25..34 (500..700 ms)
        // Word 1: symbol 20 at frames 55..64 (1100..1300 ms)
        // Word 2: symbol 30 at frames 90..99 (1800..2000 ms), voicing continues until frame 115 (2300 ms)
        for (f in 0 until frames) {
            val activeSym = when (f) {
                in 25..34 -> 10
                in 55..64 -> 20
                in 90..99 -> 30
                else -> 0
            }
            val voiceLogit = if (f in 25..114) 4.0f else -4.0f
            for (s in 0 until symbols) {
                raw.put(if (s == activeSym) 6.0f else -4.0f)
            }
            raw.put(voiceLogit)
        }
        raw.rewind()

        val packed = ShortArray(frames * symbols)
        val voicing = FloatArray(frames)
        NeriCtcAligner.packWindowScores(raw, 0, 0, frames, symbols, stride, packed, voicing)
        val scores = NeriCtcAligner.FrameScores(packed, frames, symbols, voicing)

        val lyrics = NeriCtcAligner.NeriLyrics(
            symbols = intArrayOf(10, 20, 30),
            unitEnds = intArrayOf(1, 2, 3),
            lineEnds = intArrayOf(3),
        )
        assertTrue(lyrics.valid(symbols))

        val timing = NeriCtcAligner.timeSong(scores, lyrics, intArrayOf(500))
        assertTrue("Line should be trusted, conf=${timing.confidence[0]}", timing.trusted[0])
        assertTrue("Word 0 start=${timing.startMs[0]}", abs(timing.startMs[0] - 500) <= 60)
        assertTrue("Word 1 start=${timing.startMs[1]}", abs(timing.startMs[1] - 1100) <= 60)
        assertTrue("Word 2 start=${timing.startMs[2]}", abs(timing.startMs[2] - 1800) <= 60)
        assertTrue("Word 2 sustained end=${timing.endMs[2]}", timing.endMs[2] in 2200..2400)
    }

    @Test
    fun scriptDetectorAndUnitSplitterHandleMixedLanguages() {
        val units = NeriScript.splitUnits("你好 (yeah) world!")
        assertEquals(listOf("你", "好 ", "(yeah) ", "world!"), units.fold(Pair(0, mutableListOf<String>())) { (s, acc), e ->
            acc.add("你好 (yeah) world!".substring(s, e)); e to acc
        }.second)
        val brackets = NeriScript.bracketedUnits("你好 (yeah) world!", units)
        assertEquals(listOf(false, false, true, false), brackets.toList())

        val langs = NeriScript.detectLanguages(
            listOf(
                NeriScript.ScriptCount("夜に駆ける"),
                NeriScript.ScriptCount("騒がしい日々"),
                NeriScript.ScriptCount("hello world"),
            ),
        )
        assertEquals(listOf(NeriLanguage.JAPANESE, NeriLanguage.JAPANESE, NeriLanguage.ENGLISH), langs)
    }
}
