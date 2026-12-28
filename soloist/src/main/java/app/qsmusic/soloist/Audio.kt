package app.qsmusic.soloist

import android.media.*
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import app.qsmusic.core.data.player.AudioEffectsEngine
import app.qsmusic.core.data.player.AudioLevelMeter
import app.qsmusic.core.data.player.AudioOutputTiming
import app.qsmusic.core.data.vocal.VocalAudioEngine
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(UnstableApi::class)
internal class Audio {
    private val vocal = VocalAudioEngine.PcmProcessor(useAiStore = false)
    private val vocalAi = VocalAudioEngine.createExternalSession()
    private val effects = AudioEffectsEngine.PcmProcessor()
    private val bufferClock = BufferClock()
    private var processedGeneration = -1L

    @Synchronized private fun audioTrackDelayMs(): Long {
        val out = track ?: return 0
        return bufferClock.delayMs(out.playbackHeadPosition, format?.rate ?: return 0)
    }

    @Synchronized fun delayMs(): Long = audioTrackDelayMs() + vocalAi.bufferedDelayMs()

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
    @Volatile private var paused = false
    @Volatile var lastWrite = 0L

    @Volatile private var drainRunning = false
    private var drainThread: Thread? = null

    @Synchronized fun silence() {
        allowed = false
        paused = false
        generation++
        bufferClock.reset()
        lastWrite = 0L
        vocalAi.flush(holdForVocals = true)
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
        if (!allowed || paused || generation != token) return false
        if (out.playState != AudioTrack.PLAYSTATE_PLAYING) out.play()
        return true
    }

    @Synchronized private fun written(count: Int, token: Long, direct: Boolean = false): Boolean {
        if (!Frames.writeCompleted(count, allowed && generation == token)) return false
        if (direct) vocalAi.noteDirectOutput()
        bufferClock.write(count / checkNotNull(format).frameBytes)
        lastWrite = android.os.SystemClock.elapsedRealtime()
        return true
    }

    @Synchronized private fun ensureDrainThread(active: () -> Boolean) {
        if (drainThread?.isAlive == true) return
        drainRunning = true
        drainThread = Thread({
            var drainEffectsGen = -1L
            var pendingChunk: ByteBuffer? = null
            var pendingGen = -1L
            while (drainRunning && active()) {
                val token = generation
                if (pendingGen != token) {
                    pendingChunk = null
                    pendingGen = token
                }
                val out = track
                val pcm = format
                if (!allowed || paused || out == null || pcm == null || !vocalAi.isAiEngaged()) {
                    try { Thread.sleep(10) } catch (_: InterruptedException) {}
                    continue
                }
                val chunk = pendingChunk ?: vocalAi.pollOutput()?.also { c ->
                    if (drainEffectsGen != token) {
                        effects.flush()
                        drainEffectsGen = token
                    }
                    val floating = pcm.bits == 32
                    effects.inPlace(c, floating)
                    pendingChunk = c
                }
                if (chunk == null) {
                    try { Thread.sleep(8) } catch (_: InterruptedException) {}
                    continue
                }
                if (!begin(out, token)) {
                    try { Thread.sleep(10) } catch (_: InterruptedException) {}
                    continue
                }
                val floating = pcm.bits == 32
                if (AudioLevelMeter.sampling) AudioLevelMeter.feedExternalPcm(chunk, floating, audioTrackDelayMs())
                while (drainRunning && active() && allowed && !paused && token == generation && chunk.hasRemaining()) {
                    val count = out.write(chunk, chunk.remaining(), AudioTrack.WRITE_BLOCKING)
                    if (!written(count, token)) break
                }
                if (!chunk.hasRemaining()) {
                    pendingChunk = null
                    if (token == generation) vocalAi.commitOutput()
                }
            }
        }, "SoloistVocalOut").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized private fun stopDrainThread() {
        drainRunning = false
        drainThread?.interrupt()
        drainThread = null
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
                        vocal.configure(pcm.rate, pcm.channels)
                        vocal.flush()
                        vocalAi.configure(pcm.rate, pcm.channels, pcm.bits == 32)
                        effects.configure(pcm.rate, pcm.channels)
                        effects.flush()
                        processedGeneration = token
                        paused = false
                        val rate = pcm.rate
                        val channels = if (pcm.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                        val encoding = if (pcm.bits == 32) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
                        val audioFormat = AudioFormat.Builder().setSampleRate(rate).setChannelMask(channels).setEncoding(encoding).build()
                        val minBuf = AudioTrack.getMinBufferSize(rate, channels, encoding).coerceAtLeast(16384)
                        val targetBuf = maxOf(minBuf * 3, rate * pcm.frameBytes / 5)
                        val next = AudioTrack.Builder().setAudioFormat(audioFormat)
                            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setBufferSizeInBytes(targetBuf)
                            .build()
                        replace(next, pcm)
                    }
                    'A' -> {
                        if (!allowed) continue
                        val out = checkNotNull(track)
                        val pcm = checkNotNull(format)
                        require(size % pcm.frameBytes == 0)
                        fmt.limit(size)

                        if (vocalAi.isAiEngaged()) {
                            paused = false
                            ensureDrainThread(active)
                            while (active() && allowed && token == generation && fmt.hasRemaining()) {
                                if (vocalAi.offer(fmt)) break
                                try { Thread.sleep(6) } catch (_: InterruptedException) { break }
                            }
                            continue
                        }

                        if (!begin(out, token)) continue
                        if (processedGeneration != token) {
                            vocal.flush()
                            effects.flush()
                            processedGeneration = token
                        }
                        val floating = pcm.bits == 32
                        vocal.inPlace(fmt, floating)
                        effects.inPlace(fmt, floating)
                        if (AudioLevelMeter.sampling) AudioLevelMeter.feedExternalPcm(fmt, floating, audioTrackDelayMs())
                        while (active() && allowed && token == generation && fmt.hasRemaining()) {
                            val count = out.write(fmt, fmt.remaining(), AudioTrack.WRITE_BLOCKING)
                            if (!written(count, token, direct = true)) break
                        }
                    }
                    'F' -> synchronized(this) {
                        generation++
                        paused = false
                        vocalAi.flush(holdForVocals = true)
                        track?.let {
                            lastWrite = 0L
                            it.pause()
                            it.flush()
                            bufferClock.reset()
                            vocal.flush()
                            effects.flush()
                            AudioLevelMeter.resetExternal(release = false)
                        }
                    }
                    'P' -> {
                        paused = true
                        AudioLevelMeter.resetExternal(release = false)
                        track?.pause()
                    }
                    'R' -> {
                        paused = false
                        track?.let { begin(it, generation) }
                    }
                }
            }
        } finally {
            stopDrainThread()
            vocalAi.release()
            replace(null, null)
        }
    }
}
