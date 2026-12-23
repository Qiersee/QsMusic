package app.qsmusic.soloist

import android.media.*
import app.qsmusic.core.data.player.AudioEffectsEngine
import app.qsmusic.core.data.player.AudioLevelMeter
import app.qsmusic.core.data.player.AudioOutputTiming
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class Audio {
    private val effects = AudioEffectsEngine.PcmProcessor()
    private val bufferClock = BufferClock()
    private var processedGeneration = -1L
    @Synchronized fun delayMs(): Long {
        val out = track ?: return 0
        return bufferClock.delayMs(out.playbackHeadPosition, format?.rate ?: return 0)
    }
    @Volatile private var track: AudioTrack? = null
    @Volatile var gain = 1f
        set(value) {
            field = value
            runCatching { track?.setVolume(value) }
        }
    @Volatile var format: PcmFormat? = null
        private set
    @Volatile private var generation = 0L
    @Volatile var allowed = false
    @Volatile var lastWrite = 0L
    @Synchronized fun silence() {
        allowed = false
        generation++
        bufferClock.reset()
        lastWrite = 0L
        AudioLevelMeter.resetExternal(release = true)
        track?.let { out -> out.pause(); out.flush() }
    }

    @Synchronized private fun replace(next: AudioTrack?, pcm: PcmFormat?) {
        track?.release()
        bufferClock.reset()
        track = next
        format = pcm
        lastWrite = 0L
        AudioLevelMeter.resetExternal(release = next == null)
        next?.setVolume(gain)
        if (next != null) AudioOutputTiming.observe(next, prioritize = true)
    }

    @Synchronized private fun begin(out: AudioTrack, token: Long): Boolean {
        if (!allowed || generation != token) return false
        if (out.playState != AudioTrack.PLAYSTATE_PLAYING) out.play()
        return true
    }

    @Synchronized private fun written(count: Int, token: Long): Boolean {
        if (!Frames.writeCompleted(count, allowed && generation == token)) return false
        bufferClock.write(count / checkNotNull(format).frameBytes)
        lastWrite = android.os.SystemClock.elapsedRealtime()
        return true
    }

    fun read(input: DataInputStream, active: () -> Boolean) {
        val header = ByteArray(12)
        var body = ByteArray(32768)
        var fmt = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
        try {
            while (active()) {
                input.readFully(header)
                val token = generation
                val size = Frames.length(header, 1024 * 1024)
                if (size > body.size) {
                    body = ByteArray(Integer.highestOneBit(size - 1) * 2)
                    fmt = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                }
                fmt.clear()
                input.readFully(body, 0, size)
                when (header[4].toInt().toChar()) {
                    'H' -> {
                        val pcm = Frames.format(fmt, size)
                        if (pcm == format && track != null) continue
                        effects.configure(pcm.rate, pcm.channels)
                        effects.flush()
                        processedGeneration = token
                        val rate = pcm.rate
                        val channels = if (pcm.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                        val encoding = if (pcm.bits == 32) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
                        val format = AudioFormat.Builder().setSampleRate(rate).setChannelMask(channels).setEncoding(encoding).build()
                        val minBuf = AudioTrack.getMinBufferSize(rate, channels, encoding).coerceAtLeast(16384)
                        val targetBuf = maxOf(minBuf * 3, rate * pcm.frameBytes / 5)
                        val next = AudioTrack.Builder().setAudioFormat(format)
                            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setBufferSizeInBytes(targetBuf)
                            .build()
                        replace(next, pcm)
                    }
                    'A' -> {
                        if (!allowed) continue
                        val out = checkNotNull(track)
                        if (!begin(out, token)) continue
                        require(size % checkNotNull(format).frameBytes == 0)
                        if (processedGeneration != token) {
                            effects.flush()
                            processedGeneration = token
                        }
                        fmt.limit(size)
                        val floating = format?.bits == 32
                        effects.inPlace(fmt, floating)
                        AudioLevelMeter.feedExternalPcm(fmt, floating, delayMs())
                        while (active() && allowed && token == generation && fmt.hasRemaining()) {
                            val count = out.write(fmt, fmt.remaining(), AudioTrack.WRITE_BLOCKING)
                            if (!written(count, token)) break
                        }
                    }
                    'F' -> synchronized(this) { track?.let { lastWrite = 0L; it.pause(); it.flush(); bufferClock.reset(); effects.flush(); AudioLevelMeter.resetExternal(release = false) } }
                    'P' -> {
                        AudioLevelMeter.resetExternal(release = false)
                        track?.pause()
                    }
                    'R' -> track?.let { begin(it, token) }
                }
            }
        } finally { replace(null, null) }
    }
}
