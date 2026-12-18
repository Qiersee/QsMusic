package app.qsmusic.feature.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract
import app.qsmusic.core.data.log.AppLogger
import app.qsmusic.core.data.qishui.QishuiApi
import org.json.JSONObject
import java.io.ByteArrayInputStream

class QishuiVerifyActivity : ComponentActivity() {
    private var web: WebView? = null
    private lateinit var root: FrameLayout
    private val main = Handler(Looper.getMainLooper())
    private var done = false

    private val verifyJsUrl by lazy { intent.getStringExtra(EXTRA_JS_URL).orEmpty() }
    private val dataJson by lazy { intent.getStringExtra(EXTRA_DATA_JSON).orEmpty() }

    private val hostHtml: ByteArray by lazy {
        runCatching { assets.open("qishui/verify-host.html").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }
    private val glueJs: ByteArray by lazy {
        runCatching { assets.open("qishui/sdk-glue.js").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }
    private val reactJs: ByteArray by lazy {
        runCatching { assets.open("qishui/react.js").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }
    private val reactDomJs: ByteArray by lazy {
        runCatching { assets.open("qishui/react-dom.js").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (verifyJsUrl.isBlank() || dataJson.isBlank()) {
            finish()
            return
        }
        CookieManager.getInstance().setAcceptCookie(true)
        root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets, v).getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = QishuiApi.PASSPORT_UA
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setBackgroundColor(Color.WHITE)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            addJavascriptInterface(Bridge(), "QsyyVerify")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse? {
                    val path = request.url?.path.orEmpty()
                    if (path == "/qsyy-verify.html") {
                        return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(hostHtml))
                    }
                    if (path.endsWith("/sdk-glue.js")) {
                        return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream(glueJs))
                    }
                    if (path.endsWith("/react.js")) {
                        return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream(reactJs))
                    }
                    if (path.endsWith("/react-dom.js")) {
                        return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream(reactDomJs))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (done || !url.contains("/qsyy-verify.html")) return
                    val js = "window.qsyyStartVerify(${JSONObject.quote(verifyJsUrl)}, ${JSONObject.quote(dataJson)});"
                    view.evaluateJavascript(js, null)
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    AppLogger.w("QishuiQr", "verify WebView render process gone")
                    finishCanceled()
                    return true
                }
            }
        }
        root.addView(wv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        web = wv

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web?.canGoBack() == true) web?.goBack() else finishCanceled()
            }
        })

        wv.loadUrl(VERIFY_HOST_URL)
    }

    inner class Bridge {
        @JavascriptInterface
        fun onFinish(raw: String?) {
            val obj = runCatching { JSONObject(raw.orEmpty()) }.getOrNull()
            val ok = obj?.optBoolean("status", false) == true
            val way = obj?.optString("verifyWay").orEmpty()
            val ticket = obj?.optString("verifyTicket")?.takeIf { it.isNotBlank() }
                ?: obj?.optString("verify_ticket")?.takeIf { it.isNotBlank() }
                ?: obj?.optString("ticket")?.takeIf { it.isNotBlank() }
                ?: obj?.optJSONObject("data")?.optString("ticket")?.takeIf { it.isNotBlank() }
            AppLogger.i("QishuiQr", "verify_finish ok=$ok way=$way hasTicket=${!ticket.isNullOrBlank()}")
            main.post {
                if (done) return@post
                if (ok && !ticket.isNullOrBlank()) {
                    CookieManager.getInstance().flush()
                    done = true
                    setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_VERIFY_TICKET, ticket))
                    finish()
                } else if (!ok) {
                    finishCanceled()
                }
            }
        }

        @JavascriptInterface
        fun onError(message: String?) {
            AppLogger.w("QishuiQr", "verify_error: ${message.orEmpty()}")
        }
    }

    private fun finishCanceled() {
        if (done) return
        done = true
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    data class Input(val jsUrl: String, val dataJson: String)

    class Contract : ActivityResultContract<Input, String?>() {
        override fun createIntent(context: Context, input: Input): Intent =
            Intent(context, QishuiVerifyActivity::class.java)
                .putExtra(EXTRA_JS_URL, input.jsUrl)
                .putExtra(EXTRA_DATA_JSON, input.dataJson)

        override fun parseResult(resultCode: Int, intent: Intent?): String? =
            if (resultCode == Activity.RESULT_OK) intent?.getStringExtra(EXTRA_VERIFY_TICKET) else null
    }

    companion object {
        private const val VERIFY_HOST_URL = "https://api.qishui.com/qsyy-verify.html"
        private const val EXTRA_JS_URL = "jsUrl"
        private const val EXTRA_DATA_JSON = "dataJson"
        private const val EXTRA_VERIFY_TICKET = "verifyTicket"
    }
}
