package app.qsmusic.core.data

import app.qsmusic.core.data.recognize.ShazamSignature
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShazamSignatureTest {
    @Test fun signsDeterministicAudio() {
        val random = Random(47)
        val samples = ShortArray(16000 * 6) { random.nextInt(-12000, 12001).toShort() }
        val signature = ShazamSignature().apply { feed(samples) }
        assertTrue(signature.peakCount() > 50)
        assertTrue(signature.uri().startsWith("data:audio/vnd.shazam.sig;base64,"))
        assertEquals(signature.uri(), ShazamSignature().apply { feed(samples) }.uri())
    }
}
