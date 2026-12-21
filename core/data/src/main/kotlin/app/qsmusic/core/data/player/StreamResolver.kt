package app.qsmusic.core.data.player

import app.qsmusic.core.data.log.*
import app.qsmusic.core.model.UiText

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import app.qsmusic.core.data.netease.NeteaseApi
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Media items carry a placeholder URI (`qsmusic://netease/<id>`). The real, short-lived
 * stream URL is fetched only when the player actually starts loading the item.
 */
@UnstableApi
class StreamResolver(
    private val netease: NeteaseApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val bilibili: app.qsmusic.core.data.bilibili.BilibiliApi,
    private val qishui: app.qsmusic.core.data.qishui.QishuiApi,
    private val settings: app.qsmusic.core.data.settings.SettingsRepository,
) : ResolvingDataSource.Resolver {

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (uri.scheme != SCHEME) return dataSpec
        val id = uri.lastPathSegment ?: throw IOException(UiText.InvalidSongUrl())
        if (uri.host == Source.Local.name.lowercase()) {
            val contentUri = app.qsmusic.core.data.local.LocalMusicRepository.contentUri(id)
                ?: throw IOException(UiText.InvalidSongUrl())
            return dataSpec.withUri(contentUri)
        }
        val quality = uri.getQueryParameter("q")?.let { runCatching { app.qsmusic.core.model.AudioQuality.valueOf(it) }.getOrNull() }
            ?: runBlocking { settings.currentQuality() }
        val trace = PlaybackTrace(when (uri.host) {
            "netease" -> Engine.NeteaseApi
            "kugou" -> Engine.KugouApi
            else -> Engine.Resolver
        })
        trace.mark(Step.RESOLVE, ResultCode.BEGIN)
        val url = try {
            when (uri.host) {
                Source.Netease.name.lowercase() -> runBlocking {
                    netease.songUrl(id, quality.neteaseLevel)
                } ?: throw EmptyStream("NetEase: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Kugou.name.lowercase() -> runBlocking {
                    kugou.songUrl(id, quality, playback = uri.getQueryParameter("playback") == "1")
                } ?: throw EmptyStream("KuGou: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.QQ.name.lowercase() -> runBlocking {
                    qq.songUrl(id, quality)
                } ?: throw EmptyStream("QQ Music: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Bilibili.name.lowercase() -> runBlocking {
                    bilibili.songUrl(id, quality)
                } ?: throw IOException("Bilibili: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Qishui.name.lowercase() -> runBlocking {
                    qishui.songUrl(id, quality)
                } ?: throw IOException("Qishui: " + UiText.NoStreamAvailableCheckYourSignIn())
                else -> throw IOException(UiText.PlaybackUnavailableFromThisSource())
            }
        } catch (e: Throwable) {
            val status = when (e) {
                is StreamStatus -> e.status
                is app.qsmusic.core.data.netease.NeteaseException -> e.code
                else -> null
            }
            when {
                e is EmptyStream -> trace.mark(Step.RESOLVE, ResultCode.UNAVAILABLE, quality.ordinal)
                status != null && status in 400..599 -> trace.mark(Step.RESOLVE, httpResult(status), status)
                else -> trace.mark(Step.RESOLVE, failureKind(e))
            }
            throw e
        }
        trace.mark(Step.RESOLVE)
        val builder = dataSpec.buildUpon().setUri(Uri.parse(url))
        if (uri.host == Source.Bilibili.name.lowercase()) {
            builder.setHttpRequestHeaders(
                mapOf(
                    "Referer" to app.qsmusic.core.data.bilibili.BilibiliApi.REFERER,
                    "User-Agent" to app.qsmusic.core.data.bilibili.BilibiliApi.UA,
                ),
            )
        }
        return builder.build()
    }

    companion object {
        const val SCHEME = "qsmusic"

        fun uriFor(track: Track): Uri {
            app.qsmusic.core.data.lx.LxSources.remember(track)
            return when (track.source) {
            Source.Spotify, Source.AppleMusic, Source.YouTube -> Uri.parse("$SCHEME://${track.source.name.lowercase()}/${track.id}?d=${track.durationMs}")
            else -> Uri.Builder().scheme(SCHEME).authority(track.source.name.lowercase()).appendPath(track.id).apply { track.lxId?.let { appendQueryParameter("lx", it) } }.build()
            }
        }
    }
}
