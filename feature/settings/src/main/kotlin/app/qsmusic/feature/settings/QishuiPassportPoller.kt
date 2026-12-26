package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText
import android.annotation.SuppressLint
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import app.qsmusic.core.data.log.AppLogger
import app.qsmusic.core.data.qishui.QishuiApi
import app.qsmusic.core.data.qishui.QishuiQrPollSpec
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

sealed interface QishuiPollOutcome {
    data object Waiting : QishuiPollOutcome
    data object Scanned : QishuiPollOutcome
    data class NeedVerify(
        val description: String?,
        val verifyUrl: String? = null,
        val rawDataJson: String? = null,
    ) : QishuiPollOutcome
    data object RateLimited : QishuiPollOutcome
    data object Expired : QishuiPollOutcome
    data class Confirmed(val cookieHeader: String) : QishuiPollOutcome
    data class Error(val message: String) : QishuiPollOutcome
}

internal class QishuiPassportPoller(
    private val activity: Activity,
    private val api: QishuiApi,
) {
    private val main = Handler(Looper.getMainLooper())
    private val signerHtml: ByteArray by lazy {
        runCatching { activity.assets.open("qishui/qr-signer.html").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }
    private val glueJs: ByteArray by lazy {
        runCatching { activity.assets.open("qishui/sdk-glue.js").use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }

    private var webView: WebView? = null
    private var pageReady = false
    private var destroyed = false
    private var currentSpec: QishuiQrPollSpec? = null
    private var pendingContinuation: CancellableContinuation<RawPollResult>? = null

    private data class RawPollResult(
        val outcome: QishuiPollOutcome,
        val confirmed: Boolean = false,
        val redirectUrl: String? = null,
        val seedCookies: List<String?> = emptyList(),
    )

    suspend fun pollOnce(spec: QishuiQrPollSpec): QishuiPollOutcome {
        if (destroyed || activity.isFinishing || activity.isDestroyed) {
            return QishuiPollOutcome.Error(UiText.QishuiClosed())
        }
        if (signerHtml.isEmpty() || glueJs.isEmpty()) {
            return QishuiPollOutcome.Error(UiText.QishuiUnavailable())
        }
        val rawOutcome = withTimeoutOrNull(25_000L) {
            suspendCancellableCoroutine<RawPollResult> { cont ->
                currentSpec = spec
                pendingContinuation = cont
                cont.invokeOnCancellation {
                    if (pendingContinuation === cont) pendingContinuation = null
                }
                main.post {
                    if (destroyed || activity.isFinishing || activity.isDestroyed) {
                        deliver(RawPollResult(QishuiPollOutcome.Error(UiText.QishuiClosed())))
                        return@post
                    }
                    if (webView != null && pageReady) {
                        triggerArm()
                    } else {
                        startWebView(spec)
                    }
                }
            }
        } ?: return QishuiPollOutcome.Waiting

        val redirectUrl = rawOutcome.redirectUrl
        if (rawOutcome.confirmed && rawOutcome.outcome !is QishuiPollOutcome.Confirmed && !redirectUrl.isNullOrBlank()) {
            val followed = api.followPassportRedirects(redirectUrl, *rawOutcome.seedCookies.toTypedArray())
            if (!followed.isNullOrBlank()) {
                AppLogger.i("QishuiQr", "confirmed via followPassportRedirects")
                return QishuiPollOutcome.Confirmed(followed)
            }
            // Fallback: load redirectUrl in the hidden WebView to execute any JS-based SSO trampoline.
            val viaWeb = followRedirectInWebView(redirectUrl)
            if (!viaWeb.isNullOrBlank()) {
                AppLogger.i("QishuiQr", "confirmed via hidden WebView redirect")
                return QishuiPollOutcome.Confirmed(viaWeb)
            }
        }
        return rawOutcome.outcome
    }

    private suspend fun followRedirectInWebView(redirectUrl: String): String? {
        if (destroyed || activity.isFinishing || activity.isDestroyed) return null
        val target = if (redirectUrl.startsWith("http", ignoreCase = true)) {
            redirectUrl
        } else {
            "https://api.qishui.com/${redirectUrl.trimStart('/')}"
        }
        main.post {
            pageReady = false
            webView?.loadUrl(target)
        }
        repeat(6) {
            delay(800)
            val cookie = harvestSessionCookie(null)
            if (!cookie.isNullOrBlank()) return cookie
        }
        return null
    }

    private fun harvestSessionCookie(documentCookie: String?): String? {
        val cm = CookieManager.getInstance()
        cm.flush()
        return api.pickSessionCookieString(
            currentSpec?.cookies?.entries?.joinToString("; ") { (k, v) -> "$k=$v" },
            documentCookie,
            cm.getCookie("https://api.qishui.com"),
            cm.getCookie("https://bff-pc.qishui.com"),
            cm.getCookie("https://qishui.com"),
            cm.getCookie("https://music.douyin.com"),
            cm.getCookie("https://luna-web.douyin.com"),
            cm.getCookie("https://douyin.com"),
            cm.getCookie("https://sso.douyin.com"),
            cm.getCookie("https://passport.douyin.com"),
        )
    }

    fun resetSession() {
        pageReady = false
        currentSpec = null
        main.post { destroyWebView() }
    }

    fun destroy() {
        destroyed = true
        pendingContinuation = null
        currentSpec = null
        main.post { destroyWebView() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun startWebView(spec: QishuiQrPollSpec) {
        pageReady = false
        destroyWebView()
        val wv = WebView(activity).apply {
            alpha = 0f
            isFocusable = false
            isClickable = false
        }
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        root?.addView(wv, ViewGroup.LayoutParams(1, 1))
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true
            userAgentString = QishuiApi.PASSPORT_UA
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        cookies.setAcceptThirdPartyCookies(wv, true)
        for ((name, value) in spec.cookies) {
            if (name.startsWith("sessionid")) continue
            val pair = "$name=$value; Path=/; Domain=.qishui.com"
            cookies.setCookie("https://api.qishui.com", pair)
            cookies.setCookie("https://bff-pc.qishui.com", pair)
        }
        cookies.flush()
        wv.addJavascriptInterface(Bridge(), "QsyyQr")
        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val path = request.url?.path.orEmpty()
                if (path == "/qsyy-poll.html") {
                    return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(signerHtml))
                }
                if (path.endsWith("/sdk-glue.js")) {
                    return WebResourceResponse("text/javascript", "utf-8", ByteArrayInputStream(glueJs))
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (destroyed) return
                if (url.contains("/qsyy-poll.html")) {
                    pageReady = true
                    triggerArm()
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                pageReady = false
                if (view === webView) webView = null
                deliver(RawPollResult(QishuiPollOutcome.Waiting))
                return true
            }
        }
        webView = wv
        wv.loadUrl(SIGNER_PAGE_URL)
    }

    private fun triggerArm() {
        val wv = webView ?: return
        wv.evaluateJavascript(
            "window.qsyyWhenReady().then(function(){QsyyQr.arm && QsyyQr.arm()})" +
                ".catch(function(e){QsyyQr.onPoll(JSON.stringify({status:0,error:String(e)}));});",
            null,
        )
    }

    private fun destroyWebView() {
        val wv = webView ?: return
        (wv.parent as? ViewGroup)?.removeView(wv)
        runCatching {
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.destroy()
        }
        webView = null
        pageReady = false
    }

    private fun deliver(result: RawPollResult) {
        val cont = pendingContinuation
        pendingContinuation = null
        if (cont != null && cont.isActive) {
            cont.resume(result)
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun arm() {
            val spec = currentSpec ?: return
            val opts = JSONObject().apply {
                put("postUrl", spec.postUrl)
                put("getUrl", spec.getUrl)
                put("body", spec.body)
                val hdrs = JSONObject()
                for ((k, v) in spec.headers) {
                    if (!k.equals("cookie", ignoreCase = true)) hdrs.put(k, v)
                }
                put("headers", hdrs)
            }
            val js = "qsyyPassportPoll($opts).then(function(r){QsyyQr.onPoll(JSON.stringify(r));})" +
                ".catch(function(e){QsyyQr.onPoll(JSON.stringify({status:0,error:String(e)}));});"
            main.post {
                webView?.evaluateJavascript(js, null)
            }
        }

        @JavascriptInterface
        fun onPoll(raw: String?) {
            val result = parsePollResult(raw.orEmpty())
            deliver(result)
        }
    }

    private fun parsePollResult(raw: String): RawPollResult {
        val payload = runCatching { JSONObject(raw.ifBlank { "{}" }) }.getOrNull()
            ?: return RawPollResult(QishuiPollOutcome.Waiting)
        val err = payload.optString("error").takeIf { it.isNotBlank() }
        val json = payload.optJSONObject("json")
            ?: payload.optString("text").takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (json == null) {
            return RawPollResult(if (err != null) QishuiPollOutcome.Error(err) else QishuiPollOutcome.Waiting)
        }
        val data = json.optJSONObject("data") ?: json
        val errorCode = data.optInt("error_code", 0)
        val status = data.optString("status").lowercase()
        val desc = data.optString("description").takeIf { it.isNotBlank() }
        val redirectUrl = data.optString("redirect_url").ifBlank { data.optString("redirectUrl") }.takeIf { it.isNotBlank() }

        val cm = CookieManager.getInstance()
        cm.flush()
        val seeds = listOf(
            currentSpec?.cookies?.entries?.joinToString("; ") { (k, v) -> "$k=$v" },
            payload.optString("documentCookie"),
            cm.getCookie("https://api.qishui.com"),
            cm.getCookie("https://bff-pc.qishui.com"),
            cm.getCookie("https://qishui.com"),
            cm.getCookie("https://music.douyin.com"),
            cm.getCookie("https://luna-web.douyin.com"),
            cm.getCookie("https://douyin.com"),
            cm.getCookie("https://sso.douyin.com"),
            cm.getCookie("https://passport.douyin.com"),
        )
        val cookieKeys = seeds.filterNotNull()
            .flatMap { it.split(';') }
            .mapNotNull { it.substringBefore('=').trim().takeIf(String::isNotEmpty) }
            .distinct()
        val sessionCookie = api.pickSessionCookieString(*seeds.toTypedArray())
        AppLogger.i(
            "QishuiQr",
            "signed http=${payload.optInt("status", 0)} status=$status err=$errorCode desc=${desc.orEmpty()} hasRedirect=${redirectUrl != null} hasSession=${sessionCookie != null} keys=$cookieKeys",
        )

        if (status == "3" || status == "confirmed" || status == "success") {
            if (!sessionCookie.isNullOrBlank()) {
                return RawPollResult(QishuiPollOutcome.Confirmed(sessionCookie), confirmed = true)
            }
            return RawPollResult(
                outcome = QishuiPollOutcome.Scanned,
                confirmed = true,
                redirectUrl = redirectUrl,
                seedCookies = seeds,
            )
        }
        if (status == "1" || status == "scanned") return RawPollResult(QishuiPollOutcome.Scanned)
        if (status == "2" || status == "5" || status == "expired") return RawPollResult(QishuiPollOutcome.Expired)
        if (errorCode == 2046) {
            val verifyUrl = logAndExtract2046(data)
            return RawPollResult(QishuiPollOutcome.NeedVerify(desc, verifyUrl, data.toString()))
        }
        if (errorCode == 7) return RawPollResult(QishuiPollOutcome.RateLimited)
        return RawPollResult(QishuiPollOutcome.Waiting)
    }

    private fun logAndExtract2046(data: JSONObject): String? {
        val topKeys = data.keys().asSequence().toList()
        val summary = StringBuilder("2046_detail keys=$topKeys")
        var foundUrl: String? = null
        val urlCandidates = listOf("desc_url", "verify_url", "h5_url", "url")
        for (k in urlCandidates) {
            val v = data.optString(k).takeIf { it.startsWith("http", ignoreCase = true) }
            if (v != null) {
                if (foundUrl == null) foundUrl = v
                summary.append(" $k=${v.substringBefore('?')}")
            }
        }
        val confFields = listOf(
            "verify_center_decision_conf",
            "verify_center_secondary_decision_conf",
            "verify_decision_conf",
            "extra",
        )
        for (cf in confFields) {
            val raw = data.optString(cf).takeIf { it.isNotBlank() } ?: continue
            val parsed = runCatching { JSONObject(raw) }.getOrNull()
            if (parsed != null) {
                val pKeys = parsed.keys().asSequence().toList()
                summary.append(" $cf.keys=$pKeys")
                for (sub in listOf("subtype", "verify_way", "verify_type", "verify_scene", "verify_reason", "decision_type", "type", "mobile", "region")) {
                    val sv = parsed.optString(sub).takeIf { it.isNotBlank() }
                    if (sv != null) summary.append(" $cf.$sub=$sv")
                }
                for (uk in urlCandidates) {
                    val uv = parsed.optString(uk).takeIf { it.startsWith("http", ignoreCase = true) }
                    if (uv != null) {
                        if (foundUrl == null) foundUrl = uv
                        summary.append(" $cf.$uk=${uv.substringBefore('?')}")
                    }
                }
                val detailObj = parsed.optJSONObject("detail")
                    ?: parsed.optString("detail").takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }
                if (detailObj != null) {
                    summary.append(" $cf.detail.keys=${detailObj.keys().asSequence().toList()}")
                    for (uk in urlCandidates) {
                        val uv = detailObj.optString(uk).takeIf { it.startsWith("http", ignoreCase = true) }
                        if (uv != null) {
                            if (foundUrl == null) foundUrl = uv
                            summary.append(" $cf.detail.$uk=${uv.substringBefore('?')}")
                        }
                    }
                }
            } else {
                summary.append(" $cf.len=${raw.length}")
            }
        }
        AppLogger.i("QishuiQr", summary.toString())
        return foundUrl
    }

    companion object {
        private const val SIGNER_PAGE_URL = "https://api.qishui.com/qsyy-poll.html"
    }
}
