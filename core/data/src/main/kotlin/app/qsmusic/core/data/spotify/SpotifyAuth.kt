package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.log.NetworkTrace
import app.qsmusic.core.data.log.Engine

import app.qsmusic.core.model.UiText

import android.content.Context
import android.net.Uri
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

data class SpotifyProfile(val id: String, val name: String, val avatarUrl: String?, val premium: Boolean?)

@Singleton
class SpotifyAuth @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("spotify_auth", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().eventListenerFactory { NetworkTrace(Engine.SpotifyAuth) }
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    private val config = context.getSharedPreferences("spotify_connection", Context.MODE_PRIVATE)
    private val _client = MutableStateFlow(config.getString("approvedClientV1", null).orEmpty().takeIf(::validClientId).orEmpty())
    val client: StateFlow<String> = _client
    val clientId: String get() = client.value
    @Volatile private var generation = 0L

    init {
        if (clientId.isEmpty()) prefs.edit().clear().apply()
    }

    @Synchronized
    fun configure(id: String, accepted: Boolean) {
        require(accepted && validClientId(id))
        if (clientId != id) logout()
        config.edit().putString("approvedClientV1", id).apply()
        _client.value = id
    }

    @Synchronized
    fun disconnect() {
        logout()
        config.edit().clear().apply()
        _client.value = ""
    }

    private val _loggedIn = MutableStateFlow(clientId.isNotBlank() && prefs.getString(KEY_REFRESH, null) != null)
    val loggedIn: StateFlow<Boolean> = _loggedIn

    private val _profile = MutableStateFlow(
        prefs.getString(KEY_NAME, null)?.let { SpotifyProfile(prefs.getString(KEY_ID, "") ?: "", it, prefs.getString(KEY_AVATAR, null), spotifyPremium(prefs.getString(KEY_PRODUCT, null))) },
    )
    val profile: StateFlow<SpotifyProfile?> = _profile

    @Synchronized
    fun cancelLogin() {
        prefs.edit().remove(KEY_VERIFIER).remove(KEY_STATE).remove(KEY_STARTED).apply()
    }

    @Synchronized
    private fun consumeVerifier(uri: Uri): String {
        val started = prefs.getLong(KEY_STARTED, 0L)
        val expected = prefs.getString(KEY_STATE, null)
        val verifier = prefs.getString(KEY_VERIFIER, null)
        if (expected == null || verifier == null || uri.getQueryParameters("state").singleOrNull() != expected ||
            System.currentTimeMillis() - started !in 0L..600_000L
        ) throw IOException(UiText.SessionExpiredSignInAgain())
        cancelLogin()
        return verifier
    }

    @Synchronized
    fun authorizeUrl(): String {
        check(clientId.isNotBlank())
        val v = randomString(64)
        val state = randomString(48)
        prefs.edit().putString(KEY_VERIFIER, v).putString(KEY_STATE, state)
            .putLong(KEY_STARTED, System.currentTimeMillis()).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(v.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        return Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build().toString()
    }

    suspend fun finishLogin(redirectUrl: String) {
        val attempt = generation
        if (clientId.isBlank() || !isRedirect(redirectUrl)) throw IOException(UiText.SessionExpiredSignInAgain())
        val uri = Uri.parse(redirectUrl)
        val v = consumeVerifier(uri)
        uri.getQueryParameter("error")?.let { throw IOException("Spotify: " + UiText.SignInDenied() + " (" + it + ")") }
        val code = uri.getQueryParameters("code").singleOrNull()?.takeIf { it.isNotBlank() } ?: throw IOException(UiText.MissingAuthorizationCode())
        tokenRequest(attempt,
            FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", REDIRECT_URI)
                .add("client_id", clientId)
                .add("code_verifier", v)
                .build(),
        )
        synchronized(this) {
            if (attempt != generation) throw IOException(UiText.SessionExpiredSignInAgain())
            prefs.edit().putString("loginSession", java.util.UUID.randomUUID().toString()).apply()
            _loggedIn.value = true
        }
    }

    suspend fun accessToken(): String? = mutex.withLock {
        val attempt = generation
        if (clientId.isBlank()) return@withLock null
        val refresh = prefs.getString(KEY_REFRESH, null) ?: return@withLock null
        val token = prefs.getString(KEY_ACCESS, null)
        if (token != null && System.currentTimeMillis() < prefs.getLong(KEY_EXPIRES, 0) - 60_000) return@withLock token
        tokenRequest(attempt,
            FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .add("client_id", clientId)
                .build(),
        )
        prefs.getString(KEY_ACCESS, null)
    }

    fun invalidate() {
        prefs.edit().putLong(KEY_EXPIRES, 0).apply()
    }

    @Synchronized
    fun saveProfile(p: SpotifyProfile) {
        if (!loggedIn.value) return
        prefs.edit().putString(KEY_ID, p.id).putString(KEY_NAME, p.name)
            .putString(KEY_AVATAR, p.avatarUrl)
            .remove("premium") // Legacy false also represented an absent product.
            .putString(KEY_PRODUCT, p.premium?.let { if (it) "premium" else "free" })
            .apply()
        _profile.value = p
    }

    val sessionKey: String? get() = if (!loggedIn.value) null else prefs.getString("loginSession", profile.value?.id ?: "legacy")
    val canReadRecent: Boolean get() = "user-read-recently-played" in prefs.getString("grantedScopes", "").orEmpty().split(' ')

    @Synchronized
    fun logout() {
        SoloistSettings.enable(context, false)
        generation++
        prefs.edit().clear().apply()
        _profile.value = null
        _loggedIn.value = false
    }

    private suspend fun tokenRequest(attempt: Long, body: FormBody) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://accounts.spotify.com/api/token").post(body).build()
        http.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) {

                if (response.code == 400 && text.contains("invalid_grant")) synchronized(this@SpotifyAuth) {
                    if (generation == attempt) logout()
                }
                throw SpotifyTokenFailure(response.code, "Spotify: " + UiText.TokenRequestFailed() + " (" + response.code + ")")
            }
            val obj = json.parseToJsonElement(text).jsonObject
            val access = obj["access_token"]?.jsonPrimitive?.content ?: throw IOException("Spotify: " + UiText.MissingAccessToken())
            val expires = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600
            val edit = prefs.edit()
                .putString(KEY_ACCESS, access)
                .putLong(KEY_EXPIRES, System.currentTimeMillis() + expires * 1000)
            obj["refresh_token"]?.jsonPrimitive?.content?.let { edit.putString(KEY_REFRESH, it) }
            obj["scope"]?.jsonPrimitive?.content?.let { edit.putString("grantedScopes", it) }
            synchronized(this@SpotifyAuth) {
                if (generation != attempt) throw IOException(UiText.SessionExpiredSignInAgain())
                edit.apply()
            }
        }
    }

    private fun randomString(length: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val random = SecureRandom()
        return buildString { repeat(length) { append(chars[random.nextInt(chars.length)]) } }
    }

    companion object {

        fun validClientId(value: String) = value.matches(Regex("[A-Za-z0-9]{32}"))

        fun isRedirect(url: String): Boolean =
            url.substringBefore('?') == REDIRECT_URI && '#' !in url

        private const val KEY_STATE = "loginState"
        private const val KEY_STARTED = "loginStarted"
        const val REDIRECT_URI = "http://127.0.0.1:8989/login"
        private const val SCOPES =
            "streaming user-read-recently-played user-read-email user-read-private user-read-playback-state user-modify-playback-state " +
                "user-library-read user-library-modify playlist-read-private playlist-read-collaborative " +
                "playlist-modify-public playlist-modify-private user-follow-read user-follow-modify"
        private const val KEY_ACCESS = "access"
        private const val KEY_REFRESH = "refresh"
        private const val KEY_EXPIRES = "expires"
        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"
        private const val KEY_AVATAR = "avatar"
        private const val KEY_PRODUCT = "subscriptionProduct"
        private const val KEY_VERIFIER = "verifier"
    }
}


internal fun spotifyPremium(product: String?): Boolean? = when (product?.trim()?.lowercase()) {
    "premium" -> true
    "free", "open" -> false
    else -> null
}

internal class SpotifyTokenFailure(val status: Int, message: String) : IOException(message)
