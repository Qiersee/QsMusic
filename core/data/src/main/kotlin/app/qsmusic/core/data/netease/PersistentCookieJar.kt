package app.qsmusic.core.data.netease

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PersistentCookieJar @Inject constructor(@ApplicationContext context: Context) : CookieJar {
    private val prefs = context.getSharedPreferences("netease_cookies", Context.MODE_PRIVATE)
    private val cookies = mutableMapOf<String, Cookie>()

    init {
        prefs.all.forEach { (key, value) ->
            val raw = value as? String ?: return@forEach
            val domain = key.substringAfter('|').substringBefore('|').trimStart('.')
            Cookie.parse("https://$domain/".toHttpUrl(), raw)?.let { cookies[key] = it }
        }
    }

    private fun Cookie.storageKey() = "$name|$domain|$path"

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val editor = prefs.edit()
        cookies.forEach { cookie ->
            val key = cookie.storageKey()
            if (cookie.expiresAt < System.currentTimeMillis()) {
                this.cookies.remove(key)
                editor.remove(key)
            } else {
                this.cookies[key] = cookie
                editor.putString(key, cookie.toString())
            }
        }
        editor.apply()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.entries.removeAll { it.value.expiresAt < now }

        val asHttps = url.newBuilder().scheme("https").build()
        return cookies.values.filter { it.matches(asHttps) }
    }

    @Synchronized
    fun valueOf(name: String): String? = cookies.values.firstOrNull { it.name == name }?.value

    @Synchronized
    fun clear() {
        cookies.clear()
        prefs.edit().clear().apply()
    }
}
