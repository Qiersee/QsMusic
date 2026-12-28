package app.qsmusic.core.data.vocal

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

internal const val MODEL_CHANNELS = 2
internal const val VOCAL_LEVEL_MIN = 0f
internal const val VOCAL_LEVEL_MAX = 1.5f
internal const val VOCAL_LEVEL_UNITY = 1f

private const val PCM_16_SCALE = 32768f
private const val PCM_24_SCALE = 8388608f
private const val PCM_32_SCALE = 2147483648f
private const val PCM_24_MAX = 8388607
private const val PCM_24_MIN = -8388608
private const val SOFT_CLIP_KNEE = 0.9f

/** 44.1 / 48 kHz run natively (ratio = 1); Hi-Res 88.2..192 kHz decimate by integer ratio 2 or 4. */
private val SampleRateRatios = mapOf(
    44_100 to 1,
    48_000 to 1,
    88_200 to 2,
    96_000 to 2,
    176_400 to 4,
    192_000 to 4,
)

private val SupportedEncodings = setOf(
    C.ENCODING_PCM_16BIT,
    C.ENCODING_PCM_24BIT,
    C.ENCODING_PCM_32BIT,
    C.ENCODING_PCM_FLOAT,
)

@UnstableApi
internal data class VocalPcmFormat(
    val sampleRate: Int,
    val channelCount: Int,
    val encoding: Int,
    val frameBytes: Int,
) {
    val sampleBytes: Int get() = frameBytes / channelCount
    val modelRatio: Int get() = SampleRateRatios.getValue(sampleRate)
    val modelSampleRate: Int get() = sampleRate / modelRatio

    companion object {
        fun from(format: Format): VocalPcmFormat? {
            if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return null
            return of(format.sampleRate, format.channelCount, format.pcmEncoding)
        }

        fun of(sampleRate: Int, channelCount: Int, encoding: Int): VocalPcmFormat? {
            if (encoding !in SupportedEncodings || sampleRate !in SampleRateRatios) return null
            if (channelCount !in 1..MODEL_CHANNELS) return null
            return VocalPcmFormat(sampleRate, channelCount, encoding, Util.getPcmFrameSize(encoding, channelCount))
        }
    }
}

/** Independent Vocal & Accompaniment gains (1.0 = original loudness, up to 1.5 = +3.5 dB). */
internal data class MixGains(val vocal: Float, val accompaniment: Float) {
    val isUnity: Boolean get() = abs(vocal - 1f) < 1e-4f && abs(accompaniment - 1f) < 1e-4f
    val isUniform: Boolean get() = abs(vocal - accompaniment) < 1e-4f

    fun withoutVocals(): MixGains = if (isUniform) this else maxOf(vocal, accompaniment).let { MixGains(it, it) }

    fun approach(goal: MixGains, maxDelta: Float): MixGains = MixGains(
        vocal = vocal + (goal.vocal - vocal).coerceIn(-maxDelta, maxDelta),
        accompaniment = accompaniment + (goal.accompaniment - accompaniment).coerceIn(-maxDelta, maxDelta),
    )

    companion object {
        val Unity = MixGains(1f, 1f)
    }
}

/** Transparent soft clipper above 0.9 so boosting vocals/accompaniment up to 150% never hard-clips. */
internal fun softClip(value: Float): Float {
    if (!value.isFinite()) return 0f
    val mag = abs(value)
    if (mag <= SOFT_CLIP_KNEE) return value
    val over = (mag - SOFT_CLIP_KNEE) / (1f - SOFT_CLIP_KNEE)
    if (!over.isFinite()) return if (value < 0f) -1f else 1f
    val shaped = SOFT_CLIP_KNEE + (1f - SOFT_CLIP_KNEE) * (over / (1f + over))
    return if (value < 0f) -shaped else shaped
}

@UnstableApi
internal class VocalPcmCodec(private val format: VocalPcmFormat) {
    val frameBytes get() = format.frameBytes
    private val channels = format.channelCount
    private val sampleBytes = format.sampleBytes

    fun scale(source: ByteBuffer, sourceIndex: Int, frames: Int, from: Float, to: Float, target: ByteBuffer) {
        val step = (to - from) / frames
        var index = sourceIndex
        var writeIndex = target.position()
        for (frame in 1..frames) {
            val gain = from + step * frame
            repeat(channels) {
                val value = readSample(source, index) * gain
                writeSample(target, writeIndex, if (gain > 1f) softClip(value) else value)
                index += sampleBytes
                writeIndex += sampleBytes
            }
        }
        target.position(writeIndex)
    }

    fun decodeStereo(source: ByteBuffer, sourceIndex: Int, frames: Int, target: FloatArray, targetOffset: Int) {
        var index = sourceIndex
        var out = targetOffset
        repeat(frames) {
            val left = readSample(source, index)
            val right = if (channels == 1) left else readSample(source, index + sampleBytes)
            target[out] = left
            target[out + 1] = right
            index += format.frameBytes
            out += MODEL_CHANNELS
        }
    }

    /**
     * Exact NeriPlayer mixing equation:
     * `output = accompaniment * original + (vocal - accompaniment) * estimatedVocal`
     */
    fun mix(
        source: ByteBuffer,
        sourceIndex: Int,
        vocals: FloatArray,
        vocalsOffset: Int,
        frames: Int,
        from: MixGains,
        to: MixGains,
        target: ByteBuffer,
        effects: app.qsmusic.core.data.player.StemScenes? = null,
    ) {
        val vocalStep = (to.vocal - from.vocal) / frames
        val accStep = (to.accompaniment - from.accompaniment) / frames
        var index = sourceIndex
        var vocalIndex = vocalsOffset
        var writeIndex = target.position()
        for (frame in 0 until frames) {
            val acc = from.accompaniment + accStep * (frame + 1)
            val diff = from.vocal + vocalStep * (frame + 1) - acc
            if (effects != null) {
                for (ch in 0 until channels) {
                    val v = if (channels == 1) 0.5f * (vocals[vocalIndex] + vocals[vocalIndex + 1])
                        else vocals[vocalIndex + ch]
                    val value = effects.mix(ch, readSample(source, index + ch * sampleBytes), v, acc + diff, acc)
                    writeSample(target, writeIndex + ch * sampleBytes, softClip(value))
                }
            } else if (channels == 1) {
                val v = 0.5f * (vocals[vocalIndex] + vocals[vocalIndex + 1])
                writeSample(target, writeIndex, softClip(acc * readSample(source, index) + diff * v))
            } else {
                val l = acc * readSample(source, index) + diff * vocals[vocalIndex]
                val r = acc * readSample(source, index + sampleBytes) + diff * vocals[vocalIndex + 1]
                writeSample(target, writeIndex, softClip(l))
                writeSample(target, writeIndex + sampleBytes, softClip(r))
            }
            index += format.frameBytes
            writeIndex += format.frameBytes
            vocalIndex += MODEL_CHANNELS
        }
        target.position(writeIndex)
    }

    private fun readSample(source: ByteBuffer, index: Int): Float = when (format.encoding) {
        C.ENCODING_PCM_16BIT -> source.getShort(index) / PCM_16_SCALE
        C.ENCODING_PCM_24BIT -> readInt24(source, index) / PCM_24_SCALE
        C.ENCODING_PCM_32BIT -> source.getInt(index) / PCM_32_SCALE
        else -> source.getFloat(index).takeIf { it.isFinite() } ?: 0f
    }

    private fun writeSample(target: ByteBuffer, index: Int, value: Float) {
        when (format.encoding) {
            C.ENCODING_PCM_16BIT ->
                target.putShort(index, (value * PCM_16_SCALE).roundToInt().coerceIn(-32768, 32767).toShort())
            C.ENCODING_PCM_24BIT ->
                writeInt24(target, index, (value * PCM_24_SCALE).roundToInt().coerceIn(PCM_24_MIN, PCM_24_MAX))
            C.ENCODING_PCM_32BIT -> target.putInt(
                index,
                (value.toDouble() * PCM_32_SCALE).roundToLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt(),
            )
            else -> target.putFloat(index, value)
        }
    }

    private fun readInt24(source: ByteBuffer, index: Int): Int {
        val low = source.get(index).toInt() and 0xFF
        val mid = source.get(index + 1).toInt() and 0xFF
        val high = source.get(index + 2).toInt()
        return (high shl 16) or (mid shl 8) or low
    }

    private fun writeInt24(target: ByteBuffer, index: Int, value: Int) {
        target.put(index, value.toByte())
        target.put(index + 1, (value shr 8).toByte())
        target.put(index + 2, (value shr 16).toByte())
    }
}

/** Contiguous sliding byte buffer (zero wraparound handling needed by readers). */
internal class SlidingBytes(capacity: Int) {
    private var array = ByteArray(capacity)
    private var head = 0
    var view: ByteBuffer = ByteBuffer.wrap(array).order(ByteOrder.LITTLE_ENDIAN)
        private set
    var size = 0
        private set
    val free: Int get() = array.size - size

    fun offsetOf(position: Int): Int = head + position

    fun append(source: ByteBuffer, count: Int) {
        require(count <= free) { "SlidingBytes overflow" }
        if (head + size + count > array.size) {
            System.arraycopy(array, head, array, 0, size)
            head = 0
        }
        source.get(array, head + size, count)
        size += count
    }

    fun drop(count: Int) {
        require(count in 0..size)
        head += count
        size -= count
        if (size == 0) head = 0
    }

    fun copyTo(position: Int, target: ByteArray, targetOffset: Int, count: Int) {
        System.arraycopy(array, head + position, target, targetOffset, count)
    }

    fun copyTo(position: Int, target: ByteBuffer, count: Int) {
        target.put(array, head + position, count)
    }

    fun resize(capacity: Int) {
        val next = maxOf(capacity, size)
        if (next == array.size) return
        array = array.copyInto(ByteArray(next), 0, head, head + size)
        head = 0
        view = ByteBuffer.wrap(array).order(ByteOrder.LITTLE_ENDIAN)
    }

    fun clear() {
        head = 0
        size = 0
    }
}

internal class SlidingFloats(capacity: Int) {
    var array = FloatArray(capacity)
        private set
    private var head = 0
    var size = 0
        private set
    val free: Int get() = array.size - size

    fun offsetOf(position: Int): Int = head + position

    fun append(source: FloatArray, sourceOffset: Int, count: Int) {
        if (count > free) resize(maxOf(array.size * 2, size + count))
        if (head + size + count > array.size) {
            System.arraycopy(array, head, array, 0, size)
            head = 0
        }
        System.arraycopy(source, sourceOffset, array, head + size, count)
        size += count
    }

    fun drop(count: Int) {
        require(count in 0..size)
        head += count
        size -= count
        if (size == 0) head = 0
    }

    fun dropLast(count: Int) {
        require(count in 0..size)
        size -= count
        if (size == 0) head = 0
    }

    fun resize(capacity: Int) {
        val next = maxOf(capacity, size)
        if (next == array.size) return
        array = array.copyInto(FloatArray(next), 0, head, head + size)
        head = 0
    }

    fun clear() {
        head = 0
        size = 0
    }
}

/**
 * Windowed-sinc FIR kernel for integer 2x / 4x Hi-Res decimation & upsampling (`88.2..192 kHz`).
 * For 44.1 / 48 kHz (`ratio = 1`), never instantiated or used.
 */
internal class IntegerResampler(val ratio: Int) {
    private val halfTaps = 8 * ratio
    private val kernel = FloatArray(2 * halfTaps + 1)
    // Worker-owned scratch. Include the entire filter neighborhood on both sides of a block.
    private val blockFrames = 4096 / ratio
    private val raw = FloatArray((4096 + 2 * halfTaps) * MODEL_CHANNELS)

    init {
        val cutoff = 0.45 / ratio
        var sum = 0.0
        for (i in kernel.indices) {
            val x = i - halfTaps
            val sinc = if (x == 0) 2.0 * cutoff else sin(2.0 * PI * cutoff * x) / (PI * x)
            val win = 0.54 - 0.46 * cos(2.0 * PI * i / (kernel.size - 1))
            val v = sinc * win
            kernel[i] = v.toFloat()
            sum += v
        }
        for (i in kernel.indices) kernel[i] = (kernel[i] / sum).toFloat()
    }

    @UnstableApi
    fun decimate(codec: VocalPcmCodec, source: ByteBuffer, sourceFrames: Int, target: FloatArray, outFrames: Int) {
        var first = 0
        while (first < outFrames) {
            val end = minOf(first + blockFrames, outFrames)
            val from = maxOf(0, first * ratio - halfTaps)
            val until = minOf(sourceFrames, end * ratio + halfTaps)
            codec.decodeStereo(source, from * codec.frameBytes, until - from, raw, 0)
            val last = until - from - 1
            for (o in first until end) {
                val start = o * ratio - halfTaps - from
                var accL = 0f
                var accR = 0f
                for (k in kernel.indices) {
                    val srcIdx = (start + k).coerceIn(0, last) * MODEL_CHANNELS
                    val w = kernel[k]
                    accL += raw[srcIdx] * w
                    accR += raw[srcIdx + 1] * w
                }
                target[o * 2] = accL
                target[o * 2 + 1] = accR
            }
            first = end
        }
    }
}

/**
 * Stores separated stereo vocals at `modelSampleRate` and serves them at native `sampleRate`
 * (zero-copy direct read for 44.1/48 kHz `ratio = 1`, smooth interpolation for 88.2..192 kHz).
 */
internal class VocalTrack(private val ratio: Int, capacitySourceFrames: Int) {
    private val store = SlidingFloats((capacitySourceFrames / ratio + 2048) * MODEL_CHANNELS)
    private var startModelFrame = 0L
    private var upsampleBuf = FloatArray(0)

    var readOffset: Int = 0
        private set

    val end: Long get() = startModelFrame + store.size / MODEL_CHANNELS

    fun reset(originModelFrame: Long) {
        store.clear()
        startModelFrame = originModelFrame
    }

    fun resize(capacitySourceFrames: Int) {
        store.resize((capacitySourceFrames / ratio + 2048) * MODEL_CHANNELS)
    }

    fun append(data: FloatArray, offsetFrames: Int, frames: Int) {
        if (frames <= 0) return
        store.append(data, offsetFrames * MODEL_CHANNELS, frames * MODEL_CHANNELS)
    }

    fun replaceFrom(fromModelFrame: Long, data: FloatArray, offsetFrames: Int, frames: Int, fadeFrames: Int) {
        if (frames <= 0) return
        if (fromModelFrame <= startModelFrame) {
            reset(fromModelFrame)
            append(data, offsetFrames, frames)
            return
        }
        val keep = (fromModelFrame - startModelFrame).toInt().coerceIn(0, store.size / MODEL_CHANNELS)
        val drop = store.size / MODEL_CHANNELS - keep
        if (drop > 0) {
            val fade = minOf(fadeFrames, drop, frames)
            if (fade > 0) {
                val oldBase = store.offsetOf(keep * MODEL_CHANNELS)
                val div = (fade + 1).toFloat()
                for (f in 0 until fade) {
                    val rising = (f + 1) / div
                    val falling = 1f - rising
                    val dIdx = (offsetFrames + f) * MODEL_CHANNELS
                    val oIdx = oldBase + f * MODEL_CHANNELS
                    data[dIdx] = data[dIdx] * rising + store.array[oIdx] * falling
                    data[dIdx + 1] = data[dIdx + 1] * rising + store.array[oIdx + 1] * falling
                }
            }
            store.dropLast(drop * MODEL_CHANNELS)
        }
        append(data, offsetFrames, frames)
    }

    fun trimTo(sourceFrame: Long) {
        val modelFrame = (sourceFrame / ratio - 2).coerceAtLeast(startModelFrame)
        val drop = (modelFrame - startModelFrame).toInt().coerceIn(0, store.size / MODEL_CHANNELS)
        if (drop > 0) {
            store.drop(drop * MODEL_CHANNELS)
            startModelFrame += drop
        }
    }

    fun readableFrom(sourceFrame: Long, complete: Boolean): Long {
        val neededModel = sourceFrame / ratio
        if (neededModel < startModelFrame || neededModel >= end) return 0L
        val availModel = end - neededModel
        return if (ratio == 1) {
            availModel
        } else {
            val usableModel = if (complete) availModel else (availModel - 1).coerceAtLeast(0L)
            (usableModel * ratio - (sourceFrame % ratio)).coerceAtLeast(0L)
        }
    }

    fun read(sourceFrame: Long, frames: Int): FloatArray {
        if (ratio == 1) {
            val rel = (sourceFrame - startModelFrame).toInt()
            readOffset = store.offsetOf(rel * MODEL_CHANNELS)
            return store.array
        }
        val needed = frames * MODEL_CHANNELS
        if (upsampleBuf.size < needed) upsampleBuf = FloatArray(needed)
        val maxRel = store.size / MODEL_CHANNELS - 1
        for (f in 0 until frames) {
            val sf = sourceFrame + f
            val m0 = (sf / ratio - startModelFrame).toInt().coerceIn(0, maxRel)
            val m1 = (m0 + 1).coerceAtMost(maxRel)
            val frac = (sf % ratio).toFloat() / ratio.toFloat()
            val o0 = store.offsetOf(m0 * MODEL_CHANNELS)
            val o1 = store.offsetOf(m1 * MODEL_CHANNELS)
            upsampleBuf[f * 2] = store.array[o0] + (store.array[o1] - store.array[o0]) * frac
            upsampleBuf[f * 2 + 1] = store.array[o0 + 1] + (store.array[o1 + 1] - store.array[o0 + 1]) * frac
        }
        readOffset = 0
        return upsampleBuf
    }
}
