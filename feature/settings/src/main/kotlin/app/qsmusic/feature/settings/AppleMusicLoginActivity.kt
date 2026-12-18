package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText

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
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract
import app.qsmusic.core.data.applemusic.AppleMusicApi

class AppleMusicLoginActivity : ComponentActivity() {
    private var web: WebView? = null
    private var popup: WebView? = null
    private lateinit var root: FrameLayout
    private var done = false
    private val cookieUrl by lazy { intent.getStringExtra(EXTRA_COOKIE_URL) ?: "https://music.apple.com" }
    private val cookieName by lazy { intent.getStringExtra(EXTRA_COOKIE_NAME) ?: "media-user-token" }
    private val desktop by lazy { intent.getBooleanExtra(EXTRA_DESKTOP, true) }
    private val main = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            if (done) return
            if (detected()) {
                CookieManager.getInstance().flush()
                finishWith(Activity.RESULT_OK)
            } else {
                main.postDelayed(this, 1000)
            }
        }
    }

    private fun detected(): Boolean {
        val names = cookieName.split('|')
        val urls = listOf(cookieUrl) + extraCookieUrls
        val cm = CookieManager.getInstance()
        return urls.any { u -> val c = cm.getCookie(u) ?: return@any false; names.any { n -> c.split(';').any { it.trim().startsWith("$n=") } } }
    }

    private val extraCookieUrls by lazy { intent.getStringArrayExtra(EXTRA_EXTRA_COOKIE_URLS)?.toList().orEmpty() }
    private val manualDone by lazy { intent.getBooleanExtra(EXTRA_MANUAL_DONE, false) }

    private fun addDoneCapsule() {
        val d = resources.displayMetrics.density
        val pill = android.widget.TextView(this).apply {
            text = UiText.IMSignedIn()
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setPadding((28 * d).toInt(), 0, (28 * d).toInt(), 0)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 999f
                setColor(Color.argb(235, 28, 28, 30))
            }
            elevation = 8 * d
            alpha = 0f
            translationY = 24 * d
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(120).start()
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
                }
                false
            }
            setOnClickListener { confirmManually() }
        }
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (50 * d).toInt(), android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL)
        lp.bottomMargin = (72 * d).toInt()
        root.addView(pill, lp)
        pill.animate().alpha(1f).translationY(0f).setStartDelay(400).setDuration(320).setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        capsule = pill
    }

    private var capsule: android.view.View? = null
    private var manualPending = false

    private fun confirmManually() {
        if (done || manualPending) return
        if (detected()) { CookieManager.getInstance().flush(); finishWith(Activity.RESULT_OK); return }
        manualPending = true
        capsule?.animate()?.alpha(0.55f)?.setDuration(200)?.start()
        web?.loadUrl(cookieUrl)
        main.postDelayed({
            if (done) return@postDelayed
            CookieManager.getInstance().flush()
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RESULT_MANUAL, !detected()))
            done = true
            finish()
        }, 4000)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(): WebView = WebView(this).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        if (desktop) {
            settings.userAgentString = AppleMusicApi.UA

            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
        } else {

            settings.userAgentString = settings.userAgentString.replace("; wv", "")
        }
        setBackgroundColor(Color.WHITE)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val startUrl = intent.getStringExtra(EXTRA_URL) ?: "https://music.apple.com/cn/browse"
        CookieManager.getInstance().setAcceptCookie(true)

        root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets, v).getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val view = newWebView().apply {
            webViewClient = client()
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    popup?.let { root.removeView(it); it.destroy() }
                    val child = newWebView().apply {
                        webViewClient = client()
                        webChromeClient = object : WebChromeClient() {
                            override fun onCloseWindow(window: WebView) = closePopup()
                        }
                    }
                    root.addView(child, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    popup = child
                    transport.webView = child
                    resultMsg.sendToTarget()
                    return true
                }
            }
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        if (manualDone) addDoneCapsule()
        web = view

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val p = popup
                when {
                    p != null && p.canGoBack() -> p.goBack()
                    p != null -> closePopup()
                    web?.canGoBack() == true -> web?.goBack()
                    else -> finish()
                }
            }
        })

        if (savedInstanceState == null) view.loadUrl(startUrl) else view.restoreState(savedInstanceState)
        main.post(poll)
    }

    private fun client() = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            poll.run()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(TAG, "render process gone, crashed=${detail.didCrash()}")
            finishWith(RESULT_RENDERER_GONE)
            if (view === web) web = null
            if (view === popup) popup = null
            return true
        }
    }

    private fun closePopup() {
        popup?.let { root.removeView(it); it.destroy() }
        popup = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    private fun finishWith(code: Int) {
        if (done) return
        done = true
        setResult(code)
        finish()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        closePopup()
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    class Contract : ActivityResultContract<String, Boolean?>() {
        override fun createIntent(context: Context, input: String): Intent =
            Intent(context, AppleMusicLoginActivity::class.java).putExtra(EXTRA_URL, input)

        override fun parseResult(resultCode: Int, intent: Intent?): Boolean? = parse(resultCode)
    }

    class YouTubeContract : ActivityResultContract<Unit, Boolean?>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Intent(context, AppleMusicLoginActivity::class.java)
                .putExtra(EXTRA_URL, "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com")
                .putExtra(EXTRA_COOKIE_URL, "https://music.youtube.com")
                .putExtra(EXTRA_COOKIE_NAME, "SAPISID|__Secure-3PAPISID")
                .putExtra(EXTRA_EXTRA_COOKIE_URLS, arrayOf("https://www.youtube.com", "https://youtube.com"))
                .putExtra(EXTRA_DESKTOP, false)
                .putExtra(EXTRA_MANUAL_DONE, true)

        override fun parseResult(resultCode: Int, intent: Intent?): Boolean? = parse(resultCode)
    }

    companion object {
        private const val TAG = "AppleMusicLogin"
        private const val EXTRA_URL = "url"
        private const val EXTRA_COOKIE_URL = "cookieUrl"
        private const val EXTRA_COOKIE_NAME = "cookieName"
        private const val EXTRA_DESKTOP = "desktop"
        private const val EXTRA_EXTRA_COOKIE_URLS = "extraCookieUrls"
        private const val EXTRA_MANUAL_DONE = "manualDone"
        const val EXTRA_RESULT_MANUAL = "manual"

        private fun parse(resultCode: Int): Boolean? = when (resultCode) {
            Activity.RESULT_OK -> true
            RESULT_RENDERER_GONE -> null
            else -> false
        }
        private const val RESULT_RENDERER_GONE = Activity.RESULT_FIRST_USER + 1
    }
}
