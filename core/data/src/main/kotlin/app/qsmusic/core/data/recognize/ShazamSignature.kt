package app.qsmusic.core.data.recognize

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.CRC32
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin

class ShazamSignature {
    private val samples = ShortArray(WINDOW)
    private var samplePos = 0
    private val fftOutputs = Array(RING) { FloatArray(BINS) }
    private var fftPos = 0
    private val spreadOutputs = Array(RING) { FloatArray(BINS) }
    private var spreadPos = 0
    private var spreadDone = 0
    private var totalSamples = 0
    private val peaks = Array(4) { mutableListOf<Peak>() }

    private val re = DoubleArray(WINDOW)
    private val im = DoubleArray(WINDOW)

    private class Peak(val pass: Int, val magnitude: Int, val bin: Int)

    private val pending = ShortArray(CHUNK)
    private var pendingSize = 0

    fun feed(pcm: ShortArray, length: Int = pcm.size) {
        var i = 0
        while (i < length) {
            pending[pendingSize++] = pcm[i++]
            if (pendingSize == CHUNK) {
                processChunk(pending)
                pendingSize = 0
            }
        }
    }

    val durationMs: Long get() = totalSamples * 1000L / SAMPLE_RATE

    private fun processChunk(chunk: ShortArray) {
        totalSamples += CHUNK
        for (s in chunk) {
            samples[samplePos] = s
            samplePos = (samplePos + 1) % WINDOW
        }
        doFft()
        doSpreading()
        spreadDone++
        if (spreadDone >= 46) recognizePeaks()
    }

    private fun doFft() {
        for (i in 0 until WINDOW) {
            re[i] = samples[(samplePos + i) % WINDOW] * HANNING[i]
            im[i] = 0.0
        }
        fft(re, im)
        val out = fftOutputs[fftPos]
        for (i in 0 until BINS) {
            out[i] = max(((re[i] * re[i] + im[i] * im[i]) / (1 shl 17)).toFloat(), 1e-10f)
        }
        fftPos = (fftPos + 1) % RING
    }

    private fun doSpreading() {
        val latest = fftOutputs[(fftPos - 1 + RING) % RING]
        val spread = spreadOutputs[spreadPos]
        latest.copyInto(spread)
        for (p in 0..BINS - 3) spread[p] = max(spread[p], max(spread[p + 1], spread[p + 2]))
        for (p in 0 until BINS) {
            var m = spread[p]
            for (former in intArrayOf(1, 3, 6)) {
                val f = spreadOutputs[(spreadPos - former + RING) % RING]
                m = max(m, f[p])
                f[p] = m
            }
        }
        spreadPos = (spreadPos + 1) % RING
    }

    private fun recognizePeaks() {
        val fft46 = fftOutputs[(fftPos - 46 + RING) % RING]
        val spread49 = spreadOutputs[(spreadPos - 49 + RING) % RING]
        for (bin in 10..1014) {
            val v = fft46[bin]
            if (v < 1f / 64f || v < spread49[bin - 1]) continue
            var neighbor = 0f
            for (o in NEIGHBORS) neighbor = max(neighbor, spread49[bin + o])
            if (v <= neighbor) continue
            var other = neighbor
            for (o in OTHERS) other = max(other, spreadOutputs[((spreadPos + o) % RING + RING) % RING][bin - 1])
            if (v <= other) continue
            val mag = magnitude(v)
            val before = magnitude(fft46[bin - 1])
            val after = magnitude(fft46[bin + 1])
            val variation1 = mag * 2 - before - after
            if (variation1 <= 0) continue
            val variation2 = (after - before) * 32 / variation1
            val corrected = bin * 64 + variation2.toInt()
            val hz = corrected * (SAMPLE_RATE / 2.0 / 1024.0 / 64.0)
            val band = when {
                hz < 250 -> continue
                hz < 520 -> 0
                hz < 1450 -> 1
                hz < 3500 -> 2
                hz <= 5500 -> 3
                else -> continue
            }
            peaks[band] += Peak(spreadDone - 46, mag.toInt(), corrected)
        }
    }

    private fun magnitude(v: Float) = ln(max(1.0 / 64, v.toDouble())) * 1477.3 + 6144

    fun uri(): String = "data:audio/vnd.shazam.sig;base64," + Base64.getEncoder().encodeToString(encode())

    fun peakCount() = peaks.sumOf { it.size }

    private fun encode(): ByteArray {
        val contents = ByteArrayOutputStream()
        for (band in 0 until 4) {
            val list = peaks[band]
            if (list.isEmpty()) continue
            val buf = ByteArrayOutputStream()
            var pass = 0
            for (p in list) {
                if (p.pass - pass >= 255) {
                    buf.write(0xff)
                    buf.write(le32(p.pass))
                    pass = p.pass
                }
                buf.write(p.pass - pass)
                buf.write(le16(p.magnitude))
                buf.write(le16(p.bin))
                pass = p.pass
            }
            val bytes = buf.toByteArray()
            contents.write(le32(0x60030040 + band))
            contents.write(le32(bytes.size))
            contents.write(bytes)
            repeat((4 - bytes.size % 4) % 4) { contents.write(0) }
        }
        val body = contents.toByteArray()
        val sizeMinusHeader = body.size + 8
        val out = ByteBuffer.allocate(48 + 8 + body.size).order(ByteOrder.LITTLE_ENDIAN)
        out.putInt(0xcafe2580.toInt())
        out.putInt(0)
        out.putInt(sizeMinusHeader)
        out.putInt(0x94119c00.toInt())
        out.putInt(0); out.putInt(0); out.putInt(0)
        out.putInt(SAMPLE_RATE_ID shl 27)
        out.putInt(0); out.putInt(0)
        out.putInt((totalSamples + SAMPLE_RATE * 0.24).toInt())
        out.putInt((15 shl 19) + 0x40000)
        out.putInt(0x40000000)
        out.putInt(sizeMinusHeader)
        out.put(body)
        val array = out.array()
        val crc = CRC32().apply { update(array, 8, array.size - 8) }.value.toInt()
        ByteBuffer.wrap(array, 4, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(crc)
        return array
    }

    private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun le16(v: Int) = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()

    companion object {
        const val SAMPLE_RATE = 16000
        private const val SAMPLE_RATE_ID = 3
        private const val WINDOW = 2048
        private const val BINS = 1025
        private const val CHUNK = 128
        private const val RING = 256
        private val NEIGHBORS = intArrayOf(-10, -7, -4, -3, 1, 2, 5, 8)
        private val OTHERS = intArrayOf(-53, -45, 165, 172, 179, 186, 193, 200, 214, 221, 228, 235, 242, 249)
        private val HANNING = DoubleArray(WINDOW) { 0.5 - 0.5 * cos(2 * PI * (it + 1) / 2049) }

        private fun fft(re: DoubleArray, im: DoubleArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2 * PI / len
                val wr = cos(ang); val wi = sin(ang)
                var i = 0
                while (i < n) {
                    var cr = 1.0; var ci = 0.0
                    for (k in 0 until len / 2) {
                        val ar = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                        val ai = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                        re[i + k + len / 2] = re[i + k] - ar
                        im[i + k + len / 2] = im[i + k] - ai
                        re[i + k] += ar
                        im[i + k] += ai
                        val nr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr
                        cr = nr
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
