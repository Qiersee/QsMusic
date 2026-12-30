package app.qsmusic.core.data.log

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicInteger

internal enum class Engine { Spotify, AppleMusic, Media3, Resolver, YouTube,
    SpotifyApi, SpotifyAuth, AppleMusicApi, YouTubeMusicApi, YouTubeStreams, QqMusicApi,
    NeteaseApi, QishuiApi, KugouApi, BilibiliApi, BilibiliSponsorBlock, LastFmClient,
    SongRecognizer, OfflineDownloads, LyricsRepository, PlaybackService, FeedbackClient, TidalArtwork, LyricAlignment }
internal enum class Step {
    START, AUTH, WEBVIEW, BRIDGE, PAGE, SCRIPT, SDK, MEDIA_PERMISSION, CONNECT, CREDENTIAL,
    READY, DEVICE, COMMAND, FIRST_STATE, POSITION, PAUSE, RESUME, SEEK, STOP, RELEASE,
    RENDERER, WATCHDOG, RETRY, MATCH, CALL_GUARD, BUFFERING, IDLE, ENDED, PLAYING, TRACK, RESOLVE, HTTP, STREAM, LOOKUP, SOCKET, HANDSHAKE, RESPONSE, KG_CONCEPT, KG_PLAY, KG_PRIV, KG_MOBILE, QS_PC, QS_ACCOUNT, QS_WEB
}
internal enum class ResultCode {
    BEGIN, OK, WAIT, CANCELLED, TIMEOUT, ERROR, SLOW, RATE_LIMIT, BLOCKED, DENIED, UNSUPPORTED,
    SCRIPT_FAILED, JS_FAILED, RENDERER_GONE, CONNECT_FAILED, ACCOUNT, AUTH_FAILED,
    INSUFFICIENT_SCOPE, SUBSCRIPTION, MARKET, INVALID_TOKEN,
    PLAYBACK_FAILED, AUTOPLAY, NETWORK, DNS, TLS, SERVER, IO, DECODER, DRM, NOT_READY, UNAVAILABLE, PREVIEW, MISMATCH
}

internal class PlaybackTrace(private val engine: Engine) {
    private val start = SystemClock.elapsedRealtime()
    private val number = counter.incrementAndGet()
    fun mark(step: Step, result: ResultCode = ResultCode.OK, code: Int = 0) {
        if (!AppLogger.isEnabled()) return
        val elapsed = SystemClock.elapsedRealtime() - start
        val text = "#$number +${elapsed}ms $step $result code=$code"
        when (result) {
            ResultCode.BEGIN, ResultCode.OK, ResultCode.WAIT, ResultCode.CANCELLED -> AppLogger.i(engine.name, text)
            else -> AppLogger.w(engine.name, text)
        }
    }

    companion object {
        private val counter = AtomicInteger()
        private val entry = Regex("""^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}) \[([IWE])/(\w+)] #(\d{1,10}) \+(\d{1,15})ms (\w+) (\w+) code=(-?\d{1,10})$""")
        fun summary(line: String): String? {
            val parts = entry.matchEntire(line)?.groupValues ?: return null
            if (Engine.entries.none { it.name == parts[3] } || Step.entries.none { it.name == parts[6] } ||
                ResultCode.entries.none { it.name == parts[7] }) return null
            return line
        }
    }
}

internal fun failureKind(error: Throwable): ResultCode {
    val causes = generateSequence(error) { it.cause }.take(8).toList()
    return when {
        causes.any { it is java.net.UnknownHostException } -> ResultCode.DNS
        causes.any { it is javax.net.ssl.SSLException } -> ResultCode.TLS
        causes.any { it is java.net.SocketTimeoutException } -> ResultCode.TIMEOUT
        causes.any { it is java.net.ConnectException } -> ResultCode.NETWORK
        causes.any { it is java.io.IOException } -> ResultCode.IO
        else -> ResultCode.ERROR
    }
}

internal fun retryStartup(reason: ResultCode, remaining: Long): Boolean =
    remaining >= 4000L && reason in setOf(
        ResultCode.TIMEOUT, ResultCode.NETWORK, ResultCode.SERVER, ResultCode.CONNECT_FAILED,
        ResultCode.SCRIPT_FAILED, ResultCode.RENDERER_GONE, ResultCode.NOT_READY, ResultCode.DNS,
    )

internal fun httpResult(code: Int): ResultCode = when (code) {
    401 -> ResultCode.AUTH_FAILED
    403 -> ResultCode.DENIED
    404 -> ResultCode.UNAVAILABLE
    408, 504 -> ResultCode.TIMEOUT
    429 -> ResultCode.RATE_LIMIT
    in 500..599 -> ResultCode.SERVER
    in 400..499 -> ResultCode.ERROR
    else -> ResultCode.OK
}

// Keep normal traffic quiet. Never persist request content, headers, domains or URLs.
internal class NetworkTrace(engine: Engine) : okhttp3.EventListener() {
    private val trace = PlaybackTrace(engine)
    private val start = SystemClock.elapsedRealtime()
    @Volatile private var stage = Step.HTTP

    override fun dnsStart(call: okhttp3.Call, domainName: String) { stage = Step.LOOKUP }
    override fun connectStart(call: okhttp3.Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) {
        stage = Step.SOCKET
    }
    override fun secureConnectStart(call: okhttp3.Call) { stage = Step.HANDSHAKE }
    override fun requestHeadersStart(call: okhttp3.Call) { stage = Step.HTTP }
    override fun responseHeadersEnd(call: okhttp3.Call, response: okhttp3.Response) {
        stage = Step.RESPONSE
        val result = httpResult(response.code)
        if (result != ResultCode.OK) trace.mark(stage, result, response.code)
        else if (SystemClock.elapsedRealtime() - start >= 5000L) trace.mark(stage, ResultCode.SLOW, response.code)
    }
    override fun callFailed(call: okhttp3.Call, ioe: java.io.IOException) {
        if (!call.isCanceled()) trace.mark(stage, failureKind(ioe))
    }
}
