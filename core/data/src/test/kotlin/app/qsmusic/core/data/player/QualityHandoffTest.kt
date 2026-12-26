package app.qsmusic.core.data.player

import org.junit.Assert.*
import org.junit.Test

class QualityHandoffTest {
    @Test fun onlySelectableNativeStreams() {
        for (source in listOf("netease", "kugou", "qq", "qishui", "bilibili"))
            assertTrue(QualityHandoff.supported(source + ":123"))
        for (source in listOf("spotify", "applemusic", "youtube", "local", "other"))
            assertFalse(QualityHandoff.supported(source + ":123"))
    }

    @Test fun protectQueueTransitionAndRejectWrongVersions() {
        assertFalse(QualityHandoff.room(4400, 0))
        assertTrue(QualityHandoff.room(7000, 0))
        assertFalse(QualityHandoff.room(7000, 3000))
        assertFalse(QualityHandoff.compatible(180000, 30000))
        assertFalse(QualityHandoff.compatible(-1, -1))
        assertTrue(QualityHandoff.compatible(180000, 180035))
    }

    @Test fun skewCorrectedBeforeMixing() {
        assertTrue(QualityHandoff.mutedSpeed(-70) > 1f)
        assertTrue(QualityHandoff.mutedSpeed(70) < 1f)
        assertEquals(1f, QualityHandoff.mutedSpeed(0), 0f)
        val levels = (-1L..QualityHandoff.fadeMs + 1).map(QualityHandoff::gain)
        assertEquals(0f, levels.first(), 0f)
        assertEquals(1f, levels.last(), 0f)
        assertTrue(levels.zipWithNext().all { (a, b) -> a <= b })
    }
}
