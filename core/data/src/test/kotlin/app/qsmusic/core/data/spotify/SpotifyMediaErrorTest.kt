package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback.Failure
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SpotifyMediaErrorTest {
    private fun classify(body: String, status: Int = 403, header: String? = null): ResultCode {
        val response = Response.Builder().request(Request.Builder().url("https://example.test").build())
            .protocol(Protocol.HTTP_1_1).code(status).message("redacted").body(body.toResponseBody())
            .apply { if (header != null) header("WWW-Authenticate", header) }.build()
        return response.use {
            val error = SpotifyMediaError.rejection(it)
            assertEquals(status, error.status)
            assertNull(error.message)
            assertFalse(error.toString().contains("secret"))
            SpotifyMediaError.result(error.stage, error.status)
        }
    }

    @Test fun bearerScopeWinsOverBody() {
        assertEquals(ResultCode.INSUFFICIENT_SCOPE, classify("""{"error":"invalid_token"}""",
            header = """Bearer realm="test", error="insufficient_scope", scope="secret""""))
    }

    @Test fun structuredReasons() {
        assertEquals(ResultCode.SUBSCRIPTION, classify("""{"error":{"reason":"PREMIUM_REQUIRED"}}"""))
        assertEquals(ResultCode.MARKET, classify("""{"reason":"NOT_AVAILABLE_IN_MARKET"}"""))
        assertEquals(ResultCode.INVALID_TOKEN, classify("""{"error":"invalid_token"}""", 401))
        assertEquals(ResultCode.INSUFFICIENT_SCOPE, classify("""{"error":{"message":"Insufficient client scope"}}"""))
    }

    @Test fun unknownRefusalsStayUnclassified() {
        for (body in listOf("", "<html>secret</html>", """{"message":"secret: premium required"}""",
            """{"error":"secret"}""", " ".repeat(8300) + """{"error":"invalid_token"}""")) {
            assertEquals(ResultCode.DENIED, classify(body))
        }
    }

    @Test fun unrelatedResponsesKeepTheirStatus() {
        assertEquals(ResultCode.RATE_LIMIT, classify("""{"reason":"PREMIUM_REQUIRED"}""",429))
        assertEquals(ResultCode.AUTH_FAILED, classify("",401))
        assertEquals(ResultCode.PLAYBACK_FAILED, SpotifyMediaError.result(Failure.MEDIA,0))
    }
}
