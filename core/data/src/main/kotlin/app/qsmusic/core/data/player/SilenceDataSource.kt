package app.qsmusic.core.data.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import app.qsmusic.core.model.Source
import kotlin.math.min

@UnstableApi
class SilenceDataSource : BaseDataSource(  false) {
    private var uri: Uri? = null
    private var header = ByteArray(0)
    private var total = 0L
    private var position = 0L
    private var remaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        uri = dataSpec.uri
        val durationMs = dataSpec.uri.getQueryParameter("d")?.toLongOrNull()?.takeIf { it > 0 } ?: 240_000L
        val dataLength = durationMs * RATE / 1000
        header = wavHeader(dataLength)
        total = header.size + dataLength
        position = dataSpec.position.coerceAtMost(total)
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) min(dataSpec.length, total - position) else total - position
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val n = min(length.toLong(), remaining).toInt()
        for (i in 0 until n) {
            val p = position + i
            buffer[offset + i] = if (p < header.size) header[p.toInt()] else SILENCE
        }
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        if (uri != null) { uri = null; transferEnded() }
    }

    private fun wavHeader(dataLength: Long): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt((36 + dataLength).toInt()); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(RATE); b.putInt(RATE); b.putShort(1); b.putShort(8)
        b.put("data".toByteArray()); b.putInt(dataLength.toInt())
        return b.array()
    }

    companion object {
        private const val RATE = 8000

        private const val SILENCE: Byte = 0x80.toByte()
    }
}

@UnstableApi
class SourceSwitchingDataSource(
    private val upstream: DataSource,
    private val youtube: app.qsmusic.core.data.youtube.YouTubeStreams? = null,
) : DataSource {
    private val silence = SilenceDataSource()
    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
        silence.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri

        if (uri.scheme == StreamResolver.SCHEME && uri.host == YOUTUBE_HOST && youtube != null) {
            val id = uri.lastPathSegment
            if (id != null && youtube.mode(id) != false) {
                for (attempt in 0..1) {
                    val url = kotlinx.coroutines.runBlocking { youtube.audioUrl(id) } ?: break
                    try {
                        active = upstream
                        return upstream.open(
                            dataSpec.buildUpon()
                                .setUri(Uri.parse(url))
                                .setHttpRequestHeaders(mapOf("User-Agent" to app.qsmusic.core.data.youtube.YouTubeStreams.UA))
                                .build(),
                        )
                    } catch (e: java.io.IOException) {
                        runCatching { upstream.close() }
                        active = null
                        youtube.invalidate(id)
                        if (attempt == 1) youtube.markWeb(id)
                    }
                }
                youtube.markWeb(id)
            }
            active = silence
            return silence.open(dataSpec)
        }
        val external = uri.host in EXTERNAL_HOSTS
        val source = if (uri.scheme == StreamResolver.SCHEME && external) silence else upstream
        active = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

    override fun close() {
        active?.close(); active = null
    }

    class Factory(
        private val upstream: DataSource.Factory,
        private val youtube: app.qsmusic.core.data.youtube.YouTubeStreams? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = SourceSwitchingDataSource(upstream.createDataSource(), youtube)
    }
}

private val YOUTUBE_HOST = Source.YouTube.name.lowercase()

private val EXTERNAL_HOSTS = setOf(Source.Spotify, Source.AppleMusic, Source.YouTube).map { it.name.lowercase() }.toSet()
