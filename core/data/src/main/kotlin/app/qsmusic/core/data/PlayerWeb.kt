package app.qsmusic.core.data

import android.webkit.PermissionRequest
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.net.URI
import org.json.JSONArray

internal fun trustedPage(url: String?, origin: String): Boolean = runCatching {
    val uri = URI(url ?: return false)
    uri.scheme == "https" && uri.rawUserInfo == null && uri.port in listOf(-1, 443) &&
        uri.host != null && "https://" + uri.host == origin
}.getOrDefault(false)

internal fun PermissionRequest.grantMediaOnly(origins: Set<String>): Boolean {
    val media = PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
    if (media in resources && origins.any { trustedPage(origin.toString(), it) }) {
        grant(arrayOf(media))
        return true
    }
    deny()
    return false
}

internal fun WebView.installPlayerBridge(
    origin: String,
    receive: (JSONArray, JavaScriptReplyProxy) -> Unit,
): Boolean {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false
    WebViewCompat.addWebMessageListener(this, "QsPlayer", setOf(origin)) { _, message, source, mainFrame, reply ->
        if (mainFrame && trustedPage(source.toString(), origin) && trustedPage(url, origin)) {
            try {
                val data = message.data ?: return@addWebMessageListener
                if (data.length <= 8192) receive(JSONArray(data), reply)
            } catch (_: org.json.JSONException) {
                // Ignore incomplete player events.
            } catch (_: IllegalStateException) {
                // Only string messages are supported.
            }
        }
    }
    return true
}
