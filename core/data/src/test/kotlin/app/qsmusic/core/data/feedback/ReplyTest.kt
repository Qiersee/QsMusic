package app.qsmusic.core.data.feedback

import org.junit.Assert.*
import org.junit.Test

class ReplyTest {
    @Test fun onlyOpenUnreadReplies() {
        for (status in 0..5) assertEquals(status < 4, hasNewReply(status, 3, 2, 2, 1, false))
        assertFalse(hasNewReply(1, 3, 3, 2, 1, true))
        assertFalse(hasNewReply(1, 3, 2, 1, 1, false))
    }

    @Test fun existingInstallation() {
        assertTrue(hasNewReply(0, 1, 0, 1, -1, false))
        assertTrue(hasNewReply(2, 4, 3, 1, -1, true))
        assertFalse(hasNewReply(3, 2, 1, 1, -1, false))
        assertFalse(hasNewReply(3, 1, 0, 0, -1, false))
    }
}
