package app.qsmusic.core.data.log

import org.junit.Assert.*
import org.junit.Test

class PlaybackTraceTest {
    @Test fun diagnosticsOnlyAllowTypedEvents() {
        val line = "2026-12-19 00:43:15.003 [W/Spotify] #38 +24000ms SCRIPT DNS code=-2"
        assertEquals(line, PlaybackTrace.summary(line))
        for (bad in listOf("Spotify", "SCRIPT", "DNS", "-2")) {
            assertNull(PlaybackTrace.summary(line.replace(bad, "private")))
        }
        assertNull(PlaybackTrace.summary(line + " https://example.com"))
        assertNull(PlaybackTrace.summary(line + "\nsecret"))
    }

    @Test fun boundedStartupRetries() {
        for (error in listOf(ResultCode.SCRIPT_FAILED, ResultCode.RENDERER_GONE, ResultCode.TIMEOUT)) {
            assertTrue(retryStartup(error, 4000))
            assertFalse(retryStartup(error, 3999))
        }
        for (error in listOf(ResultCode.ACCOUNT, ResultCode.AUTH_FAILED, ResultCode.UNSUPPORTED, ResultCode.TLS, ResultCode.BLOCKED)) {
            assertFalse(retryStartup(error, 24000))
        }
    }

    @Test fun httpStatusCategories() {
        assertEquals(ResultCode.OK, httpResult(204))
        assertEquals(ResultCode.AUTH_FAILED, httpResult(401))
        assertEquals(ResultCode.DENIED, httpResult(403))
        assertEquals(ResultCode.RATE_LIMIT, httpResult(429))
        assertEquals(ResultCode.SERVER, httpResult(503))
        assertEquals(ResultCode.TIMEOUT, httpResult(504))
    }

    @Test fun nestedFailures() {
        assertEquals(ResultCode.DNS, failureKind(java.io.IOException(java.net.UnknownHostException())))
        assertEquals(ResultCode.TLS, failureKind(javax.net.ssl.SSLException("private")))
        assertEquals(ResultCode.TIMEOUT, failureKind(java.net.SocketTimeoutException()))
    }
}
