package app.qsmusic.core.data.spotify

import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.qsmusic.core.data.spotify.nativeplayback.NativeGrant
import app.qsmusic.core.data.spotify.nativeplayback.NativeGrantProvider
import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback.Failure
import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback.Rejected
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

internal object SpotifyAccountCheck {
    const val NO_SESSION = -1
    const val CHANGED = -2
    const val FREE = -3
    const val MISSING_TOKEN = -4
    const val TOKEN_IO = -5
    const val TOKEN_RESPONSE = -6
    const val NO_PROFILE = -7

    fun verify(active: Boolean, premium: Boolean?) {
        if (!active) throw Rejected(Failure.ACCOUNT, CHANGED)
        // Unknown subscription is not evidence of a free account. Spotify decides entitlement.
        if (premium == false) throw Rejected(Failure.ACCOUNT, FREE)
    }
}

internal object SpotifyMedia {
    const val ORIGIN = "https://spclient.wg.spotify.com"
    const val LICENSE = "$ORIGIN/widevine-license/v1/audio/license"
    private val track = Regex("[a-zA-Z0-9]{22}")
    private val file = Regex("[a-fA-F0-9]{2,128}")

    fun metadata(id: String): HttpUrl {
        if (!track.matches(id)) throw Rejected(Failure.MEDIA)
        return "$ORIGIN/track-playback/v1/media/spotify%3Atrack%3A$id".toHttpUrl().newBuilder()
            .addQueryParameter("manifestFileFormat", "file_ids_mp4")
            .addQueryParameter("manifestFileFormat", "file_ids_mp4_dual").build()
    }

    fun manifest(body: String, id: String): String? {
        val root = Json.parseToJsonElement(body) as? JsonObject ?: return null
        val media = root["media"] as? JsonObject ?: return null
        val entry = media["spotify:track:$id"] as? JsonObject ?: return null
        val item = entry["item"] as? JsonObject ?: return null
        val formats = item["manifest"] as? JsonObject ?: return null
        val pick = sequenceOf("file_ids_mp4", "file_ids_mp4_dual")
            .flatMap { (formats[it] as? JsonArray).orEmpty().asSequence() }
            .filterIsInstance<JsonObject>()
            .filter { (it["track_type"] as? JsonPrimitive)?.contentOrNull.equals("AUDIO", true) }
            .mapNotNull { row ->
                val key = (row["file_id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val rate = (row["bitrate"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
                if (file.matches(key) && rate in 1..256000) key to rate else null
            }.maxByOrNull { it.second } ?: return null
        return "$ORIGIN/sneaktables/v2/hls/1/${pick.first}/audio.m3u8"
    }

    fun needsToken(url: HttpUrl, manifest: String) = url.toString() == LICENSE || url.toString() == manifest
}

/** Uses only the signed-in account's OAuth grant. A refusal ends this attempt. */
@Singleton
internal class SpotifyMediaProvider @Inject constructor(private val auth: SpotifyAuth) : NativeGrantProvider {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

    override suspend fun resolve(trackId: String, accountId: String): NativeGrant {
        val session = auth.sessionKey ?: throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.NO_SESSION)
        fun active() = auth.sessionKey == session && auth.profile.value?.id == accountId
        SpotifyAccountCheck.verify(active(), auth.profile.value?.premium)
        val url = SpotifyMedia.metadata(trackId)
        val token = try {
            auth.accessToken()
        } catch (error: SpotifyTokenFailure) {
            throw Rejected(Failure.ACCOUNT, error.status)
        } catch (_: IOException) {
            throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.TOKEN_IO)
        } catch (_: kotlinx.serialization.SerializationException) {
            throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.TOKEN_RESPONSE)
        }
        if (token.isNullOrBlank()) throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.MISSING_TOKEN)
        currentCoroutineContext().ensureActive()
        if (!active()) throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.CHANGED)
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .header("Accept", "application/json").build()
        val manifest = try {
            client.newCall(request).apply { timeout().timeout(3, TimeUnit.SECONDS) }.execute().use { response ->
                if (!response.isSuccessful) throw SpotifyMediaError.rejection(response)
                val source = response.body.source()
                if (source.request(1024L * 1024)) throw Rejected(Failure.MEDIA)
                SpotifyMedia.manifest(source.readUtf8(), trackId) ?: throw Rejected(Failure.MEDIA)
            }
        } catch (e: Rejected) {
            throw e
        } catch (_: java.net.SocketTimeoutException) {
            throw Rejected(Failure.TIMEOUT)
        } catch (_: Exception) {
            throw Rejected(Failure.MEDIA)
        }
        currentCoroutineContext().ensureActive()
        if (!active()) throw Rejected(Failure.ACCOUNT, SpotifyAccountCheck.CHANGED)
        val transport = client.newBuilder().addInterceptor { chain ->
            val req = chain.request()
            if (!active() || !req.url.isHttps) throw IOException("Session unavailable")
            val next = req.newBuilder().removeHeader("Authorization").removeHeader("Cookie")
            if (SpotifyMedia.needsToken(req.url, manifest)) next.header("Authorization", "Bearer $token")
            chain.proceed(next.build())
        }.build()
        return NativeGrant(trackId, accountId, manifest, SpotifyMedia.LICENSE,
            System.currentTimeMillis() + 60_000, hls = true, transport = OkHttpDataSource.Factory(transport))
    }
}
