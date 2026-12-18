package app.qsmusic.core.data.log

import org.junit.Assert.*
import org.junit.Test

class RedactionTest {
    @Test fun hidesEntireSensitiveLineAndPreservesNextEvent() {
        for (line in listOf("Authorization: Bearer example", "Cookie: a=1; b=example",
            """{"access_token":"example"}""", "https://test.invalid/?api_key=example")) {
            val result = AppLogger.redact(line + "\nPlayback resumed")
            assertFalse(result.contains("example"))
            assertTrue(result.endsWith("=***\nPlayback resumed"))
        }
        assertEquals("task=done", AppLogger.redact("task=done"))
    }
}
