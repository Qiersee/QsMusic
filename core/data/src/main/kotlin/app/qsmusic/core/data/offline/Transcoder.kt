package app.qsmusic.core.data.offline

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal enum class Container(val extension: String, val mime: String) {
    Mp3("mp3", "audio/mpeg"),
    Flac("flac", "audio/flac"),
    M4a("m4a", "audio/mp4"),
    Ogg("ogg", "audio/ogg"),
    WebM("webm", "audio/webm"),
    Wav("wav", "audio/wav"),
    Unknown("bin", "application/octet-stream");

    companion object {
        fun sniff(file: File): Container {
            val head = ByteArray(12)
            val n = FileInputStream(file).use { it.read(head) }
            if (n < 4) return Unknown
            fun at(i: Int, s: String) = s.indices.all { head[i + it] == s[it].code.toByte() }
            return when {
                at(0, "fLaC") -> Flac
                at(0, "ID3") -> Mp3
                (head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0 -> Mp3
                n >= 8 && at(4, "ftyp") -> M4a
                at(0, "OggS") -> Ogg
                (head[0].toInt() and 0xFF) == 0x1A && (head[1].toInt() and 0xFF) == 0x45 -> WebM
                at(0, "RIFF") -> Wav
                else -> Unknown
            }
        }
    }
}

internal interface PcmSink {
    fun start(sampleRate: Int, channels: Int)
    fun write(pcm: ByteArray, length: Int)
    fun finish()
}

internal suspend fun decodeToPcm(input: File, sink: PcmSink, onProgress: (Float) -> Unit) {
    val extractor = MediaExtractor()
    extractor.setDataSource(input.path)
    val index = (0 until extractor.trackCount).firstOrNull {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
    } ?: error("no audio track")
    extractor.selectTrack(index)
    val format = extractor.getTrackFormat(index)
    val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    codec.configure(format, null, null, 0)
    codec.start()
    val info = MediaCodec.BufferInfo()
    var inputDone = false
    var started = false
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var float = false
    var scratch = ByteArray(0)
    try {
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val outIndex = codec.dequeueOutputBuffer(info, 10_000)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                outIndex >= 0 -> {
                    if (info.size > 0) {
                        val out = minOf(channels, 2)
                        if (!started) { sink.start(rate, out); started = true }
                        val buffer = codec.getOutputBuffer(outIndex)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        val bytesPerSample = if (float) 4 else 2
                        val frames = info.size / (bytesPerSample * channels)
                        val need = frames * out * 2
                        if (scratch.size < need) scratch = ByteArray(need)
                        var w = 0
                        for (i in 0 until frames) {
                            for (c in 0 until channels) {
                                val s: Int = if (float) (buffer.float.coerceIn(-1f, 1f) * 32767f).toInt() else buffer.short.toInt()
                                if (c < out) {
                                    scratch[w++] = (s and 0xFF).toByte()
                                    scratch[w++] = ((s shr 8) and 0xFF).toByte()
                                }
                            }
                        }
                        sink.write(scratch, w)
                        if (duration > 0) onProgress((info.presentationTimeUs.toFloat() / duration).coerceIn(0f, 1f))
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        if (!started) error("empty audio")
        sink.finish()
    } finally {
        runCatching { codec.stop() }
        codec.release()
        extractor.release()
    }
}

internal class Mp3Sink(private val out: OutputStream, private val kbps: Int = 320) : PcmSink {
    private lateinit var lame: Lame
    private lateinit var flags: LameGlobalFlags
    private var channels = 2
    private var left = IntArray(0)
    private var right = IntArray(0)
    private var mp3 = ByteArray(0)

    override fun start(sampleRate: Int, channels: Int) {
        this.channels = channels
        lame = Lame()
        val ga = GainAnalysis(); val bs = BitStream(); val presets = Presets(); val qupvt = QuantizePVT()
        val qu = Quantize(); val vbr = VBRTag(); val ver = Version(); val id3 = ID3Tag(); val rv = Reservoir()
        val tak = Takehiro(); val mpg = MPGLib(); val intf = Interface(); val common = Common()
        lame.setModules(ga, bs, presets, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        presets.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)
        flags = lame.lame_init()
        flags.num_channels = channels
        flags.in_samplerate = sampleRate
        flags.VBR = VbrMode.vbr_off
        flags.brate = kbps
        flags.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        flags.quality = 2
        id3.id3tag_init(flags)
        flags.write_id3tag_automatic = false
        flags.findReplayGain = false
        flags.bWriteVbrTag = false
        check(lame.lame_init_params(flags) >= 0) { "lame init failed" }
    }

    override fun write(pcm: ByteArray, length: Int) {
        val frames = length / (2 * channels)
        if (left.size < frames) { left = IntArray(frames); right = IntArray(frames) }
        val need = (frames * 5 / 4) + 7200
        if (mp3.size < need) mp3 = ByteArray(need)
        var p = 0
        for (i in 0 until frames) {
            val l = ((pcm[p + 1].toInt() shl 8) or (pcm[p].toInt() and 0xFF)) shl 16
            p += 2
            left[i] = l
            if (channels == 2) {
                right[i] = ((pcm[p + 1].toInt() shl 8) or (pcm[p].toInt() and 0xFF)) shl 16
                p += 2
            } else right[i] = l
        }
        val n = lame.lame_encode_buffer_int(flags, left, right, frames, mp3, 0, mp3.size)
        check(n >= 0) { "lame encode failed ($n)" }
        out.write(mp3, 0, n)
    }

    override fun finish() {
        if (mp3.size < 7200) mp3 = ByteArray(7200)
        val n = lame.lame_encode_flush(flags, mp3, 0, mp3.size)
        if (n > 0) out.write(mp3, 0, n)
        lame.lame_close(flags)
        out.flush()
    }
}

internal class CodecSink(private val target: File, private val flac: Boolean) : PcmSink {
    private lateinit var codec: MediaCodec
    private var muxer: MediaMuxer? = null
    private var raw: OutputStream? = null
    private var track = -1
    private var rate = 44100
    private var channels = 2
    private var framesIn = 0L
    private val info = MediaCodec.BufferInfo()

    override fun start(sampleRate: Int, channels: Int) {
        rate = sampleRate; this.channels = channels
        val mime = if (flac) MediaFormat.MIMETYPE_AUDIO_FLAC else MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(mime, sampleRate, channels)
        if (flac) {
            format.setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        } else {
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            format.setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
        }
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        if (flac) raw = BufferedOutputStream(FileOutputStream(target))
        else muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    override fun write(pcm: ByteArray, length: Int) {
        var offset = 0
        while (offset < length) {
            val inIndex = codec.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                val buffer = codec.getInputBuffer(inIndex)!!
                buffer.clear()
                val n = minOf(buffer.remaining(), length - offset) / (2 * channels) * (2 * channels)
                buffer.put(pcm, offset, n)
                val pts = framesIn * 1_000_000L / rate
                codec.queueInputBuffer(inIndex, 0, n, pts, 0)
                framesIn += n / (2 * channels)
                offset += n
            }
            drain(false)
        }
    }

    override fun finish() {
        while (true) {
            val inIndex = codec.dequeueInputBuffer(10_000)
            if (inIndex >= 0) {
                codec.queueInputBuffer(inIndex, 0, 0, framesIn * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(false)
        }
        drain(true)
        codec.stop(); codec.release()
        muxer?.let { it.stop(); it.release() }
        raw?.close()
        if (flac) patchFlacTotalSamples(target, framesIn)
    }

    private fun drain(untilEnd: Boolean) {
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(info, 10_000)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!untilEnd) return
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    muxer?.let { m -> track = m.addTrack(codec.outputFormat); m.start() }
                }
                outIndex >= 0 -> {
                    val buffer = codec.getOutputBuffer(outIndex)!!
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (info.size > 0) {
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        val m = muxer
                        if (m != null) {
                            if (!config) m.writeSampleData(track, buffer, info)
                        } else {
                            val bytes = ByteArray(info.size); buffer.get(bytes)
                            raw!!.write(bytes)
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
}

internal data class Tags(val title: String, val artist: String, val album: String, val cover: ByteArray?, val coverMime: String = "image/jpeg")

internal fun writeMp3WithTags(audio: File, tags: Tags, out: OutputStream) {
    fun textFrame(id: String, value: String): ByteArray {
        val text = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + value.toByteArray(Charsets.UTF_16LE)
        return frame(id, byteArrayOf(1) + text)
    }
    val frames = buildList {
        if (tags.title.isNotBlank()) add(textFrame("TIT2", tags.title))
        if (tags.artist.isNotBlank()) add(textFrame("TPE1", tags.artist))
        if (tags.album.isNotBlank()) add(textFrame("TALB", tags.album))
        tags.cover?.let { img ->
            add(frame("APIC", byteArrayOf(0) + tags.coverMime.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + img))
        }
    }
    val body = frames.fold(ByteArray(0)) { acc, f -> acc + f }
    val size = body.size
    out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
    out.write(byteArrayOf(((size shr 21) and 0x7F).toByte(), ((size shr 14) and 0x7F).toByte(), ((size shr 7) and 0x7F).toByte(), (size and 0x7F).toByte()))
    out.write(body)
    FileInputStream(audio).use { input ->
        val head = ByteArray(10)
        val n = input.read(head)
        if (n == 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val old = ((head[6].toInt() and 0x7F) shl 21) or ((head[7].toInt() and 0x7F) shl 14) or ((head[8].toInt() and 0x7F) shl 7) or (head[9].toInt() and 0x7F)
            val footer = if (head[5].toInt() and 0x10 != 0) 10 else 0
            var left = (old + footer).toLong()
            while (left > 0) { val s = input.skip(left); if (s <= 0) break; left -= s }
        } else if (n > 0) out.write(head, 0, n)
        input.copyTo(out)
    }
}

private fun frame(id: String, payload: ByteArray): ByteArray {
    val s = payload.size
    return id.toByteArray(Charsets.ISO_8859_1) +
        byteArrayOf((s ushr 24).toByte(), (s ushr 16).toByte(), (s ushr 8).toByte(), s.toByte(), 0, 0) + payload
}

internal fun writeFlacWithTags(audio: File, tags: Tags, out: OutputStream) {
    DataInputStream(FileInputStream(audio).buffered()).use { input ->
        val magic = ByteArray(4); input.readFully(magic)
        require(String(magic, Charsets.ISO_8859_1) == "fLaC") { "not flac" }
        val kept = mutableListOf<Pair<Int, ByteArray>>()
        var last = false
        while (!last) {
            val header = input.readUnsignedByte()
            last = header and 0x80 != 0
            val type = header and 0x7F
            val length = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            val data = ByteArray(length); input.readFully(data)
            if (type != 1 && type != 4 && type != 6) kept += type to data
        }
        val blocks = kept.toMutableList()
        blocks += 4 to vorbisComment(tags)
        tags.cover?.let { blocks += 6 to pictureBlock(it, tags.coverMime) }
        out.write(magic)
        blocks.forEachIndexed { i, (type, data) ->
            val isLast = i == blocks.lastIndex
            out.write((if (isLast) 0x80 else 0) or type)
            out.write(byteArrayOf((data.size shr 16).toByte(), (data.size shr 8).toByte(), data.size.toByte()))
            out.write(data)
        }
        input.copyTo(out)
    }
}

private fun vorbisComment(tags: Tags): ByteArray {
    val buf = java.io.ByteArrayOutputStream()
    fun le(v: Int) = buf.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
    val vendor = "QsMusic".toByteArray()
    le(vendor.size); buf.write(vendor)
    val entries = listOfNotNull(
        tags.title.takeIf { it.isNotBlank() }?.let { "TITLE=$it" },
        tags.artist.takeIf { it.isNotBlank() }?.let { "ARTIST=$it" },
        tags.album.takeIf { it.isNotBlank() }?.let { "ALBUM=$it" },
    ).map { it.toByteArray(Charsets.UTF_8) }
    le(entries.size)
    entries.forEach { le(it.size); buf.write(it) }
    return buf.toByteArray()
}

private fun pictureBlock(image: ByteArray, mime: String): ByteArray {
    val buf = java.io.ByteArrayOutputStream()
    fun be(v: Int) = buf.write(ByteBuffer.allocate(4).putInt(v).array())
    val m = mime.toByteArray(Charsets.US_ASCII)
    be(3); be(m.size); buf.write(m); be(0)
    be(0); be(0); be(0); be(0)
    be(image.size); buf.write(image)
    return buf.toByteArray()
}

private fun patchFlacTotalSamples(file: File, frames: Long) {
    java.io.RandomAccessFile(file, "rw").use { f ->
        if (f.length() < 42) return
        val magic = ByteArray(4); f.readFully(magic)
        if (String(magic, Charsets.ISO_8859_1) != "fLaC" || (f.readUnsignedByte() and 0x7F) != 0) return
        f.seek(21)
        val high = f.readUnsignedByte() and 0xF0
        f.seek(21)
        f.write(high or ((frames shr 32).toInt() and 0x0F))
        f.write(byteArrayOf((frames shr 24).toByte(), (frames shr 16).toByte(), (frames shr 8).toByte(), frames.toByte()))
    }
}

internal class M4aTagPlan(val moovStart: Long, val moovEnd: Long, val newMoov: ByteArray)

internal fun planM4aTags(audio: File, tags: Tags): M4aTagPlan {
    data class Box(val start: Long, val size: Long, val type: String)
    val boxes = mutableListOf<Box>()
    java.io.RandomAccessFile(audio, "r").use { f ->
        var pos = 0L
        val len = f.length()
        while (pos + 8 <= len) {
            f.seek(pos)
            var size = f.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { f.readFully(it) }.toString(Charsets.ISO_8859_1)
            if (size == 1L) size = f.readLong()
            if (size == 0L) size = len - pos
            require(size >= 8 && pos + size <= len) { "bad box $type" }
            boxes += Box(pos, size, type)
            pos += size
        }
        val moov = boxes.firstOrNull { it.type == "moov" } ?: error("no moov")
        require(moov.size < 64L * 1024 * 1024)
        val body = ByteArray(moov.size.toInt()).also { f.seek(moov.start); f.readFully(it) }
        val udta = udtaBox(tags)
        val firstMdat = boxes.firstOrNull { it.type == "mdat" }?.start ?: Long.MAX_VALUE
        if (moov.start < firstMdat) shiftChunkOffsets(body, 8, body.size, udta.size.toLong())
        val out = java.io.ByteArrayOutputStream(body.size + udta.size)
        out.write(ByteBuffer.allocate(4).putInt(body.size + udta.size).array())
        out.write(body, 4, body.size - 4)
        out.write(udta)
        return M4aTagPlan(moov.start, moov.start + moov.size, out.toByteArray())
    }
}

internal fun writeM4aWithTags(audio: File, plan: M4aTagPlan, out: OutputStream) {
    FileInputStream(audio).use { input ->
        copyExactly(input, out, plan.moovStart)
        out.write(plan.newMoov)
        input.skipFully(plan.moovEnd - plan.moovStart)
        input.copyTo(out)
    }
}

private fun copyExactly(input: java.io.InputStream, out: OutputStream, count: Long) {
    val buf = ByteArray(64 * 1024)
    var left = count
    while (left > 0) {
        val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
        if (n < 0) throw java.io.EOFException()
        out.write(buf, 0, n); left -= n
    }
}

private fun java.io.InputStream.skipFully(count: Long) {
    var left = count
    while (left > 0) {
        val n = skip(left)
        if (n <= 0) { if (read() < 0) throw java.io.EOFException() else left-- } else left -= n
    }
}

private fun shiftChunkOffsets(b: ByteArray, from: Int, to: Int, delta: Long) {
    val bb = ByteBuffer.wrap(b)
    var p = from
    while (p + 8 <= to) {
        val size = bb.getInt(p).toLong() and 0xFFFFFFFFL
        if (size < 8 || p + size > to) return
        val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
        when (type) {
            "trak", "mdia", "minf", "stbl", "edts", "udta" -> shiftChunkOffsets(b, p + 8, (p + size).toInt(), delta)
            "stco" -> {
                val n = bb.getInt(p + 12)
                for (i in 0 until n) { val at = p + 16 + i * 4; bb.putInt(at, ((bb.getInt(at).toLong() and 0xFFFFFFFFL) + delta).toInt()) }
            }
            "co64" -> {
                val n = bb.getInt(p + 12)
                for (i in 0 until n) { val at = p + 16 + i * 8; bb.putLong(at, bb.getLong(at) + delta) }
            }
        }
        p += size.toInt()
    }
}

private fun udtaBox(tags: Tags): ByteArray {
    fun box(type: String, vararg parts: ByteArray): ByteArray {
        val size = 8 + parts.sumOf { it.size }
        val o = java.io.ByteArrayOutputStream(size)
        o.write(ByteBuffer.allocate(4).putInt(size).array()); o.write(type.toByteArray(Charsets.ISO_8859_1))
        parts.forEach { o.write(it) }
        return o.toByteArray()
    }
    fun int(v: Int) = ByteBuffer.allocate(4).putInt(v).array()
    fun item(type: String, dataType: Int, payload: ByteArray) = box(type, box("data", int(dataType), int(0), payload))
    val items = buildList {
        tags.title.takeIf { it.isNotBlank() }?.let { add(item("\u00A9nam", 1, it.toByteArray(Charsets.UTF_8))) }
        tags.artist.takeIf { it.isNotBlank() }?.let { add(item("\u00A9ART", 1, it.toByteArray(Charsets.UTF_8))) }
        tags.album.takeIf { it.isNotBlank() }?.let { add(item("\u00A9alb", 1, it.toByteArray(Charsets.UTF_8))) }
        tags.cover?.let { add(item("covr", if (tags.coverMime == "image/png") 14 else 13, it)) }
    }
    val hdlr = box("hdlr", int(0), int(0), "mdirappl".toByteArray(Charsets.ISO_8859_1), int(0), int(0), byteArrayOf(0))
    val meta = box("meta", int(0), hdlr, box("ilst", *items.toTypedArray()))
    return box("udta", meta)
}
