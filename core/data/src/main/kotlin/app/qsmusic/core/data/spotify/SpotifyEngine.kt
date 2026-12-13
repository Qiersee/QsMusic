package app.qsmusic.core.data.spotify

import app.qsmusic.core.model.UiText

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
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
    @AppScope private val scope: CoroutineScope,
) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var deviceReady = CompletableDeferred<String>()
    private var wantsSound = false
    private var playJob: Job? = null
    @Volatile private var startedTrackId: String? = null
    @Volatile private var wantedPositionMs: Long = 0L

    private val _playback = MutableStateFlow(SpotifyPlayback())
    val playback: StateFlow<SpotifyPlayback> = _playback

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    fun clearError() { _error.value = null }

    @Volatile var wantedTrackId: String? = null
        private set

    fun play(trackId: String, positionMs: Long) {
        wantsSound = true
        wantedTrackId = trackId
        wantedPositionMs = positionMs.coerceAtLeast(0)
        startedTrackId = null
        _playback.value = SpotifyPlayback()
        playJob?.cancel()
        playJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            try {
                for (attempt in 0..1) {
                    val device = ensureDevice() ?: return@launch
                    val pos = wantedPositionMs
                    try {
                        api.play(device, trackId, pos)
                        startedTrackId = trackId
                        if (pos != wantedPositionMs) seek(wantedPositionMs)
                        return@launch
                    } catch (e: SpotifyApi.DeviceUnavailable) {
                        if (attempt == 1) throw e
                        reset()
                    } catch (e: java.io.IOException) {
                        if (attempt == 1 || e.cause !is java.io.IOException) throw e
                        kotlinx.coroutines.delay(800)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { fail(e.message ?: "Spotify: " + UiText.PlaybackFailed()) }
        }
    }

    private fun fail(message: String) {
        wantsSound = false
        _error.value = message
        startedTrackId = null
        _playback.value = SpotifyPlayback(failed = true)
    }

    fun stalled() = fail("Spotify: " + UiText.PlaybackInterruptedCheckYourConnectionAndRetry())

    fun recover(id: String, position: Long) {
        reset()
        play(id, position)
    }

    fun pause() {
        wantsSound = false
        playJob?.cancel()
        playJob = null
        js("window.qs && qs.pause()")
    }

    fun resume(trackId: String? = wantedTrackId, positionMs: Long = wantedPositionMs) {
        if (trackId != null && startedTrackId != trackId) {
            play(trackId, positionMs)
            return
        }
        wantsSound = true
        js("window.qs && qs.resume()")
    }

    fun seek(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0)
        wantedPositionMs = pos
        if (startedTrackId != null) {
            js("window.qs && qs.seek($pos)")
        }
    }

    fun stop() {
        wantsSound = false
        wantedTrackId = null
        startedTrackId = null
        playJob?.cancel()
        playJob = null
        _playback.value = SpotifyPlayback()
        js("window.qs && qs.pause()")
    }

    fun release() = main.post {
        playJob?.cancel()
        playJob = null
        startedTrackId = null
        web?.destroy(); web = null
        if (!deviceReady.isCompleted) deviceReady.cancel()
        deviceReady = CompletableDeferred()
    }

    private fun reset() {
        startedTrackId = null
        web?.destroy()
        web = null
        deviceReady.cancel()
        deviceReady = CompletableDeferred()
    }

    private suspend fun ensureDevice(): String? {
        if (auth.accessToken() == null) { fail(UiText.SignInToInSettings("Spotify")); return null }
        if (web == null && !create()) return null
        val id = withTimeoutOrNull(20_000) { deviceReady.await() }
        if (id == null) { reset(); fail("Spotify: " + UiText.WebPlayerDidnTStartCheckYour()) }
        return id
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): Boolean {
        val view = WebView(context)

        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.layout(0, 0, 1, 1)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = DESKTOP_UA
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame


            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "render process gone, crashed=${detail.didCrash()}")
                if (web === view) { web = null; startedTrackId = null; deviceReady = CompletableDeferred() }
                view.destroy()
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                if (web !== view || !trustedPage(view.url, PLAYER_ORIGIN)) request.deny()
                else request.grantMediaOnly(setOf(PLAYER_ORIGIN, "https://sdk.scdn.co", "https://open.spotify.com"))
            }
        }
        val bridge = Bridge(view)
        if (!view.installPlayerBridge(PLAYER_ORIGIN) { event, reply ->
                if (web !== view) return@installPlayerBridge
                when (event.getString(0)) {
                    "requestToken" -> bridge.requestToken(reply)
                    "onReady" -> bridge.onReady(event.getString(1))
                    "onNotReady" -> bridge.onNotReady(event.getString(1))
                    "onError" -> bridge.onError(event.getString(1), event.getString(2))
                    "onState" -> bridge.onState(event.getBoolean(1), event.getDouble(2), event.getDouble(3), event.getString(4))
                }
            }) {
            view.destroy()
            fail(UiText.PlaybackUnsupportedByThisWebview())
            return false
        }
        web = view
        view.loadDataWithBaseURL(BASE_URL, PAGE, "text/html", "utf-8", null)

        view.resumeTimers()
        view.onResume()
        return true
    }

    private fun js(code: String) = main.post { web?.evaluateJavascript(code, null) }

    private inner class Bridge(private val owner: WebView) {
        private fun dispatch(block: () -> Unit) {
            main.post { if (web === owner && trustedPage(owner.url, PLAYER_ORIGIN)) block() }
        }
        fun requestToken(reply: androidx.webkit.JavaScriptReplyProxy) {
            val session = auth.sessionKey ?: return
            scope.launch {
                val token = runCatching { auth.accessToken() }.getOrNull()
                dispatch {
                    if (session != auth.sessionKey) return@dispatch
                    if (token == null) fail("Spotify: " + UiText.TokenRefreshFailedCheckYourConnectionOr())
                    else reply.postMessage(token)
                }
            }
        }

        fun onReady(deviceId: String) = dispatch {
            Log.i(TAG, "device ready")
            _error.value = null
            if (!deviceReady.isCompleted) deviceReady.complete(deviceId)
        }

        fun onNotReady(deviceId: String) = dispatch {
            Log.w(TAG, "device not ready")
            reset()
        }

        fun onError(kind: String, message: String) = dispatch {
            Log.w(TAG, "Playback error")
            if (!wantsSound) return@dispatch
            fail(when (kind) {
                "account_error" -> UiText.SpotifyPremiumRequiredForPlayback()
                "authentication_error" -> { auth.invalidate(); "Spotify: " + UiText.SessionExpiredSignInAgain() }
                "initialization_error" -> "Spotify: " + UiText.PlaybackUnsupportedByThisWebview() + " (" + message + ")"
                else -> "Spotify: " + UiText.PlaybackFailed() + " (" + message + ")"
            })
            if (kind != "playback_error") reset()
        }

        fun onState(paused: Boolean, position: Double, duration: Double, trackId: String) = dispatch {
            if (!wantsSound) {

                if (!paused) owner.evaluateJavascript("window.qs && qs.pause()", null)
                return@dispatch
            }
            _playback.value = SpotifyPlayback(trackId.ifBlank { null }, paused, position.toLong(), duration.toLong(), android.os.SystemClock.elapsedRealtime())
        }
    }

    companion object {
        private const val PLAYER_ORIGIN = "https://qsmusic.app"
        private const val TAG = "SpotifyEngine"
        private const val BASE_URL = "https://qsmusic.app/"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        private val PAGE = """
            <!DOCTYPE html><html><head><meta charset="utf-8"></head><body>
            <script>
            function send() { QsPlayer.postMessage(JSON.stringify(Array.from(arguments))); }
            QsPlayer.onmessage = function (event) { qsToken(event.data); };
            var tokenCallbacks = [];
            function qsToken(t) { var cbs = tokenCallbacks; tokenCallbacks = []; cbs.forEach(function (cb) { cb(t); }); }
            window.onSpotifyWebPlaybackSDKReady = function () {
              var player = new Spotify.Player({
                name: 'QsMusic',
                volume: 1.0,
                getOAuthToken: function (cb) { tokenCallbacks.push(cb); send("requestToken"); }
              });
              window.qs = player;
              player.addListener('ready', function (e) { send("onReady", e.device_id); });
              player.addListener('not_ready', function (e) { send("onNotReady", e.device_id); });
              ['initialization_error', 'authentication_error', 'account_error', 'playback_error'].forEach(function (k) {
                player.addListener(k, function (e) { send("onError", k, (e && e.message) || ''); });
              });
              function report(s) {
                if (!s) return;
                var t = s.track_window && s.track_window.current_track;
                send("onState", s.paused, s.position, s.duration, (t && (t.linked_from && t.linked_from.id || t.id)) || '');
              }
              player.addListener('player_state_changed', report);
              var polling = false;
              setInterval(function () {
                if (polling) return;
                polling = true;
                player.getCurrentState().then(report).catch(function () {}).finally(function () { polling = false; });
              }, 2000);
              player.activateElement && player.activateElement();
              player.connect().then(function (ok) {
                if (!ok) send("onError", 'connect', '连接失败');
              }).catch(function (e) { send("onError", 'connect', String(e)); });
            };
            </script>
            <script src="https://sdk.scdn.co/spotify-player.js"></script>
            </body></html>
        """.trimIndent()
    }
}
