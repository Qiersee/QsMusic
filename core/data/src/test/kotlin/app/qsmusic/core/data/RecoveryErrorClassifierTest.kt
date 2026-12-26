package app.qsmusic.core.data

import app.qsmusic.core.data.Failure
import app.qsmusic.core.data.ProviderException
import app.qsmusic.core.data.SourceTimeoutException
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

class RecoveryErrorClassifierTest {
    @Test
    fun classifiesSourceTimeoutAndProviderExceptions() {
        assertEquals(FailureKind.Timeout, classifyDataError(SourceTimeoutException(8_000L), Source.YouTube).kind)
        assertEquals(FailureKind.PermissionRequired, classifyDataError(ProviderException(Failure.PermissionRequired), Source.Local).kind)
        assertEquals(FailureKind.AuthRequired, classifyDataError(ProviderException(Failure.SignInRequired), Source.Spotify).kind)
        assertEquals(FailureKind.Timeout, classifyDataError(ProviderException(Failure.Timeout), Source.YouTube).kind)
        assertEquals(FailureKind.ServerUnavailable, classifyDataError(ProviderException(Failure.Unavailable), Source.Local).kind)
        assertEquals(FailureKind.ParseError, classifyDataError(ProviderException(Failure.InvalidResponse), Source.Netease).kind)
    }

    @Test
    fun unwrapsNestedNetworkExceptionWithoutLeakingMessage() {
        val wrapped = RuntimeException("wrapper /private/token=123", IOException("https://secret.internal", ConnectException("host.internal")))
        val detail = classifyDataError(wrapped, Source.Kugou)
        assertEquals(FailureKind.Network, detail.kind)
        assertEquals(Source.Kugou, detail.source)
        val text = detail.formatCompact("Network")
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("token"))
        assertFalse(text.contains("host.internal"))
    }
}
