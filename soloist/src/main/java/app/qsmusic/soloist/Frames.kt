package app.qsmusic.soloist

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class PcmFormat(val rate: Int, val channels: Int, val bits: Int) {
    val frameBytes get() = channels * (bits / 8)
}

internal object Frames {
    fun format(data: ByteBuffer, size: Int): PcmFormat {
        require(size == 8 || size >= 12)
        val rate = data.getInt(0)
        val channels = data.getInt(4)
        require(rate in 8000..192000 && channels in 1..2)
        val bits = when (if (size == 8) 1 else data.getInt(8)) {
            1 -> 16
            2 -> 32
            else -> error("Unsupported PCM format")
        }
        return PcmFormat(rate, channels, bits)
    }

    fun writeCompleted(count: Int, sameStream: Boolean): Boolean {
        if (!sameStream) return false
        check(count > 0)
        return true
    }

    fun length(header: ByteArray, max: Int): Int {
        require(header.size == 12)
        val frame = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        require(frame.int == 0x43505153)
        val length = frame.getInt(8)
        require(length in 0..max)
        if (header[4] == 'H'.code.toByte()) require(length >= 8)
        return length
    }

    fun position(now: Long, anchor: Long, timestamp: Long, duration: Long): Long {
        val offset = (now - timestamp).coerceIn(0L, 600_000L)
        return (anchor + offset).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }
}
