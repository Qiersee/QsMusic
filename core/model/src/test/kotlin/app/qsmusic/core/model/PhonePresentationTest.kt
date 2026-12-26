package app.qsmusic.core.model

import org.junit.Assert.*
import org.junit.Test

class PhonePresentationTest {
    @Test fun oldStylesKeepTheirChoicesAndOptIntoBlur() {
        val style = PlayerStyle(shape = ArtworkShape.Circle, shrink = false, actions = PlayerAction.entries.reversed(), compactCover = true)
        assertEquals(style, PlayerStyle.decode(style.encode().substringBeforeLast('|')))
        assertTrue(PlayerStyle.decode(null).trackBlur)
        assertEquals(style.copy(trackBlur = false), PlayerStyle.decode(style.copy(trackBlur = false).encode()))
    }

    @Test fun twoStageNoticesPreserveLongReadingTime() {
        assertEquals(3000L, PhoneNotices.durationMs("Tap to update"))
        assertEquals(3000L, PhoneNotices.durationMs("Done"))
        assertTrue(PhoneNotices.durationMs("x".repeat(64)) > 3000L)
        assertEquals(setOf("Feedback", "Release", "PlaybackError"),
            PhoneNotices.Kind.entries.filter { it.actionable }.map { it.name }.toSet())
    }

    @Test fun readingTimeIsBoundedBeforeAccessibilityAdjustment() {
        assertEquals(3000L, PhoneNotices.durationMs("已保存"))
        assertTrue(PhoneNotices.durationMs("已保存\n更多信息") > 3000L)
        assertTrue(PhoneNotices.durationMs("x".repeat(60)) > 3000L)
        assertEquals(15000L, PhoneNotices.durationMs("x".repeat(500)))
    }
}
