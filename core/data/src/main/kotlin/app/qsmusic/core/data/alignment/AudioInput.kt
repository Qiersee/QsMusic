package app.qsmusic.core.data.alignment

import android.content.Context
import android.media.*
import app.qsmusic.core.data.local.LocalMusicRepository
import app.qsmusic.core.data.offline.OfflineCache
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder

internal class MissingAudio : Exception()

internal suspend fun decodeAudio(context: Context, cache: OfflineCache, track: Track, reference: android.net.Uri? = null): FloatArray {
    val extractor = MediaExtractor()
    val leased = reference == null && track.source != Source.Local
    if (leased) cache.retain(track.key)
    try {
        if (reference != null) {
            require(reference.scheme == "content")
            extractor.setDataSource(context, reference, null)
        } else if (track.source == Source.Local) {
            val uri = LocalMusicRepository.contentUri(track.id) ?: throw MissingAudio()
            extractor.setDataSource(context, uri, null)
        } else extractor.setDataSource(cache.alignmentInput(track) ?: throw MissingAudio())
        val index = (0 until extractor.trackCount).first {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
        extractor.selectTrack(index)
        val input = extractor.getTrackFormat(index)
        val decoder = MediaCodec.createDecoderByType(requireNotNull(input.getString(MediaFormat.KEY_MIME)))
        try {
            decoder.configure(input, null, null, 0)
            decoder.start()
            var rate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floating = false
            val info = MediaCodec.BufferInfo()
            var sent = false
            var phase = 0
            var sum = 0f
            var frames = 0
            var count = 0
            val limit = 16000 * 60 * 12
            var samples = FloatArray((track.durationMs.coerceIn(30000, 720000) * 16).toInt())
            var stalled = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                check(stalled++ < 500)
                if (!sent) {
                    val i = decoder.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(requireNotNull(decoder.getInputBuffer(i)), 0)
                        if (n < 0) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sent = true
                        } else {
                            decoder.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val out = decoder.dequeueOutputBuffer(info, 5000)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val format = decoder.outputFormat
                    channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    val encoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    floating = encoding == AudioFormat.ENCODING_PCM_FLOAT
                    check(floating || encoding == AudioFormat.ENCODING_PCM_16BIT)
                    check(channels in 1..16 && rate in 8000..384000)
                } else if (out >= 0) {
                    stalled = 0
                    if (info.size > 0) {
                        val pcm = requireNotNull(decoder.getOutputBuffer(out)).order(ByteOrder.nativeOrder())
                        val stride = channels * if (floating) 4 else 2
                        while (pcm.remaining() >= stride) {
                            var mono = 0f
                            repeat(channels) { mono += if (floating) pcm.float else pcm.short / 32768f }
                            mono /= channels
                            sum += mono
                            frames++
                            phase += 16000
                            while (phase >= rate) {
                                check(count < limit)
                                if (count == samples.size) samples = samples.copyOf(minOf(limit, count + 960000))
                                samples[count++] = if (frames > 0) sum / frames else mono
                                sum = 0f
                                frames = 0
                                phase -= rate
                            }
                        }
                    }
                    decoder.releaseOutputBuffer(out, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            check(count > 3200)
            return if (count == samples.size) samples else samples.copyOf(count)
        } finally { decoder.release() }
    } finally {
        try { extractor.release() } finally { if (leased) cache.release(track.key) }
    }
}
