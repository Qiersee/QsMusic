package app.qsmusic.core.data.player

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class EffectsTest {
    @Test fun limiterIsContinuousAndSymmetric() {
        var previous = 0f
        for (i in 0..100000) {
            val x = i / 10000f
            val y = AudioEffectsEngine.limit(x)
            assertTrue(y in previous..0.9991f)
            assertTrue(y - previous < 0.00011f)
            assertEquals(-y, AudioEffectsEngine.limit(-x), 0f)
            previous = y
        }
    }

    @Test fun normalizationDoesNotDependOnBufferSize() {
        fun render(chunk: Int): ShortArray {
            val processor = AudioEffectsEngine.createProcessor()
            processor.configure(AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
            processor.flush()
            val result = ShortArray(44100 * 6)
            val buffer = ByteBuffer.allocateDirect(chunk * 2).order(ByteOrder.nativeOrder())
            for (start in result.indices step chunk) {
                buffer.clear()
                val end = minOf(start + chunk, result.size)
                for (i in start until end) buffer.putShort((sin(i / 2 * 0.13) * 30000).toInt().toShort())
                buffer.flip()
                processor.queueInput(buffer)
                processor.output.asShortBuffer().get(result, start, end - start)
            }
            assertTrue(result.indices.step(2).all { result[it] == result[it+1] })
            return result
        }
        AudioEffectsEngine.updateSettings(true, List(10) { 9f }, true)
        try {
            assertArrayEquals(render(256), render(3072))
        } finally {
            AudioEffectsEngine.updateSettings(false, emptyList(), false)
        }
    }
}
