package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneContentLayoutTest {
    @Test fun libraryGridKeepsMarginsAndUsableCovers() {
        assertEquals(2, PhoneContentLayout.libraryColumns(320))
        assertEquals(3, PhoneContentLayout.libraryColumns(360))
        assertEquals(4, PhoneContentLayout.libraryColumns(480))
        for (w in 280..600) {
            val n = PhoneContentLayout.libraryColumns(w)
            assertTrue(w - 28 - (n - 1) * 12 >= 100 * n)
        }
    }

    @Test fun shortShelvesKeepFollowingActionsVisible() {
        assertEquals(2, PhoneContentLayout.shelfRows(559))
        assertEquals(3, PhoneContentLayout.shelfRows(640))
        assertEquals(4, PhoneContentLayout.shelfRows(720))
        for (w in 280..600) assertTrue(2 * PhoneContentLayout.shelfCover(w) + 52 <= w)
    }

    @Test fun recognitionLeavesSpaceForResultsAndPermissionActions() {
        for (h in 260..820) {
            assertTrue(PhoneContentLayout.recognitionSize(320, h, true) + 196 <= h)
            assertTrue(PhoneContentLayout.recognitionSize(320, h, false) + 162 <= h)
        }
        assertEquals(168, PhoneContentLayout.recognitionSize(360, 510, true))
        assertEquals(284, PhoneContentLayout.recognitionSize(360, 510, false))
    }
}
