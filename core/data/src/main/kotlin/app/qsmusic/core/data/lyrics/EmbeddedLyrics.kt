package app.qsmusic.core.data.lyrics

import java.io.DataInputStream
import java.io.InputStream
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.Source

internal fun embeddedLines(raw: String): Lyrics? {
    val timed = parseTimedLyrics(raw)
    if (timed.lines.isNotEmpty()) return timed.copy(source = Source.Local)
    if (raw.length > 512 * 1024 || raw.startsWith('<') || raw.any { it == '\u0000' }) return null
    val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.take(2001).toList()
    if (lines.isEmpty() || lines.size > 2000 || lines.any { it.length > 4096 }) return null
    return Lyrics(lines.map { LyricLine(startMs = 0, durationMs = 0, text = it) },
        isWordSynced = false, source = Source.Local, untimed = true)
}


/** Inspect metadata only. Never buffer an audio stream or unbounded tag data. */
internal object EmbeddedLyrics {
    private const val MAX_TEXT = 512 * 1024
    private const val MAX_TAG = 16 * 1024 * 1024

    fun read(input: InputStream): String? {
        val data = DataInputStream(input)
        return try {
            val header = data.readInt()
            when {
                header ushr 8 == 0x494433 -> data.id3(header and 255)
                header == 0x664C6143 -> data.flac()
                header in 8..4096 && data.readInt() == 0x66747970 -> {
                    data.advance(header - 8)
                    data.atoms(Long.MAX_VALUE, 0)
                }
                else -> null
            }?.trim('\u0000', '\uFEFF', ' ', '\r', '\n')?.takeIf { it.isNotBlank() }
        } catch (_: java.io.IOException) { null }
    }

    private fun DataInputStream.advance(length: Int) {
        if (length < 0 || skipBytes(length) != length) throw java.io.EOFException()
    }

    private fun DataInputStream.bytes(length: Int) = ByteArray(length).also { readFully(it) }

    private fun DataInputStream.syncSize(): Int {
        var size = 0
        repeat(4) {
            val v = readUnsignedByte()
            if (v >= 128) throw java.io.IOException()
            size = size * 128 + v
        }
        return size
    }

    private fun DataInputStream.id3(version: Int): String? {
        if (version !in 2..4) return null
        readUnsignedByte()
        val flags = readUnsignedByte()
        var left = syncSize()
        if (left !in 1..MAX_TAG || flags and 0x80 != 0) return null
        if (flags and 0x40 != 0) {
            if (version == 2) return null
            val extra = if (version == 4) syncSize() - 4 else readInt()
            if (extra !in 0..(left - 4)) return null
            advance(extra)
            left -= extra + 4
        }
        val header = if (version == 2) 6 else 10
        repeat(2048) {
            if (left < header) return null
            val key = String(bytes(if (version == 2) 3 else 4), Charsets.US_ASCII)
            val length = when (version) {
                2 -> readUnsignedShort() * 256 + readUnsignedByte()
                3 -> readInt()
                else -> syncSize()
            }
            val format = if (version == 2) 0 else readUnsignedShort() and 255
            left -= header
            if (length !in 1..left) return null
            left -= length
            val lyric = key == "USLT" || key == "ULT"
            if (format == 0 && length in 5..MAX_TEXT && (lyric || key == "TXXX" || key == "TXX")) {
                val payload = bytes(length)
                val encoding = payload[0].toInt()
                val offset = if (lyric) 4 else 1
                val charset = when (encoding) {
                    0 -> Charsets.ISO_8859_1
                    1 -> if (payload[offset] == (-1).toByte()) Charsets.UTF_16LE else Charsets.UTF_16BE
                    2 -> Charsets.UTF_16BE
                    3 -> Charsets.UTF_8
                    else -> return@repeat
                }
                val text = String(payload, offset, length - offset, charset)
                val name = text.substringBefore('\u0000').trimStart('\uFEFF')
                if (lyric || isLyric(name)) {
                    text.substringAfter('\u0000', "").takeIf { it.isNotBlank() }?.let { return it }
                }
            } else advance(length)
        }
        return null
    }

    private fun isLyric(name: String) = name.uppercase() in setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS")

    private fun DataInputStream.flac(): String? {
        var budget = MAX_TAG
        repeat(128) {
            val h = readInt()
            val size = h and 0xffffff
            budget -= size + 4
            if (budget < 0) return null
            if ((h ushr 24) and 127 == 4) {
                var left = size
                fun length(): Int {
                    if (left < 4) throw java.io.EOFException()
                    left -= 4
                    return Integer.reverseBytes(readInt()).also { if (it !in 0..left) throw java.io.IOException() }
                }
                val vendor = length()
                advance(vendor)
                left -= vendor
                val count = length()
                if (count > 4096) return null
                repeat(count) {
                    val n = length()
                    left -= n
                    if (n > MAX_TEXT) advance(n) else {
                        val field = String(bytes(n), Charsets.UTF_8)
                        if (isLyric(field.substringBefore('='))) return field.substringAfter('=', "")
                    }
                }
                return null
            }
            advance(size)
            if (h < 0) return null
        }
        return null
    }

    private val containers = listOf("moov", "udta", "meta", "ilst", "\u00a9lyr")
    private fun DataInputStream.atoms(length: Long, depth: Int): String? {
        var left = length
        repeat(256) {
            if (left < 8) return null
            val size = readInt()
            val type = String(bytes(4), Charsets.ISO_8859_1)
            if (size < 8 || size > left || (type != "mdat" && size > MAX_TAG)) throw java.io.IOException()
            var body = size - 8
            left -= size
            if (depth == containers.size && type == "data" && body in 9..MAX_TEXT) {
                val encoding = readInt() and 0xffffff
                advance(4)
                return String(bytes(body - 8), if (encoding == 2) Charsets.UTF_16BE else Charsets.UTF_8)
            }
            if (type == containers.getOrNull(depth)) {
                if (type == "meta") {
                    if (body < 4) throw java.io.IOException()
                    advance(4)
                    body -= 4
                }
                return atoms(body.toLong(), depth + 1)
            }
            advance(body)
        }
        return null
    }
}
