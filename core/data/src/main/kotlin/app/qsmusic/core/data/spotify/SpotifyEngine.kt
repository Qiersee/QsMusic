package app.qsmusic.core.data.spotify

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.qsmusic.core.data.log.*
import kotlinx.coroutines.ensureActive
import app.qsmusic.core.data.grantMediaOnly
import app.qsmusic.core.data.installPlayerBridge
import app.qsmusic.core.data.trustedPage
import android.webkit.WebResourceRequest
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.qsmusic.core.data.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton


import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback
import app.qsmusic.core.data.spotify.nativeplayback.NativeGrantProvider

data class SpotifyPlayback(
    val trackId: String? = null,
    val paused: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val at: Long = 0,
    val failed: Boolean = false,
)

@Singleton
class SpotifyEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: SpotifyAuth,
    private val api: SpotifyApi,
    private val nativeProvider: NativeGrantProvider,
    @AppScope private val scope: CoroutineScope,
) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var deviceReady = CompletableDeferred<String?>()
    private var wantsSound = false
    private var playJob: Job? = null
    @Volatile private var startedTrackId: String? = null
    @Volatile private var wantedPositionMs: Long = 0L

    private val _playback = MutableStateFlow(SpotifyPlayback())
    val playback: StateFlow<SpotifyPlayback> = _playback

    private val _error = MutableStateFlow<DiagnosticDetail?>(null)
    val error: StateFlow<DiagnosticDetail?> = _error

    fun clearError() { _error.value = null }

    @Volatile var wantedTrackId: String? = null
        private set

    private var native: NativePlayback? = null
    private var soloist: SoloistLink? = null
    private var avoidSoloistUntil = 0L

    private fun leaveAlternative(handoff: Boolean = false, continuous: Boolean = false) {
        native?.close()
        native = null
        soloist?.close(handoff, continuous)
        soloist = null
    }

    @Volatile var blockRecovery = false
        private set

    private fun fallbackToWeb(id: String, position: Long, cause: SoloistSettings.Fallback, detail: String) {
        SoloistSettings.diagnostic.value = detail
        if (blockRecovery) {
            SoloistSettings.fallback.value = null
            fail(when (cause) {
                SoloistSettings.Fallback.TIMEOUT -> ResultCode.TIMEOUT
                SoloistSettings.Fallback.ACCOUNT -> ResultCode.ACCOUNT
                else -> ResultCode.PLAYBACK_FAILED
            })
            return
        }
        SoloistSettings.fallback.value = cause
        playWeb(id, position, if (cause == SoloistSettings.Fallback.SOLOIST) "Soloist"
            else SoloistSettings.route.value.label.substringBefore(" …").takeIf { it == "Soloist" || it == "Media3" })
    }

    fun play(trackId: String, positionMs: Long) {
        SoloistSettings.audible = null
        val natural = SoloistTimeline.consume(wantedTrackId, trackId)
        leaveAlternative(handoff = true, continuous = natural && positionMs < 500 && SoloistSettings.enabled(context))
        val account = auth.profile.value?.id
        blockRecovery = SoloistSettings.strict(context)
        val paired = SoloistSettings.pairedWith(context, account)
        val useSoloist = SoloistSettings.enabled(context) && (paired || blockRecovery)
        SoloistSettings.diagnostic.value = ""
        playJob?.cancel()
        wantsSound = true
        wantedTrackId = trackId
        wantedPositionMs = positionMs.coerceAtLeast(0)
        _error.value = null
        if (useSoloist && web != null) reset()
        SoloistSettings.fallback.value = null
        if (useSoloist && paired &&
            (blockRecovery || android.os.SystemClock.elapsedRealtime() >= avoidSoloistUntil) &&
            SoloistSettings.available(context)) {
            _playback.value = SpotifyPlayback()
            SoloistSettings.route.value = SoloistSettings.Route(wantedTrackId, "Soloist …")
            val link = SoloistLink(context, trackId, wantedPositionMs, appGain, { current, output ->
                wantedPositionMs = current.positionMs
                _playback.value = current
                SoloistSettings.route.value = SoloistSettings.Route(trackId, "Soloist", output = output)
            }) { position, reason ->
                soloist = null
                avoidSoloistUntil = android.os.SystemClock.elapsedRealtime() + 60_000L
                if (wantsSound && wantedTrackId == trackId) {
                    fallbackToWeb(trackId, position, SoloistSettings.Fallback.SOLOIST, "Soloist · $reason")
                }
            }
            soloist = link
            if (link.open()) return
            leaveAlternative()
        }
        if (useSoloist) {
            fallbackToWeb(trackId, positionMs, SoloistSettings.Fallback.SOLOIST, "Soloist · UNAVAILABLE")
        } else {
            playWeb(trackId, positionMs)
        }
    }

    // Retained for the separate native streaming experiment. No production route selects it.
    @Suppress("unused")
    private fun playNative(id: String, account: String) {
        _playback.value = SpotifyPlayback()
        trace = PlaybackTrace(Engine.Spotify)
        trace.mark(Step.RESOLVE, ResultCode.BEGIN)
        SoloistSettings.route.value = SoloistSettings.Route(wantedTrackId, "Media3 …")
        val session = NativePlayback(context, nativeProvider, id, account, wantedPositionMs, appGain,
            report = { pos, duration ->
                if (auth.profile.value?.id != account || !auth.loggedIn.value) {
                    stop()
                } else {
                    if (_playback.value.trackId == null) trace.mark(Step.FIRST_STATE)
                    SoloistSettings.route.value = SoloistSettings.Route(wantedTrackId, "Media3")
                    wantedPositionMs = pos
                    _playback.value = SpotifyPlayback(id, false, pos, duration, android.os.SystemClock.elapsedRealtime())
                }
            },
            fallback = { pos, reason, code ->
                native = null
                val result = when (reason) {
                    NativePlayback.Failure.DRM -> ResultCode.DRM
                    NativePlayback.Failure.UNSUPPORTED -> ResultCode.UNSUPPORTED
                    NativePlayback.Failure.TIMEOUT -> ResultCode.TIMEOUT
                    NativePlayback.Failure.UNAVAILABLE -> ResultCode.UNAVAILABLE
                    NativePlayback.Failure.ACCOUNT -> ResultCode.ACCOUNT
                    else -> SpotifyMediaError.result(reason, code)
                }
                val stage = when (reason) {
                    NativePlayback.Failure.ACCOUNT -> Step.AUTH
                    NativePlayback.Failure.MEDIA, NativePlayback.Failure.SCOPE,
                    NativePlayback.Failure.SUBSCRIPTION, NativePlayback.Failure.MARKET,
                    NativePlayback.Failure.INVALID_TOKEN -> Step.RESOLVE
                    else -> Step.STREAM
                }
                trace.mark(stage, result, code)
                if (wantsSound && wantedTrackId == id && auth.profile.value?.id == account && auth.loggedIn.value) {
                    val cause = when (reason) {
                        NativePlayback.Failure.ACCOUNT -> SoloistSettings.Fallback.ACCOUNT
                        NativePlayback.Failure.TIMEOUT -> SoloistSettings.Fallback.TIMEOUT
                        else -> SoloistSettings.Fallback.PLAYBACK
                    }
                    val status = if (code == 0) "" else " · $code"
                    val label = if (reason == NativePlayback.Failure.MEDIA && code == 403) "DENIED" else reason.name
                    fallbackToWeb(id, pos, cause, "Media3 · $label$status")
                } else stop()
            })
        native = session
        session.start()
    }

    private fun playWeb(trackId: String, positionMs: Long, previous: String? = null) {
        SoloistSettings.route.value = SoloistSettings.Route(trackId, "WebView …", previous)
        trace = PlaybackTrace(Engine.Spotify)
        trace.mark(Step.START)
        firstState = false
        wantsSound = true
        wantedTrackId = trackId
        wantedPositionMs = positionMs.coerceAtLeast(0)
        startedTrackId = null
        _playback.value = SpotifyPlayback()
        playJob?.cancel()
        playJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            try {
                val deadline = android.os.SystemClock.elapsedRealtime() + 24000L
                for (attempt in 0..1) {
                    val device = ensureDevice(deadline) ?: return@launch
                    val pos = wantedPositionMs
                    js("window.qsExpect && qsExpect(${org.json.JSONObject.quote(trackId)})")
                    try {
                        phase(Step.COMMAND)
                        api.play(device, trackId, pos)
                        ensureActive()
                        if (!wantsSound || web == null) return@launch
                        trace.mark(Step.COMMAND)
                        startedTrackId = trackId
                        if (pos != wantedPositionMs) seek(wantedPositionMs)
                        return@launch
                    } catch (e: SpotifyApi.DeviceUnavailable) {
                        if (attempt == 1) throw e
                        trace.mark(Step.RETRY, ResultCode.UNAVAILABLE)
                        reset()
                    } catch (e: java.io.IOException) {
                        if (attempt == 1 || e.cause !is java.io.IOException) throw e
                        trace.mark(Step.RETRY, failureKind(e))
                        kotlinx.coroutines.delay(800)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                ensureActive()
                trace.mark(phase, failureKind(e))
                fail(failureKind(e))
            }
        }
    }

    private fun fail(reason: ResultCode) {
        wantsSound = false
        SoloistSettings.route.value = SoloistSettings.Route(wantedTrackId, "×")
        startedTrackId = null
        _playback.value = SpotifyPlayback(failed = true)
        _error.value = reason.playbackDiagnostic()
    }

    fun stalled() {
        leaveAlternative()
        trace.mark(Step.WATCHDOG, ResultCode.TIMEOUT)
        playJob?.cancel()
        reset()
        fail(ResultCode.TIMEOUT)
    }

    fun recover(id: String, position: Long) {
        if (wantedTrackId != id || !wantsSound) return
        val engine = SoloistSettings.route.value.label.substringBefore(" …")
        val switching = native != null || soloist != null
        leaveAlternative()
        reset()
        if (switching || blockRecovery) {
            fallbackToWeb(id, position, SoloistSettings.Fallback.TIMEOUT, "$engine · TIMEOUT")
        } else playWeb(id, position)
    }

    fun pause() {
        SoloistSettings.audible = null
        native?.let { wantsSound = false; it.pause(); return }
        soloist?.let { wantsSound = false; it.pause(); return }
        trace.mark(Step.PAUSE)
        wantsSound = false
        playJob?.cancel()
        playJob = null
        if (!deviceReady.isCompleted || failure != null) reset() else js("window.qs && qs.pause()")
    }

    fun wake() {
        if (native != null) return
        soloist?.let { it.wake(); return }
        web?.apply { resumeTimers(); onResume() }
        js("window.qsRefresh && qsRefresh()")
    }

    fun resume(trackId: String? = wantedTrackId, positionMs: Long = wantedPositionMs) {
        native?.let {
            if (trackId != null && trackId != wantedTrackId) return play(trackId, positionMs)
            wantsSound = true
            it.resume()
            return
        }
        soloist?.let {
            if (trackId != null && trackId != wantedTrackId) return play(trackId, positionMs)
            wantsSound = true
            it.resume()
            return
        }
        wake()
        trace.mark(Step.RESUME)
        if (trackId != null && (startedTrackId != trackId || web == null || failure != null)) {
            play(trackId, positionMs)
            return
        }
        wantsSound = true
        js("window.qs && qs.resume().then(function(){ if (window.qsForceRefresh) qsForceRefresh(); }).catch(function(){})")
    }

    fun seek(positionMs: Long) {
        SoloistSettings.audible = null
        trace.mark(Step.SEEK)
        val pos = positionMs.coerceAtLeast(0)
        wantedPositionMs = pos
        native?.let { it.seek(pos); return }
        soloist?.let { it.seek(pos); return }
        if (startedTrackId != null) {
            js("window.qs && qs.seek($pos).then(function(){ if (window.qsForceRefresh) qsForceRefresh(); }).catch(function(){})")
        }
    }

    fun stop() {
        SoloistSettings.audible = null
        leaveAlternative()
        SoloistSettings.route.value = SoloistSettings.Route()
        SoloistSettings.fallback.value = null
        trace.mark(Step.STOP)
        wantsSound = false
        wantedTrackId = null
        startedTrackId = null
        playJob?.cancel()
        playJob = null
        _playback.value = SpotifyPlayback()
        if (!deviceReady.isCompleted || failure != null) reset() else js("window.qs && qs.pause()")
    }

    fun release() = main.post {
        leaveAlternative()
        SoloistSettings.route.value = SoloistSettings.Route()
        SoloistSettings.fallback.value = null
        playJob?.cancel()
        playJob = null
        trace.mark(Step.RELEASE)
        wantsSound = false
        reset()
    }

    private fun reset() {
        startedTrackId = null
        val previous = web
        web = null
        previous?.destroy()
        deviceReady.cancel()
        deviceReady = CompletableDeferred()
    }

    private var trace = PlaybackTrace(Engine.Spotify)
    private var phase = Step.START
    private var failure: ResultCode? = null
    private var firstState = false

    private fun phase(next: Step) {
        phase = next
        trace.mark(next, ResultCode.BEGIN)
    }

    // Wake the current waiter before discarding the renderer. Never let an old view
    // finish the next attempt's deferred.
    private fun interrupted(reason: ResultCode) {
        if (!deviceReady.isCompleted) {
            failure = reason
            deviceReady.complete(null)
        } else if (failure == null) {
            trace.mark(Step.DEVICE, reason)
            reset()
            if (wantsSound) fail(reason)
        }
    }

    private suspend fun ensureDevice(deadline: Long): String? {
        phase(Step.AUTH)
        val access = auth.accessToken()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (access == null) {
            trace.mark(phase, ResultCode.AUTH_FAILED)
            fail(ResultCode.DENIED)
            return null
        }
        trace.mark(phase)
        // Keep all device attempts inside the external playback watchdog.
        for (attempt in 1..2) {
            failure = null
            if (web == null) {
                phase(Step.WEBVIEW)
                if (!create()) return null
            } else phase(Step.DEVICE)
            val pending = deviceReady
            val remaining = deadline - android.os.SystemClock.elapsedRealtime()
            var id = withTimeoutOrNull(if (attempt == 1) minOf(remaining, 12000L) else remaining) { pending.await() }
            if (!pending.isCompleted && phase !in listOf(Step.PAGE, Step.SCRIPT, Step.BRIDGE)) {
                id = withTimeoutOrNull(deadline - android.os.SystemClock.elapsedRealtime()) { pending.await() }
            }
            if (pending !== deviceReady || !wantsSound) return null
            if (!id.isNullOrBlank()) return id
            // Resume outside WebView callbacks before tearing down a failed page.
            kotlinx.coroutines.yield()
            if (pending !== deviceReady || !wantsSound) return null
            val reason = failure ?: ResultCode.TIMEOUT
            val at = phase
            trace.mark(at, reason, attempt)
            reset()
            if (attempt == 1 && retryStartup(reason, deadline - android.os.SystemClock.elapsedRealtime())) {
                trace.mark(Step.RETRY, ResultCode.BEGIN, 2)
                kotlinx.coroutines.delay(650)
                continue
            }
            fail(reason)
            return null
        }
        return null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): Boolean {
        val view = WebView(context)
        web = view
        trace.mark(Step.WEBVIEW, code = runCatching {
            WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toIntOrNull() ?: 0
        }.getOrDefault(0))

        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.layout(0, 0, 1, 1)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = DESKTOP_UA
        }
        var startIssued = false
        fun startPage() {
            if (web !== view || startIssued || deviceReady.isCompleted || !trustedPage(view.url, PLAYER_ORIGIN)) return
            startIssued = true
            trace.mark(Step.PAGE)
            phase(Step.BRIDGE)
            view.evaluateJavascript("window.qsGain = $appGain; typeof window.startSpotify === 'function' && (window.startSpotify(), true)") { result ->
                if (web === view && !deviceReady.isCompleted && result == "false") {
                    interrupted(ResultCode.JS_FAILED)
                }
            }
        }

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame


            override fun onPageFinished(view: WebView, url: String?) {
                if (web !== view || startIssued || deviceReady.isCompleted) return
                when {
                    !trustedPage(url, PLAYER_ORIGIN) -> trace.mark(Step.PAGE, ResultCode.WAIT, 1)
                    !trustedPage(view.url, PLAYER_ORIGIN) -> trace.mark(Step.PAGE, ResultCode.WAIT, 2)
                    else -> startPage()
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (web !== view || (!request.isForMainFrame && request.url.toString() != SDK_URL)) return
                val reason = when (error.errorCode) {
                    ERROR_HOST_LOOKUP -> ResultCode.DNS
                    ERROR_FAILED_SSL_HANDSHAKE -> ResultCode.TLS
                    ERROR_TIMEOUT -> ResultCode.TIMEOUT
                    else -> ResultCode.NETWORK
                }
                trace.mark(if (request.isForMainFrame) Step.PAGE else Step.SCRIPT, reason, error.errorCode)
                if (!deviceReady.isCompleted) interrupted(reason)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                if (web !== view || (!request.isForMainFrame && request.url.toString() != SDK_URL)) return
                val reason = if (response.statusCode >= 500) ResultCode.SERVER else ResultCode.BLOCKED
                trace.mark(if (request.isForMainFrame) Step.PAGE else Step.HTTP, reason, response.statusCode)
                if (!deviceReady.isCompleted) interrupted(reason)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                if (web === view) {
                    web = null
                    startedTrackId = null
                    trace.mark(Step.RENDERER, ResultCode.RENDERER_GONE, if (detail.didCrash()) 1 else 0)
                    if (!wantsSound) reset() else interrupted(ResultCode.RENDERER_GONE)
                }
                view.destroy()
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                if (web !== view || !trustedPage(view.url, PLAYER_ORIGIN)) {
                    request.deny()
                    return
                }
                val granted = request.grantMediaOnly(setOf(PLAYER_ORIGIN, "https://sdk.scdn.co", "https://open.spotify.com"))
                trace.mark(Step.MEDIA_PERMISSION, if (granted) ResultCode.OK else ResultCode.DENIED)
            }
        }
        val bridge = Bridge(view)
        phase(Step.BRIDGE)
        if (!view.installPlayerBridge(PLAYER_ORIGIN) { event, reply ->
                if (web !== view) return@installPlayerBridge
                when (event.getString(0)) {
                    "pageReady" -> startPage()
                    "stage" -> when (event.getString(1)) {
                        "SCRIPT" -> phase(Step.SCRIPT)
                        "SDK" -> phase(Step.SDK)
                        "CONNECT" -> phase(Step.CONNECT)
                        else -> Unit
                    }
                    "startupError" -> if (!deviceReady.isCompleted) interrupted(
                        if (event.getString(1) == "SCRIPT_FAILED") ResultCode.SCRIPT_FAILED else ResultCode.JS_FAILED
                    )
                    "requestToken" -> bridge.requestToken(reply)
                    "onReady" -> bridge.onReady(event.getString(1))
                    "onNotReady" -> bridge.onNotReady()
                    "onError" -> bridge.onError(event.getString(1))
                    "onState" -> bridge.onState(event.getBoolean(1), event.getDouble(2), event.getDouble(3), event.getString(4))
                }
            }) {
            trace.mark(Step.BRIDGE, ResultCode.UNSUPPORTED)
            reset()
            fail(ResultCode.UNSUPPORTED)
            return false
        }
        trace.mark(Step.BRIDGE)
        phase(Step.PAGE)
        view.loadDataWithBaseURL(BASE_URL, PAGE, "text/html", null, BASE_URL)

        view.resumeTimers()
        view.onResume()
        return true
    }

    private var appGain = 1f

    fun setAppGain(value: Float) {
        if (appGain == value) return
        appGain = value.coerceIn(0f, 1f)
        native?.gain(appGain)
        soloist?.gain(appGain)
        js("window.qsGain = $appGain; if (window.qsApplyGain) qsApplyGain();")
    }

    private fun js(code: String) {
        val target = web ?: return
        main.post { if (web === target) target.evaluateJavascript(code, null) }
    }

    private inner class Bridge(private val owner: WebView) {
        private fun dispatch(block: () -> Unit) {
            main.post { if (web === owner && trustedPage(owner.url, PLAYER_ORIGIN)) block() }
        }
        fun requestToken(reply: androidx.webkit.JavaScriptReplyProxy) {
            trace.mark(Step.CREDENTIAL, ResultCode.BEGIN)
            val session = auth.sessionKey
            scope.launch {
                val token = runCatching { auth.accessToken() }.getOrNull()
                dispatch {
                    if (session == null || session != auth.sessionKey || token == null) {
                        trace.mark(Step.CREDENTIAL, ResultCode.AUTH_FAILED)
                        reset()
                        fail(ResultCode.AUTH_FAILED)
                    } else if (runCatching { reply.postMessage(token) }.isFailure) {
                        interrupted(ResultCode.CONNECT_FAILED)
                    } else trace.mark(Step.CREDENTIAL)
                }
            }
        }

        fun onReady(deviceId: String) = dispatch {
            if (!deviceReady.isCompleted) {
                if (deviceId.isBlank()) return@dispatch interrupted(ResultCode.NOT_READY)
                trace.mark(Step.READY)
                _error.value = null
                deviceReady.complete(deviceId)
            }
        }

        fun onNotReady() = dispatch { interrupted(ResultCode.NOT_READY) }

        fun onError(kind: String) = dispatch {
            if (!wantsSound) return@dispatch
            if (kind == "connect") return@dispatch interrupted(ResultCode.CONNECT_FAILED)
            val reason = when (kind) {
                "account_error" -> ResultCode.ACCOUNT
                "authentication_error" -> ResultCode.AUTH_FAILED
                "initialization_error" -> ResultCode.UNSUPPORTED
                "autoplay_failed" -> ResultCode.AUTOPLAY
                else -> ResultCode.PLAYBACK_FAILED
            }
            trace.mark(Step.SDK, reason)
            reset()
            if (reason == ResultCode.AUTH_FAILED) auth.invalidate()
            fail(reason)
        }

        fun onState(paused: Boolean, position: Double, duration: Double, trackId: String) = dispatch {
            if (!wantsSound) {

                if (!paused) owner.evaluateJavascript("window.qs && qs.pause()", null)
                return@dispatch
            }
            if (trackId.isBlank() || trackId != wantedTrackId || soloist != null || native != null) return@dispatch
            SoloistSettings.audible = if (paused) null else AudiblePosition(trackId, position.toLong(),
                app.qsmusic.core.model.monotonicMs())
            if (!firstState && !paused) {
                firstState = true
                SoloistSettings.route.value = SoloistSettings.Route(trackId, "WebView", SoloistSettings.route.value.previous)
                trace.mark(Step.FIRST_STATE)
            }
            _playback.value = SpotifyPlayback(trackId.ifBlank { null }, paused, position.toLong(), duration.toLong(), android.os.SystemClock.elapsedRealtime())
        }
    }

    companion object {
        private const val PLAYER_ORIGIN = "https://qsmusic.app"
        private const val SDK_URL = "https://sdk.scdn.co/spotify-player.js"
        private const val BASE_URL = "https://qsmusic.app/"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val PAGE = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><link rel="preload" as="script" href="$SDK_URL"></head><body>
            <script>
            function send() { QsPlayer.postMessage(JSON.stringify(Array.from(arguments))); }
            var tokenCallbacks = [];
            function qsToken(t) { var cbs = tokenCallbacks; tokenCallbacks = []; cbs.forEach(function (cb) { cb(t); }); }
            var booted = false, sdkStarted = false;
            window.startSpotify = function () {
              if (booted) return;
              if (typeof QsPlayer === 'undefined') {
                setTimeout(window.startSpotify, 100);
                return;
              }
              booted = true;
              QsPlayer.onmessage = function (event) { qsToken(event.data); };
              send('stage', 'SCRIPT');
              var sdk = document.createElement('script');
              sdk.onerror = function () { send('startupError', 'SCRIPT_FAILED'); };
              sdk.onload = function () { if (!sdkStarted) send('stage', 'SDK'); };
              sdk.src = '$SDK_URL';
              document.head.appendChild(sdk);
            };
            window.onSpotifyWebPlaybackSDKReady = function () {
              if (sdkStarted) return;
              sdkStarted = true;
              try {
              send('stage', 'SDK');
              var player = new Spotify.Player({
                name: 'QsMusic',
                volume: 0,
                getOAuthToken: function (cb) { tokenCallbacks.push(cb); send("requestToken"); }
              });
              window.qs = player;
              player.addListener('ready', function (e) { send("onReady", e.device_id); });
              player.addListener('not_ready', function (e) { send("onNotReady", e.device_id); });
              ['initialization_error', 'authentication_error', 'account_error', 'playback_error', 'autoplay_failed'].forEach(function (k) {
                player.addListener(k, function (e) { send("onError", k); });
              });
              var poll = 0, since = 0, expected = '', accepted = false, nearEnd = false;
              window.qsApplyGain = function () {
                var volume = typeof window.qsGain === 'number' ? window.qsGain : 1;
                player.setVolume(accepted ? volume : 0).catch(function () {});
              };
              window.qsExpect = function (id) {
                ++poll;
                since = 0;
                expected = id;
                accepted = nearEnd = false;
                window.qsApplyGain();
              };
              function report(s, fromEvent) {
                if (!s) return;
                var t = s.track_window && s.track_window.current_track;
                var id = t && (t.linked_from && t.linked_from.id || t.id);
                if (!expected || !t || (id !== expected && t.id !== expected)) {
                  // During a requested change the old track can still be reported.
                  // Once confirmed, reject unrequested SDK autoplay at the source.
                  if (accepted) {
                    accepted = nearEnd = false;
                    window.qsApplyGain();
                    if (!s.paused) player.pause().catch(function () {});
                  }
                  return;
                }
                if (!accepted && !s.paused) {
                  accepted = true;
                  window.qsApplyGain();
                }
                var lag = (fromEvent && !s.paused && s.timestamp) ? Math.max(0, Math.min(250, Date.now() - s.timestamp)) : 0;
                var pos = Math.min(s.duration || 1e12, (s.position || 0) + lag);
                nearEnd = !s.paused && s.duration > 0 && s.duration - pos < 3000;
                send("onState", s.paused, pos, s.duration, expected);
              }
              player.addListener('player_state_changed', function (state) {
                ++poll;
                since = 0;
                report(state, true);
              });
              window.qsRefresh = function () {
                var now = Date.now();
                if (since && now - since < 1500) return;
                since = now;
                var ticket = ++poll;
                player.getCurrentState().then(function (state) {
                  if (ticket === poll) report(state);
                }).catch(function () {}).finally(function () { if (ticket === poll) since = 0; });
              };
              window.qsForceRefresh = function () { since = 0; window.qsRefresh(); };
              function pollState() {
                window.qsRefresh();
                setTimeout(pollState, nearEnd ? 125 : (accepted ? 400 : 750));
              }
              setTimeout(pollState, 400);
              player.activateElement && player.activateElement();
              send('stage', 'CONNECT');
              player.connect().then(function (ok) {
                if (!ok) send("onError", 'connect');
              }).catch(function (e) { send("onError", 'connect'); });
              } catch (e) { send('startupError', 'JS_FAILED'); }
            };
            // The main-frame bridge may become available before the load callback.
            (function announce(remaining) {
              if (booted || !remaining) return;
              if (typeof QsPlayer !== 'undefined') send('pageReady');
              if (!booted) setTimeout(function () { announce(remaining - 1); }, 150);
            })(20);
            </script>
            </body></html>
        """.trimIndent()
    }
}

internal fun ResultCode.playbackDiagnostic() = DiagnosticDetail(
    kind = when (this) {
        ResultCode.TIMEOUT, ResultCode.SLOW -> FailureKind.Timeout
        ResultCode.DNS, ResultCode.NETWORK, ResultCode.CONNECT_FAILED, ResultCode.TLS,
        ResultCode.SCRIPT_FAILED -> FailureKind.Network
        ResultCode.SERVER, ResultCode.UNAVAILABLE -> FailureKind.ServerUnavailable
        ResultCode.RATE_LIMIT -> FailureKind.RateLimited
        ResultCode.INVALID_TOKEN, ResultCode.AUTH_FAILED -> FailureKind.AuthExpired
        ResultCode.ACCOUNT, ResultCode.SUBSCRIPTION, ResultCode.DENIED,
        ResultCode.INSUFFICIENT_SCOPE -> FailureKind.AuthRequired
        ResultCode.UNSUPPORTED, ResultCode.MARKET, ResultCode.DRM, ResultCode.DECODER,
        ResultCode.JS_FAILED -> FailureKind.Unsupported
        else -> FailureKind.Unknown
    },
    errorCode = name,
)
