package app.qsmusic.feature.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import app.qsmusic.core.data.qq.QqSession
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract

class QqLoginActivity : ComponentActivity() {
    @javax.inject.Inject lateinit var qq: app.qsmusic.core.data.qq.QqMusicApi
    private lateinit var confirm: android.widget.Button
    private var checking = false
    private var pending: Pair<String, String>? = null
    private var since = 0L
    private val labels by lazy { app.qsmusic.core.data.AppLanguage.localized(this) }
    private var web: WebView? = null
    private var done = false
    private var rejected = emptySet<String>()
    private val handler = Handler(Looper.getMainLooper())
    private val cookiePoller = object : Runnable {
        override fun run() {
            if (done) return
            checkCookies()
            if (!done) handler.postDelayed(this, 1200L)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets, v).getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (intent.getBooleanExtra(EXTRA_EXPIRED, false)) {
            rejected = app.qsmusic.core.data.qq.QqSession.musicKeys(headers(cm))
        }

        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = DESKTOP_UA
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
            cm.setAcceptThirdPartyCookies(this, true)

            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?,
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val temp = WebView(this@QqLoginActivity).apply {
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                                val u = req.url.toString()
                                if (u.startsWith("http://") || u.startsWith("https://")) {
                                    this@apply.destroy()
                                    view.loadUrl(u)
                                    return true
                                }
                                return handleExternalScheme(req)
                            }
                        }
                    }
                    transport.webView = temp
                    resultMsg.sendToTarget()
                    return true
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    if (u.startsWith("http://") || u.startsWith("https://")) return false
                    return handleExternalScheme(request)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    super.onPageFinished(view, url)
                    checkCookies()
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    Log.w(TAG, "render process gone, crashed=${detail.didCrash()}")
                    if (!done) {
                        done = true
                        setResult(RESULT_RENDERER_GONE)
                        finish()
                    }
                    web = null
                    return true
                }
            }
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val dp = resources.displayMetrics.density
        val margin = (16 * dp).toInt()
        confirm = android.widget.Button(this).apply {
            isAllCaps = false
            text = labels.getString(R.string.qq_confirm)
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(margin, 0, margin, 0)
            minimumHeight = (48 * dp).toInt()
            elevation = 5f * dp
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xF2192422.toInt())
                cornerRadius = 24f * dp
            }
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
            setOnClickListener { checkCookies(manual = true) }
        }
        root.addView(confirm, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM or android.view.Gravity.END).apply {
            marginEnd = margin
            bottomMargin = margin
        })
        setContentView(root)
        web = view

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val w = web
                if (w != null && w.canGoBack()) w.goBack() else finish()
            }
        })

        if (savedInstanceState == null) view.loadUrl(LOGIN_URL) else view.restoreState(savedInstanceState)
        handler.postDelayed(cookiePoller, 1500L)
    }

    private fun handleExternalScheme(request: WebResourceRequest): Boolean {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
        return true
    }

    private fun headers(cm: CookieManager) =
        listOf("https://u.y.qq.com", "https://y.qq.com").map { cm.getCookie(it).orEmpty() }

    private fun checkCookies(manual: Boolean = false) {
        if (done || checking || isFinishing || isDestroyed) return
        val cm = CookieManager.getInstance()
        val snapshot = headers(cm)
        val fresh = QqSession.read(snapshot, rejected)
        if (!manual) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (pending != fresh) {
                pending = fresh
                since = now
            } else if (fresh != null && now - since >= 500L) {
                cm.flush()
                deliver(fresh.first, fresh.second)
            }
            return
        }

        // A user returning from QQ may have a valid session that predates this WebView.
        // Never accept a previously rejected cookie solely because the button was tapped.
        checking = true
        pending = null
        confirm.isEnabled = false
        confirm.text = labels.getString(R.string.qq_checking)
        lifecycleScope.launch {
            try {
                kotlinx.coroutines.delay(250)
                val current = headers(cm)
                val candidate = QqSession.read(current, rejected) ?: QqSession.read(current)
                if (candidate != null) {
                    val (cookie, uin) = candidate
                    val valid = qq.verifyBrowserSession(cookie, uin)
                    val latest = headers(cm)
                    if (valid && !isFinishing && !isDestroyed && !done &&
                        (QqSession.read(latest, rejected) ?: QqSession.read(latest)) == candidate) {
                        cm.flush()
                        deliver(cookie, uin)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the page and let the user retry without disclosing account data.
            } finally {
                checking = false
                if (!done && !isFinishing && !isDestroyed) {
                    rejected = rejected + QqSession.musicKeys(snapshot)
                    confirm.isEnabled = true
                    confirm.text = labels.getString(R.string.qq_retry)
                }
            }
        }
    }

    private fun deliver(cookie: String, uin: String) {
        if (done) return
        done = true
        handler.removeCallbacks(cookiePoller)
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_COOKIE, cookie).putExtra(EXTRA_UIN, uin))
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    override fun onDestroy() {
        handler.removeCallbacks(cookiePoller)
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    data class Result(val cookie: String, val uin: String, val rendererGone: Boolean = false)

    class Contract : ActivityResultContract<Boolean, Result?>() {
        override fun createIntent(context: Context, input: Boolean): Intent =
            Intent(context, QqLoginActivity::class.java).putExtra(EXTRA_EXPIRED, input)

        override fun parseResult(resultCode: Int, intent: Intent?): Result? = when (resultCode) {
            Activity.RESULT_OK -> {
                val cookie = intent?.getStringExtra(EXTRA_COOKIE) ?: return null
                val uin = intent.getStringExtra(EXTRA_UIN) ?: return null
                Result(cookie, uin)
            }
            RESULT_RENDERER_GONE -> Result("", "", rendererGone = true)
            else -> null
        }
    }

    companion object {
        private const val TAG = "QqLogin"
        private const val LOGIN_URL = "https://y.qq.com/"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val EXTRA_EXPIRED = "expired"
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_UIN = "uin"
        private const val RESULT_RENDERER_GONE = Activity.RESULT_FIRST_USER + 1
    }
}
