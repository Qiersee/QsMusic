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
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract

class QqLoginActivity : ComponentActivity() {
    private var web: WebView? = null
    private var done = false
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

    private fun checkCookies() {
        val cm = CookieManager.getInstance()
        val sources = listOf("https://y.qq.com", "https://u.y.qq.com", "https://qq.com")
        val merged = linkedMapOf<String, String>()
        for (domain in sources) {
            val raw = cm.getCookie(domain).orEmpty()
            if (raw.isBlank()) continue
            raw.split(";").forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val k = part.substring(0, idx).trim()
                    val v = part.substring(idx + 1).trim()
                    if (v.isNotBlank()) merged[k] = v
                }
            }
        }
        val uin = merged["uin"]?.takeIf { it.isNotBlank() && it != "0" }
            ?: merged["wxuin"]?.takeIf { it.isNotBlank() && it != "0" }
            ?: merged["p_uin"]?.takeIf { it.isNotBlank() && it != "0" }
            ?: return
        val key = merged["qqmusic_key"]?.takeIf { it.isNotBlank() }
            ?: merged["qm_keyst"]?.takeIf { it.isNotBlank() }
            ?: return
        if (key.length < 10) return
        cm.flush()
        val cookieString = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
        deliver(cookieString, uin)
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

    class Contract : ActivityResultContract<Unit, Result?>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Intent(context, QqLoginActivity::class.java)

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
        private const val EXTRA_COOKIE = "cookie"
        private const val EXTRA_UIN = "uin"
        private const val RESULT_RENDERER_GONE = Activity.RESULT_FIRST_USER + 1
    }
}
