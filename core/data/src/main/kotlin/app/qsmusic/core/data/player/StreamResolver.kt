package app.qsmusic.core.data.player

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

@UnstableApi
class StreamResolver(
    private val netease: NeteaseApi,
    private val kugou: app.qsmusic.core.data.kugou.KugouApi,
    private val qq: app.qsmusic.core.data.qq.QqMusicApi,
    private val settings: app.qsmusic.core.data.settings.SettingsRepository,
) : ResolvingDataSource.Resolver {

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (uri.scheme != SCHEME) return dataSpec
        val id = uri.lastPathSegment ?: throw IOException(UiText.InvalidSongUrl())
        val quality = uri.getQueryParameter("q")?.let { runCatching { app.qsmusic.core.model.AudioQuality.valueOf(it) }.getOrNull() }
            ?: runBlocking { settings.currentQuality() }
        val url = try {
            when (uri.host) {
                Source.Netease.name.lowercase() -> runBlocking {
                    netease.songUrl(id, quality.neteaseLevel)
                } ?: throw IOException("NetEase: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.Kugou.name.lowercase() -> runBlocking {
                    kugou.songUrl(id, quality)
                } ?: throw IOException("KuGou: " + UiText.NoStreamAvailableCheckYourSignIn())
                Source.QQ.name.lowercase() -> runBlocking {
                    qq.songUrl(id, quality)
                } ?: throw IOException("QQ Music: " + UiText.NoStreamAvailableCheckYourSignIn())
                else -> throw IOException(UiText.PlaybackUnavailableFromThisSource())
            }
        } catch (e: Throwable) {
            app.qsmusic.core.data.log.AppLogger.e("StreamResolver", "Failed to resolve ${uri.host}/$id quality=$quality", e)
            throw e
        }
        val scheme = runCatching { Uri.parse(url).scheme }.getOrNull()
        val host = runCatching { Uri.parse(url).host }.getOrNull()
        app.qsmusic.core.data.log.AppLogger.i("StreamResolver", "Resolved ${uri.host}/$id quality=$quality -> $scheme://$host")
        return dataSpec.withUri(Uri.parse(url))
    }

    companion object {
        const val SCHEME = "qsmusic"

        fun uriFor(track: Track): Uri = when (track.source) {

            Source.Spotify, Source.AppleMusic, Source.YouTube -> Uri.parse("$SCHEME://${track.source.name.lowercase()}/${track.id}?d=${track.durationMs}")
            else -> Uri.parse("$SCHEME://${track.source.name.lowercase()}/${track.id}")
        }
    }
}
