package app.qsmusic.feature.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContract
import app.qsmusic.core.data.spotify.SpotifyAuth

class SpotifyLoginActivity : ComponentActivity() {
    private var web: WebView? = null
    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val authUrl = intent.getStringExtra(EXTRA_AUTH_URL)
        if (authUrl == null) { finish(); return }

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#121212")) }

        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(insets, v).getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.ime(),
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            setBackgroundColor(Color.parseColor("#121212"))
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    request.url.toString().let { url -> if (request.isForMainFrame && SpotifyAuth.isRedirect(url)) { deliver(url); true } else false }

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {

                    if (SpotifyAuth.isRedirect(url)) { view.stopLoading(); deliver(url) }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (done || view.url != url || !url.startsWith("https://accounts.spotify.com/")) return
                    // Only return a boolean. Never copy the page or the authorization URL into diagnostics.
                    view.evaluateJavascript(
                        """(function(){return /not matching configuration|invalid redirect uri|invalid client id/i.test(document.body && document.body.innerText.slice(0, 1600))})()"""
                    ) { mismatch ->
                        if (!done && view.url == url && mismatch == "true") {
                            done = true
                            setResult(RESULT_CONFIGURATION)
                            finish()
                        }
                    }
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

        if (savedInstanceState == null) view.loadUrl(authUrl) else view.restoreState(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web?.saveState(outState)
    }

    private fun deliver(url: String) {
        if (done) return
        done = true
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_RESULT_URL, url))
        finish()
    }

    override fun onDestroy() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    class Contract : ActivityResultContract<String, String?>() {
        override fun createIntent(context: Context, input: String): Intent =
            Intent(context, SpotifyLoginActivity::class.java).putExtra(EXTRA_AUTH_URL, input)

        override fun parseResult(resultCode: Int, intent: Intent?): String? = when (resultCode) {
            Activity.RESULT_OK -> intent?.getStringExtra(EXTRA_RESULT_URL)
            RESULT_RENDERER_GONE -> RENDERER_GONE
            RESULT_CONFIGURATION -> CONFIGURATION
            else -> null
        }
    }

    companion object {
        private const val TAG = "SpotifyLogin"
        private const val EXTRA_AUTH_URL = "auth_url"
        private const val EXTRA_RESULT_URL = "result_url"
        private const val RESULT_RENDERER_GONE = Activity.RESULT_FIRST_USER + 1
        private const val RESULT_CONFIGURATION = Activity.RESULT_FIRST_USER + 2
        const val CONFIGURATION = "configuration"
        const val RENDERER_GONE = "renderer_gone"
    }
}
