package app.qsmusic.core.designsystem.component

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.classifyHttpStatus
import app.qsmusic.core.model.classifyThrowable
import app.qsmusic.core.model.sanitizeErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class RecoveryFailurePolicyTest {
    @Test
    fun classifiesNetworkAndTimeoutWithoutReadingRawMessage() {
        val host = classifyThrowable(UnknownHostException("music.163.com/secret?token=abc"), Source.Netease)
        assertEquals(FailureKind.Network, host.kind)
        val formatted = host.formatCompact("Network")
        assertFalse(formatted.contains("163.com"))
        assertFalse(formatted.contains("token"))

        val timeout = classifyThrowable(SocketTimeoutException("timed out at https://api.spotify.com"), Source.Spotify)
        assertEquals(FailureKind.Timeout, timeout.kind)
        assertFalse(timeout.formatCompact("Timeout").contains("spotify.com"))
    }

    @Test
    fun unknownExceptionNeverGuessesOfflineOrAuth() {
        val detail = classifyThrowable(IllegalStateException("Network offline 401 unauthorized token=xyz"))
        assertEquals(FailureKind.Unknown, detail.kind)
        assertFalse(detail.formatCompact("Unavailable").contains("token"))
    }

    @Test
    fun sanitizesDangerousCodesAndPreservesSafeCodes() {
        assertNull(sanitizeErrorCode("https://api.example.com/v1"))
        assertNull(sanitizeErrorCode("music.163.com"))
        assertNull(sanitizeErrorCode("Bearer_secret123"))
        assertNull(sanitizeErrorCode("/storage/emulated/0/Music/a.lrc"))
        assertNull(sanitizeErrorCode("too many spaces here"))
        assertEquals("ERR_4001", sanitizeErrorCode("ERR_4001"))
        assertEquals("E-503", sanitizeErrorCode("E-503"))
    }

    @Test
    fun mapsHttpStatusDeterministically() {
        assertEquals(FailureKind.AuthExpired, classifyHttpStatus(401))
        assertEquals(FailureKind.AuthRequired, classifyHttpStatus(403))
        assertEquals(FailureKind.RateLimited, classifyHttpStatus(429))
        assertEquals(FailureKind.ServerUnavailable, classifyHttpStatus(503))
        assertEquals(FailureKind.Unknown, classifyHttpStatus(418))
    }

    @Test
    fun diagnosticDetailFormatContainsOnlySanitizedMetadata() {
        val d = DiagnosticDetail(Source.QQ, FailureKind.ServerUnavailable, httpCode = 502, errorCode = "https://bad.host/x")
        assertNull(d.sanitizedCode)
        assertEquals("${Source.QQ.label} · Server · HTTP 502", d.formatCompact("Server"))
    }
}
