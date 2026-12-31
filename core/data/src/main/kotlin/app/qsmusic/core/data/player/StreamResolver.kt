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

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec =
        resolveAudio(dataSpec, null).spec

    internal class Resolved(val spec: DataSpec, val encoding: AudioEncoding = AudioEncoding(null))

    internal fun resolveAudio(dataSpec: DataSpec, budget: Int?): Resolved {
        val uri = dataSpec.uri
        if (uri.scheme != SCHEME) return Resolved(dataSpec)
        val id = uri.lastPathSegment ?: throw EmptyStream(UiText.InvalidSongUrl())
        if (uri.host == Source.Local.name.lowercase()) {
            val contentUri = app.qsmusic.core.data.local.LocalMusicRepository.contentUri(id)
                ?: throw EmptyStream(UiText.InvalidSongUrl())
            return Resolved(dataSpec.withUri(contentUri))
        }
        val quality = uri.getQueryParameter("q")?.let { runCatching { app.qsmusic.core.model.AudioQuality.valueOf(it) }.getOrNull() }
            ?: runBlocking { settings.currentQuality() }
        val trace = PlaybackTrace(when (uri.host) {
            "netease" -> Engine.NeteaseApi
            "kugou" -> Engine.KugouApi
            "qishui" -> Engine.QishuiApi
            else -> Engine.Resolver
        })
        trace.mark(Step.RESOLVE, ResultCode.BEGIN)
        val stream = try {
            when (uri.host) {
                Source.Netease.name.lowercase() -> runBlocking {
                    netease.songVariant(id, quality.neteaseLevel)
                } ?: throw EmptyStream("NetEase: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Kugou.name.lowercase() -> runBlocking {
                    kugou.songVariant(id, quality, playback = uri.getQueryParameter("playback") == "1")
                } ?: throw EmptyStream("KuGou: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.QQ.name.lowercase() -> runBlocking {
                    qq.songVariant(id, quality)
                } ?: throw EmptyStream("QQ Music: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Bilibili.name.lowercase() -> runBlocking {
                    bilibili.songVariant(id, quality, budget)
                } ?: throw EmptyStream("Bilibili: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Qishui.name.lowercase() -> runBlocking {
                    qishui.playbackVariant(id, quality, trace, budget)
                } ?: throw EmptyStream("Qishui: " + UiText.NoStreamAvailableCheckYourSignIn())
                else -> throw EmptyStream(UiText.PlaybackUnavailableFromThisSource())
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
        val url = stream.url
        if (url.isBlank()) {
            trace.mark(Step.RESOLVE, ResultCode.UNAVAILABLE)
            throw EmptyStream(UiText.NoStreamAvailableCheckYourSignIn())
        }
        trace.mark(Step.RESOLVE)
        val parsedUri = Uri.parse(url)
        val headers = if (uri.host == Source.Bilibili.name.lowercase()) {
            mapOf(
                "Referer" to app.qsmusic.core.data.bilibili.BilibiliApi.REFERER,
                "User-Agent" to app.qsmusic.core.data.bilibili.BilibiliApi.UA,
            )
        } else emptyMap()
        val sourceEnum = Source.entries.firstOrNull { it.name.equals(uri.host, ignoreCase = true) }
        if (sourceEnum != null && uri.getQueryParameter("alignment") != "1") {
            app.qsmusic.core.data.vocal.VocalSourceRegistry.record("${sourceEnum.name}:$id", parsedUri, headers)
        }
        val builder = dataSpec.buildUpon().setUri(parsedUri)
        if (headers.isNotEmpty()) builder.setHttpRequestHeaders(headers)
        return Resolved(builder.build(), stream.encoding)
    }

    companion object {
        const val SCHEME = "qsmusic"

        fun uriFor(track: Track): Uri {
            app.qsmusic.core.data.lx.LxSources.remember(track)
            val duration = when (track.source) {
                Source.Spotify, Source.AppleMusic, Source.YouTube -> track.durationMs
                else -> null
            }
            // Bilibili multipart IDs contain '#'. Treat the complete ID as a single path segment.
            val provider = track.source.name.lowercase()
            if (track.id.isBlank()) return Uri.Builder().scheme(SCHEME).authority(provider).build()
            val uri = Uri.Builder().scheme(SCHEME).authority(provider).appendPath(track.id)
                .apply { duration?.let { appendQueryParameter("d", it.toString()) } }.build()
            return track.lxId?.let { uri.buildUpon().appendQueryParameter("lx", it).build() } ?: uri
        }
    }
}
