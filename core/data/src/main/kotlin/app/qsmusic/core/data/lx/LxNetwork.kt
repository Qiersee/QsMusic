package app.qsmusic.core.data.lx

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody

internal object LxNetwork {
    fun publicAddress(ip: InetAddress): Boolean {
        if (ip.isAnyLocalAddress || ip.isLinkLocalAddress || ip.isLoopbackAddress ||
            ip.isSiteLocalAddress || ip.isMulticastAddress) return false
        val a = ip.address
        val first = a[0].toInt() and 255
        val second = a[1].toInt() and 255
        if (a.size == 16) return first in 32..63 && !(first == 32 && second == 2)
        return first in 1..223 && !(first == 100 && second in 64..127) &&
            !(first == 198 && second in 18..19) && !(first == 192 && second == 0)
    }

    class HttpFailure(val status: Int) : IOException()
    class InvalidScript : IOException()
    class DestinationDenied : IOException()
    class ScriptTooLarge : IOException()

    // A dedicated client with no cookies, credentials, local proxy or automatic redirects.
    val client = OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                Dns.SYSTEM.lookup(hostname).filter(::publicAddress).ifEmpty { throw DestinationDenied() }
        })
        .addInterceptor { chain ->
            val url = chain.request().url
            if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.port !in listOf(80, 443))
                throw DestinationDenied()
            if (url.host.contains(':') || url.host.all { it.isDigit() || it == '.' }) {
                if (!publicAddress(InetAddress.getByName(url.host))) throw DestinationDenied()
            }
            chain.proceed(chain.request())
        }
        .connectTimeout(5, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build()

    fun text(input: InputStream): String = input.use {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            if (output.size() + n > 512 * 1024) throw ScriptTooLarge()
            output.write(buffer, 0, n)
        }
        output.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    }

    private fun fetch(request: Request, timeout: Long): Response {
        val call = client.newCall(request)
        call.timeout().timeout(timeout.coerceIn(1, 6000), TimeUnit.MILLISECONDS)
        return call.execute()
    }

    private val downloads by lazy {
        client.newBuilder().retryOnConnectionFailure(true)
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    }

    fun normalizeLink(input: String) = input.trim { it.isWhitespace() || it == '\uFEFF' || it == '\u200B' }
        .removeSurrounding("<", ">").trim()

    fun candidates(input: String): List<HttpUrl> {
        val url = normalizeLink(input).toHttpUrlOrNull() ?: return emptyList()
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return emptyList()
        val hosts = listOf("cdn.jsdelivr.net", "fastly.jsdelivr.net", "gcore.jsdelivr.net")
        if (url.host !in hosts || url.port != 443 || url.query != null || url.fragment != null ||
            !url.encodedPath.startsWith("/gh/") || !url.encodedPath.endsWith(".js", true)) return listOf(url)
        return listOf(url) + hosts.filterNot { it == url.host }.map { url.newBuilder().host(it).build() }
    }

    fun download(url: String): String {
        val links = candidates(url)
        require(links.isNotEmpty())
        var failure: IOException? = null
        for (link in links) {
            try {
                return downloadFrom(link)
            } catch (e: IOException) {
                if (e is ScriptTooLarge || e is java.nio.charset.CharacterCodingException ||
                    (e is HttpFailure && e.status in listOf(401, 403, 429))) throw e
                failure = e
            }
        }
        throw requireNotNull(failure)
    }

    private fun downloadFrom(link: HttpUrl): String {
        var request = Request.Builder().url(link).build()
        val deadline = android.os.SystemClock.elapsedRealtime() + 12000
        repeat(4) {
            require(request.isHttps)
            val remaining = deadline - android.os.SystemClock.elapsedRealtime()
            check(remaining > 0)
            val call = downloads.newCall(request)
            call.timeout().timeout(remaining, TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                if (response.isSuccessful) {
                    val script = text(response.body.byteStream())
                    if (script.isBlank() || script.trimStart().startsWith("<")) throw InvalidScript()
                    return script
                }
                if (!response.isRedirect) throw HttpFailure(response.code)
                val target = request.url.resolve(requireNotNull(response.header("Location")))
                request = Request.Builder().url(requireNotNull(target)).build()
            }
        }
        error("Too many redirects")
    }

    fun execute(msg: JsonObject, remainingMs: Long): JsonObject {
        val opts = msg["options"] as? JsonObject ?: buildJsonObject {}
        val builder = Request.Builder().url(msg.getValue("url").jsonPrimitive.content)
        (opts["headers"] as? JsonObject)?.forEach { (key, value) ->
            if (key.lowercase() !in setOf("cookie", "host", "connection", "content-length", "transfer-encoding", "proxy-authorization"))
                builder.header(key, value.jsonPrimitive.content)
        }
        when (opts["method"]?.jsonPrimitive?.content?.uppercase() ?: "GET") {
            "GET" -> Unit
            "POST" -> {
                val form = opts["form"] as? JsonObject
                val body = opts["body"]
                builder.post(if (form != null) FormBody.Builder().apply {
                    form.forEach { (key, value) -> add(key, value.jsonPrimitive.content) }
                }.build() else ((body as? JsonPrimitive)?.content ?: body?.toString().orEmpty())
                    .toRequestBody(if (body is JsonObject) "application/json".toMediaTypeOrNull() else null))
            }
            else -> error("Unsupported method")
        }
        val timeout = opts["timeout"]?.jsonPrimitive?.longOrNull ?: 5000L
        return fetch(builder.build(), minOf(remainingMs, timeout)).use { r ->
            val raw = text(r.body.byteStream())
            val body = if (raw.trimStart().firstOrNull() in listOf('{','['))
                runCatching { Json.parseToJsonElement(raw) }.getOrNull() else null
            buildJsonObject {
                put("statusCode", r.code)
                put("statusMessage", r.message)
                put("body", body ?: JsonPrimitive(raw))
                putJsonObject("headers") {
                    for (name in r.headers.names()) if (!name.equals("set-cookie", true))
                        put(name.lowercase(), r.header(name))
                }
            }
        }
    }
}
