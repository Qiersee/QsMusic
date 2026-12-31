package app.qsmusic.core.data.applemusic

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.data.log.*

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.spotify.SpotifyPlayback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppleMusicEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: AppleMusicApi,
    private val settings: app.qsmusic.core.data.settings.SettingsRepository,
    @AppScope private val scope: CoroutineScope,
) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var trace = PlaybackTrace(Engine.AppleMusic)
    private var firstState = false
    private var ready = CompletableDeferred<Boolean>()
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

    fun play(trackId: String, positionMs: Long) {
        trace = PlaybackTrace(Engine.AppleMusic)
        firstState = false
        trace.mark(Step.START)
        wantedTrackId = trackId
        wantedPositionMs = positionMs.coerceAtLeast(0)
        startedTrackId = null
        _playback.value = SpotifyPlayback()
        playJob?.cancel()
        playJob = scope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            if (!ensureReady()) {
                reset()
                _playback.value = SpotifyPlayback(failed = true)
                return@launch
            }
            val bitrate = try {
                val tier = settings.currentQuality()
                if (tier == app.qsmusic.core.model.AudioQuality.Standard) 64 else 256
            } catch (_: java.io.IOException) { 0 }
            if (wantedTrackId != trackId) return@launch
            trace.mark(Step.COMMAND, ResultCode.BEGIN)
            startedTrackId = trackId
            js("window.qsam && qsam.play(${JSONObject.quote(trackId)}, $wantedPositionMs, $bitrate)")
        }
    }

    /** Read only upcoming items on the existing MusicKit instance. */
    suspend fun upcoming(): List<app.qsmusic.core.model.Track> {
        val result = CompletableDeferred<List<String>>()
        main.post {
            val view = web
            if (view == null) result.complete(emptyList())
            else view.evaluateJavascript("""
                (function(){
                  try {
                    var m = MusicKit.getInstance(), q = m.queue || m.player.queue;
                    return q.items.slice(q.position + 1, q.position + 26).map(function (x) {
                      return String(x.playParams && x.playParams.catalogId || x.id);
                    });
                  } catch(e) { return []; }
                })()
            """.trimIndent()) { raw ->
                result.complete(runCatching {
                    val ids = org.json.JSONArray(raw)
                    (0 until ids.length()).map { ids.optString(it) }.filter { it.matches(Regex("[0-9]+")) }
                }.getOrDefault(emptyList()))
            }
        }
        val ids = withTimeoutOrNull(1200) { result.await() }.orEmpty()
        return if (ids.isEmpty()) emptyList() else api.songsById(ids)
    }

    fun stalled() {
        startedTrackId = null
        _playback.value = _playback.value.copy(failed = true, paused = true)
        _error.value = DiagnosticDetail(kind = FailureKind.Timeout)
    }

    private fun reset() {
        startedTrackId = null
        web?.destroy()
        web = null
        ready.cancel()
        ready = CompletableDeferred()
    }

    fun recover(id: String, position: Long) {
        reset()
        play(id, position)
    }

    fun pause() {
        playJob?.cancel()
        playJob = null
        js("window.qsam && qsam.pause()")
    }

    fun wake() {
        web?.apply { resumeTimers(); onResume() }
        js("window.qsamRefresh && qsamRefresh()")
    }

    fun resume(trackId: String, positionMs: Long) {
        wake()
        if (startedTrackId != trackId || web == null) { play(trackId, positionMs); return }
        js("window.qsam && qsam.resume(${JSONObject.quote(trackId)}, $positionMs)")
    }

    fun seek(positionMs: Long) {
        val pos = positionMs.coerceAtLeast(0)
        wantedPositionMs = pos
        if (startedTrackId != null) js("window.qsam && qsam.seek($pos)")
    }

    fun stop() {
        wantedTrackId = null
        startedTrackId = null
        playJob?.cancel()
        playJob = null
        _playback.value = SpotifyPlayback()
        js("window.qsam && qsam.stop()")
    }

    fun release() = main.post {
        playJob?.cancel()
        playJob = null
        startedTrackId = null
        web?.destroy(); web = null
        if (!ready.isCompleted) ready.cancel()
        ready = CompletableDeferred()
    }

    private suspend fun ensureReady(): Boolean {
        trace.mark(Step.AUTH, ResultCode.BEGIN)
        api.refreshLogin()
        trace.mark(Step.AUTH, if (api.loggedIn.value) ResultCode.OK else ResultCode.AUTH_FAILED)
        if (!api.loggedIn.value) { _error.value = DiagnosticDetail(kind = FailureKind.AuthRequired); return false }
        if (web == null) create()
        val ok = withTimeoutOrNull(40_000) { ready.await() }
        if (ok == null) {
            trace.mark(Step.READY, ResultCode.TIMEOUT)
            _error.value = DiagnosticDetail(kind = FailureKind.Timeout)
        }
        return ok == true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create() {
        trace.mark(Step.WEBVIEW, ResultCode.BEGIN)
        val view = WebView(context)
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.layout(0, 0, 1280, 800)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = AppleMusicApi.UA
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        view.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                if (web !== view || !request.isForMainFrame || ready.isCompleted) return
                trace.mark(Step.PAGE, ResultCode.NETWORK, error.errorCode)
                _error.value = DiagnosticDetail(kind = FailureKind.Network)
                ready.complete(false)
            }

            private fun install(view: WebView, url: String) {
                if (web !== view || !url.startsWith("https://music.apple.com/") ||
                    view.url?.startsWith("https://music.apple.com/") != true) return
                view.evaluateJavascript("window.qsGain = $appGain; " + CONTROL, null)
            }

            override fun onPageCommitVisible(view: WebView, url: String) = install(view, url)

            override fun onPageFinished(view: WebView, url: String) {
                if (web !== view) return
                trace.mark(Step.PAGE)
                install(view, url)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                if (web === view) {
                    trace.mark(Step.RENDERER, ResultCode.RENDERER_GONE, if (detail.didCrash()) 1 else 0)
                    web = null
                    startedTrackId = null
                    if (wantedTrackId != null) {
                        _error.value = DiagnosticDetail(kind = FailureKind.Timeout)
                        _playback.value = SpotifyPlayback(failed = true)
                    }
                    val pending = ready
                    ready = CompletableDeferred()
                    pending.complete(false)
                }
                view.destroy()
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val wanted = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (wanted.isEmpty()) request.deny() else request.grant(wanted.toTypedArray())
            }

            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                return true
            }
        }
        view.addJavascriptInterface(Bridge(view), "QsApple")
        view.loadUrl("https://music.apple.com/${api.storefront}/browse")
        view.resumeTimers()
        view.onResume()
        web = view
    }

    private var appGain = 1f

    fun setAppGain(value: Float) {
        if (appGain == value) return
        appGain = value.coerceIn(0f, 1f)
        js("window.qsGain = $appGain; try { if (window.MusicKit) MusicKit.getInstance().volume = $appGain; } catch (_) {}")
    }

    private fun js(code: String) {
        val owner = web ?: return
        main.post { if (web === owner) owner.evaluateJavascript(code, null) }
    }

    private inner class Bridge(private val owner: WebView) {
        private fun dispatch(block: () -> Unit) {
            main.post { if (web === owner) block() }
        }
        @JavascriptInterface
        fun onReady(authorized: Boolean, storefront: String) = dispatch {
            trace.mark(Step.READY, if (authorized) ResultCode.OK else ResultCode.AUTH_FAILED)
            if (!authorized) _error.value = DiagnosticDetail(kind = FailureKind.AuthExpired)
            api.saveStorefront(storefront)
            if (authorized) _error.value = null
            if (!ready.isCompleted) ready.complete(authorized)
        }

        @JavascriptInterface
        fun onError(message: String) = dispatch {
            startedTrackId = null
            _playback.value = SpotifyPlayback(failed = true)
            trace.mark(Step.SDK, when {
                message.contains("SUBSCRIPTION", true) -> ResultCode.ACCOUNT
                message.contains("AUTHORIZ", true) -> ResultCode.AUTH_FAILED
                message.contains("MEDIA_KEY", true) || message.contains("DRM", true) -> ResultCode.DRM
                else -> ResultCode.PLAYBACK_FAILED
            })
            _error.value = when {
                message.contains("SUBSCRIPTION", true) -> DiagnosticDetail(kind = FailureKind.AuthRequired, errorCode = "SUBSCRIPTION")
                message.contains("AUTHORIZATION", true) || message.contains("UNAUTHORIZED", true) ->
                    DiagnosticDetail(kind = FailureKind.AuthExpired)
                message.contains("MEDIA_KEY", true) || message.contains("DRM", true) ->
                    DiagnosticDetail(kind = FailureKind.Unsupported)
                else -> DiagnosticDetail()
            }
            if (!ready.isCompleted) ready.complete(false)
        }

        @JavascriptInterface
        fun onState(paused: Boolean, position: Double, duration: Double, trackId: String) = dispatch {
            if (!firstState && !paused && trackId == wantedTrackId) {
                firstState = true
                trace.mark(Step.FIRST_STATE)
            }
            _playback.value = SpotifyPlayback(trackId.ifBlank { null }, paused, position.toLong(), duration.toLong(), SystemClock.elapsedRealtime())
        }
    }

    private companion object {
        const val TAG = "AppleMusicEngine"

        val CONTROL = """
            (function () {
              if (window.qsamInstalled) return;
              window.qsamInstalled = true;
              function err(e) { QsApple.onError(String((e && (e.errorCode || e.name || e.message)) || e)); }
              function report() {
                try {
                  var m = MusicKit.getInstance();
                  var it = m.nowPlayingItem;
                  QsApple.onState(!m.isPlaying, (m.currentPlaybackTime || 0) * 1000, (m.currentPlaybackDuration || 0) * 1000, (it && (it.id || (it.container && it.container.id))) || '');
                } catch (e) {}
              }
              var tries = 0;
              function connect() {
                tries++;
                var m = null;
                try { m = window.MusicKit && MusicKit.getInstance && MusicKit.getInstance(); } catch (e) {}
                if (!m) {
                  if (tries > 120) QsApple.onReady(false, '');
                  else setTimeout(connect, tries < 10 ? 100 : 250);
                  return;
                }
                try { m.volume = typeof window.qsGain === 'number' ? window.qsGain : 1; } catch (e) {}
                ['playbackStateDidChange', 'nowPlayingItemDidChange', 'playbackDurationDidChange'].forEach(function (k) {
                  try { m.addEventListener(k, report); } catch (e) {}
                });
                window.qsamRefresh = report;
                setInterval(report, 1500);
                var generation = 0;
                var queue = Promise.resolve();
                window.qsam = {
                  play: async function (id, ms, target) {
                    try {
                      var serial = ++generation;
                      queue = queue.catch(function () {}).then(function () {
                        if (serial !== generation) return;
                        // This preference is not a measurement of the decoded track.
                        try {
                          if (target === 64 || target === 256) {
                            var previous = Number(m.bitrate);
                            if (previous !== target && !(target === 256 && previous > target)) m.bitrate = target;
                          }
                        } catch (_) {}
                        return m.setQueue({ song: id, startPlaying: false });
                      });
                      await queue;
                      if (serial !== generation) return;
                      if (ms > 1500) { try { await m.seekToTime(ms / 1000); } catch (e) {} }
                      if (serial !== generation) return;
                      await m.play();
                      report();
                    } catch (e) { if (serial === generation) err(e); }
                  },
                  pause: function () { generation++; try { m.pause(); } catch (e) {} },
                  resume: function (id, ms) {
                    if (!m.nowPlayingItem || String(m.nowPlayingItem.id) !== id) return this.play(id, ms);
                    try { m.play().catch(err); } catch (e) { err(e); }
                  },
                  seek: function (ms) { try { m.seekToTime(ms / 1000); } catch (e) {} },
                  stop: function () { generation++; try { m.stop(); } catch (e) {} }
                };
                QsApple.onReady(!!m.isAuthorized, m.storefrontId || '');
              }
              connect();
            })();
        """.trimIndent()
    }
}
