package app.qsmusic.core.data.youtube

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.qsmusic.core.data.spotify.SpotifyPlayback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class YouTubeEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var web: WebView? = null
    @Volatile private var startedTrackId: String? = null
    @Volatile private var wantedPositionMs: Long = 0L

    private val _playback = MutableStateFlow(SpotifyPlayback())
    val playback: StateFlow<SpotifyPlayback> = _playback

    private val _error = MutableStateFlow<DiagnosticDetail?>(null)
    val error: StateFlow<DiagnosticDetail?> = _error

    fun clearError() { _error.value = null }

    @Volatile var wantedTrackId: String? = null
        private set

    private var wantsSound = false

    fun wake() {
        web?.apply { resumeTimers(); onResume() }
        js("window.qsytRefresh && qsytRefresh()")
    }

    fun recover(id: String, position: Long) {
        if (wantedTrackId != id || !wantsSound) return
        val previous = web
        web = null
        previous?.destroy()
        play(id, position)
    }

    fun stalled() {
        wantsSound = false
        startedTrackId = null
        _error.value = DiagnosticDetail(kind = FailureKind.Timeout)
    }

    fun play(trackId: String, positionMs: Long) {
        wantsSound = true
        wantedTrackId = trackId
        startedTrackId = trackId
        _playback.value = SpotifyPlayback()
        wantedPositionMs = positionMs.coerceAtLeast(0)
        main.post {
            if (wantedTrackId != trackId) return@post
            val view = web ?: create()
            view.onResume()
            view.loadUrl("https://music.youtube.com/watch?v=$trackId")
        }
    }

    fun pause() {
        wantsSound = false
        js("window.qsyt && qsyt.pause()")
    }

    fun resume(trackId: String, positionMs: Long) {
        wantsSound = true
        wake()
        if (startedTrackId != trackId || web == null) { play(trackId, positionMs); return }
        wantedPositionMs = positionMs.coerceAtLeast(0)
        js("window.qsyt && qsyt.resume($wantedPositionMs)")
    }

    fun seek(positionMs: Long) {
        wantedPositionMs = positionMs.coerceAtLeast(0)
        js("window.qsyt && qsyt.seek($wantedPositionMs)")
    }

    fun stop() {
        wantsSound = false
        wantedTrackId = null
        startedTrackId = null
        _playback.value = SpotifyPlayback()
        js("window.qsyt && qsyt.pause()")
    }

    fun release() {
        stop()
        main.post { web?.destroy(); web = null }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(): WebView {
        val view = WebView(context)
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        view.layout(0, 0, 1280, 800)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = UA
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                view, EARLY_AUDIO, setOf("https://music.youtube.com")
            )
        }
        view.webViewClient = object : WebViewClient() {
            private fun install(view: WebView, url: String) {
                if (web !== view || !url.startsWith("https://music.youtube.com/") ||
                    view.url?.startsWith("https://music.youtube.com/") != true) return
                val want = wantedTrackId?.filter { it.isLetterOrDigit() || it == '-' || it == '_' } ?: return
                if (android.net.Uri.parse(url).getQueryParameter("v") != want) return
                view.evaluateJavascript("if (!window.qsytInstalled) { window.qsytWant = {id: '$want', ms: $wantedPositionMs, play: $wantsSound}; } window.qsGain = $appGain; " + CONTROL, null)
            }

            override fun onPageCommitVisible(view: WebView, url: String) = install(view, url)
            override fun onPageFinished(view: WebView, url: String) = install(view, url)

            override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame) _error.value = DiagnosticDetail(kind = FailureKind.Network)
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                Log.w(TAG, "render process gone, crashed=${detail.didCrash()}")
                if (web === view) {
                    web = null
                    startedTrackId = null
                }
                view.destroy()
                return true
            }
        }
        view.webChromeClient = WebChromeClient()
        view.addJavascriptInterface(Bridge(view), "QsYouTube")
        view.resumeTimers()
        view.onResume()
        web = view
        return view
    }

    private var appGain = 1f

    fun setAppGain(value: Float) {
        if (appGain == value) return
        appGain = value.coerceIn(0f, 1f)
        js("window.qsGain = $appGain; var video = document.querySelector('video'); if (video) video.volume = $appGain;")
    }

    private fun js(code: String) {
        val owner = web ?: return
        main.post { if (web === owner) owner.evaluateJavascript(code, null) }
    }

    private inner class Bridge(private val owner: WebView) {
        @android.webkit.JavascriptInterface
        fun onState(paused: Boolean, position: Double, duration: Double, trackId: String) {
            if (web !== owner || wantedTrackId != trackId) return
            _playback.value = SpotifyPlayback(trackId.ifBlank { null }, paused, position.toLong(), duration.toLong(), SystemClock.elapsedRealtime())
        }

        @android.webkit.JavascriptInterface
        fun onError(message: String) {
            if (web !== owner || wantedTrackId == null) return
            Log.w(TAG, "error: $message")
            _error.value = DiagnosticDetail(kind = when (message.trim()) {
                "100" -> FailureKind.NotFound
                "5", "101", "150" -> FailureKind.Unsupported
                else -> FailureKind.Unknown
            })
        }
    }

    companion object {
        private const val TAG = "YouTubeEngine"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val EARLY_AUDIO = """
            (function () {
              if (window !== window.top) return;
              function guard(e) {
                if (e.target && e.target.tagName === 'VIDEO' && !window.qsytInstalled) e.target.muted = true;
              }
              ['loadstart','loadedmetadata','play','playing'].forEach(function (name) {
                document.addEventListener(name, guard, true);
              });
            })();
        """.trimIndent()

        val CONTROL = """
            (function () {
              if (window.qsytInstalled) return;
              window.qsytInstalled = true;
              function vid() { return document.querySelector('#movie_player video.html5-main-video') || document.querySelector('video'); }
              function mp() { var p = document.getElementById('movie_player'); return (p && p.seekTo && p.playVideo) ? p : null; }
              function seekTo(ms) { var p = mp(); if (p) p.seekTo(ms / 1000, true); else { var v = vid(); if (v) v.currentTime = ms / 1000; } }
              function applyGain(v) {
                if (v && typeof window.qsGain === 'number' && v.volume !== window.qsGain) v.volume = window.qsGain;
              }
              document.addEventListener('loadedmetadata', function (e) { if (e.target === vid()) applyGain(e.target); }, true);
              function playIt() { applyGain(vid()); var p = mp(); if (p) p.playVideo(); else { var v = vid(); if (v) v.play().catch(function () {}); } }
              function pauseIt() { var p = mp(); if (p) p.pauseVideo(); else { var v = vid(); if (v) v.pause(); } }
              function dead() { var v = vid(); return !v || (!v.src && v.readyState === 0); }
              function reopen() { var w = window.qsytWant; var id = (w && w.id) || curId(); if (id) location.href = 'https://music.youtube.com/watch?v=' + id; }
              function curId() { try { return new URLSearchParams(location.search).get('v') || ''; } catch (e) { return ''; } }
              var applied = null, observed = null, retry = 0, wasAd = false, lastSkip = -Infinity;
              var watch = new MutationObserver(function () { tick(); });
              function tick() {
                var v = vid();
                if (!v) return;
                var player = document.getElementById('movie_player');
                if (player !== observed) {
                  watch.disconnect();
                  observed = player;
                  if (player) watch.observe(player, { attributes: true, attributeFilter: ['class'] });
                }
                var w = window.qsytWant, id = curId();
                var marker = document.querySelector('.ytp-ad-player-overlay-instream-info');
                var ad = !!document.querySelector('.ad-showing, .ad-interrupting') ||
                  !!(marker && marker.getClientRects().length && getComputedStyle(marker).visibility === 'visible');
                var mediaId = '';
                try { mediaId = player && player.getVideoData && player.getVideoData().video_id || ''; } catch (_) {}
                if (ad) {
                  wasAd = true;
                  if (!v.muted) v.muted = true;
                  if (performance.now() - lastSkip > 500) {
                    lastSkip = performance.now();
                    try { if (isFinite(v.duration) && v.duration > 0) v.currentTime = v.duration; } catch (_) {}
                    var skip = document.querySelector('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern');
                    if (skip && !skip.disabled) skip.click();
                  }
                  return;
                }
                if (!w || !w.id || id !== w.id || (mediaId && mediaId !== w.id) || v.readyState < 1) {
                  if (!v.muted) v.muted = true;
                  if (w && id && id !== w.id && !v.paused) pauseIt();
                  return;
                }
                // The ad class can disappear before the video element switches sources.
                if (wasAd) {
                  if (retry) clearTimeout(retry);
                  wasAd = false;
                  retry = setTimeout(function () { retry = 0; tick(); }, 180);
                  return;
                }
                if (retry) return;
                applyGain(v);
                if (!w.play && !v.paused) pauseIt();
                if (v.muted && w.play) v.muted = false;
                if (applied !== w) {
                  applied = w;
                  if (w.ms > 1500) seekTo(w.ms);
                  if (w.play) playIt(); else pauseIt();
                }
                QsYouTube.onState(v.paused, (v.currentTime || 0) * 1000, (isFinite(v.duration) ? v.duration : 0) * 1000, id);
              }
              window.qsytRefresh = tick;
              ['loadedmetadata', 'play', 'playing', 'volumechange', 'canplay'].forEach(function (name) {
                document.addEventListener(name, function (e) { if (e.target === vid()) tick(); }, true);
              });
              setInterval(tick, 750);
              tick();
              window.qsyt = {
                pause: function () { if (window.qsytWant) window.qsytWant.play = false; pauseIt(); },
                resume: function (ms) { if (window.qsytWant) { window.qsytWant.play = true; window.qsytWant.ms = ms; } if (dead()) reopen(); else playIt(); },
                seek: function (ms) { if (window.qsytWant) window.qsytWant.ms = ms; if (!dead()) seekTo(ms); }
              };
            })();
        """.trimIndent()
    }
}
