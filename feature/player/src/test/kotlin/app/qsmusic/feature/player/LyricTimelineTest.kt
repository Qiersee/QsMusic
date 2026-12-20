package app.qsmusic.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricTimelineTest {
    @Test fun beforeFirstAndAfterLast() {
        assertEquals(-1, longArrayOf().lyricIndexAt(0))
        assertEquals(-1, longArrayOf(350).lyricIndexAt(349))
        assertEquals(0, longArrayOf(350).lyricIndexAt(Long.MAX_VALUE))
    }

    @Test fun arbitrarySeeksMatchLastApplicableRow() {
        val rows = LongArray(1200) { it / 3 * 650L }
        for (time in 262_000L downTo -500L step 37) {
            assertEquals(rows.indexOfLast { it <= time }, rows.lyricIndexAt(time))
        }
        assertEquals(5, rows.lyricIndexAt(650L))
    }
}
