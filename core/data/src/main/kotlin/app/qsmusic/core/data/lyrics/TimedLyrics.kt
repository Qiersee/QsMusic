package app.qsmusic.core.data.lyrics

import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.LyricWord
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricsParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

private const val MAX_LYRIC_CHARS = 512 * 1024

/** Decode only local file imports. Network clients already supply Unicode strings. */
internal fun readLyricText(input: InputStream): String? {
    val buffer = ByteArray(8192)
    val bytes = ByteArrayOutputStream()
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (count == 0 || bytes.size() + count > MAX_LYRIC_CHARS * 3 + 3) return null
        bytes.write(buffer, 0, count)
    }
    val raw = bytes.toByteArray()
    fun decode(charset: Charset, skip: Int = 0) = try {
        charset.newDecoder().decode(ByteBuffer.wrap(raw, skip, raw.size - skip)).toString()
    } catch (_: CharacterCodingException) { null }
    val bom = if (raw.size < 2) 0 else ((raw[0].toInt() and 255) shl 8) or (raw[1].toInt() and 255)
    val text = when {
        bom == 0xfffe -> decode(Charsets.UTF_16LE, 2)
        bom == 0xfeff -> decode(Charsets.UTF_16BE, 2)
        bom == 0xefbb && raw.getOrNull(2) == 0xbf.toByte() -> decode(Charsets.UTF_8, 3)
        else -> decode(Charsets.UTF_8) ?: decode(Charset.forName("GB18030"))
    } ?: return null
    if (text.length > MAX_LYRIC_CHARS || text.any {
        it == '\uFFFD' || it < ' ' && it != '\t' && it != '\r' && it != '\n'
    }) return null
    return text.trim().takeIf { it.isNotEmpty() }
}

private val yrcHeader = Regex("""(?m)^\s*\[\d+,\d+]\s*\(\d+,\d+,\d+\)""")
private val lrcWord = Regex("""<(\d{1,3}:\d\d(?:\.\d{1,3})?)>""")
private val lrcLine = Regex("""(?m)^[ \t]*\[(\d{1,3}:\d\d(?:\.\d{1,3})?)](.*)$""")
private val backingLabels = setOf("bg", "bgv", "harmony", "backing vocal", "backing vocals")
private val harmony = Regex("""^\s*[\[【](?:和声|和聲|和音|伴唱|backing vocals?|bgv?|harmony)[]】]\s*[:：]?\s*""", RegexOption.IGNORE_CASE)

/** A file with a timeline is independent of the optional audio alignment models. */
internal fun parseTimedLyrics(input: String, translation: String? = null): Lyrics {
    if (input.length > MAX_LYRIC_CHARS) return Lyrics.Empty
    val raw = input.trim().removePrefix("\uFEFF").trimStart()
    if (raw.isEmpty()) return Lyrics.Empty
    return try {
        val lyrics = when {
            raw.startsWith("<") -> parseTtml(raw)
            yrcHeader.containsMatchIn(raw) -> LyricsParser.fromNetease(null, raw, translation)
            lrcWord.containsMatchIn(raw) -> parseEnhanced(raw, translation)
            else -> LyricsParser.fromNetease(raw, null, translation)
        }
        if (lyrics.lines.size > 2000 || lyrics.lines.any { it.text.length > 4096 ||
                it.startMs !in 0..86_400_000L || it.durationMs !in 0..86_400_000L }) return Lyrics.Empty
        val result = if (raw.startsWith('<') || yrcHeader.containsMatchIn(raw)) lyrics
            else lyrics.withLineBreaks(raw)
        result.withHarmonyTags()
    } catch (_: Exception) {
        Lyrics.Empty
    }
}

/** An empty timestamp ends the preceding vocal. Untimed white space is not a cue. */
private fun Lyrics.withLineBreaks(raw: String): Lyrics {
    if (lines.isEmpty()) return this
    val breaks = lrcLine.findAll(raw).filter { it.groupValues[2].isBlank() }
        .mapNotNull { timeMs(it.groupValues[1]) }.sorted().toList()
    if (breaks.isEmpty()) return this
    var at = 0
    var next = 0
    return copy(lines = lines.map { line ->
        while (at < breaks.size && breaks[at] <= line.startMs) at++
        while (next < lines.size && lines[next].startMs <= line.startMs) next++
        val stop = breaks.getOrNull(at)
        val end = lines.getOrNull(next)?.startMs ?: line.endMs
        if (stop != null && stop < end && line.words.isEmpty()) line.copy(durationMs = stop - line.startMs) else line
    })
}

private fun timeMs(value: String?): Long? {
    val s = value?.trim() ?: return null
    val ms = when {
        s.endsWith("ms") -> s.dropLast(2).toDoubleOrNull()
        s.endsWith("s") -> s.dropLast(1).toDoubleOrNull()?.times(1000)
        else -> {
            val parts = s.split(':')
            if (parts.size !in 1..3) return null
            parts.fold(0.0) { t, field -> t * 60 + (field.toDoubleOrNull() ?: return null) } * 1000
        }
    }
    return ms?.takeIf { it in 0.0..86_400_000.0 }?.let { (it + .5).toLong() }
}

private fun parseEnhanced(raw: String, translation: String?): Lyrics {
    val plain = LyricsParser.fromNetease(raw.replace(lrcWord, ""), null, translation)
    val marked = lrcLine.findAll(raw).groupBy { timeMs(it.groupValues[1]) }.mapValues { ArrayDeque(it.value) }
    val lines = plain.lines.map { line ->
        val body = marked[line.startMs]?.removeFirstOrNull()?.groupValues?.get(2) ?: return@map line
        val tags = lrcWord.findAll(body).toList()
        if (tags.isEmpty()) return@map line
        val words = buildList {
            fun addPart(text: String, start: Long, end: Long) {
                if (text.isNotEmpty()) add(LyricWord(start, (end - start).coerceAtLeast(0), text))
            }
            addPart(body.take(tags.first().range.first), line.startMs, timeMs(tags.first().groupValues[1]) ?: line.startMs)
            tags.forEachIndexed { i, tag ->
                val next = tags.getOrNull(i + 1)
                val at = timeMs(tag.groupValues[1]) ?: return@map line
                addPart(body.substring(tag.range.last + 1, next?.range?.first ?: body.length), at,
                    timeMs(next?.groupValues?.get(1)) ?: line.endMs)
            }
        }
        val text = words.joinToString("") { it.text }.trimEnd()
        if (!text.endsWith(line.text) || words.zipWithNext().any { (a, b) -> b.startMs < a.startMs })
            return@map line
        // The common parser can remove singer prefixes. Keep the remaining word boundaries.
        val timed = words.skipPrefix(text.length - line.text.length)
        line.copy(words = timed)
    }
    return plain.copy(lines = lines, isWordSynced = lines.any { it.words.isNotEmpty() })
}

private fun List<LyricWord>.skipPrefix(length: Int): List<LyricWord> {
    var skip = length
    return mapNotNull {
        val rest = it.text.drop(skip)
        skip = (skip - it.text.length).coerceAtLeast(0)
        when {
            rest.isBlank() -> null
            rest == it.text -> it
            else -> it.copy(text = rest)
        }
    }
}

/** Explicit bracket tags only. A credit such as "和声：…" is not a sung part. */
fun Lyrics.withHarmonyTags(): Lyrics {
    val backing = backingLines.toMutableSet()
    var changed = false
    val lines = lines.mapIndexed { i, line ->
        val tag = harmony.find(line.text)
        if (tag == null && line.speaker?.lowercase() !in backingLabels)
            return@mapIndexed line
        val text = line.text.removePrefix(tag?.value.orEmpty()).trim()
        if (text.isBlank()) return@mapIndexed line
        backing.add(i)
        changed = true
        val words = if (tag == null) line.words else line.words.skipPrefix(tag.value.length)
        line.copy(text = text, speaker = null, words = words)
    }
    if (!changed) return this
    val solo = lines.mapNotNull { it.speaker }.filterNot(LyricsParser::isEnsembleSpeaker).distinct()
    return copy(lines = lines, backingLines = backing, speakers = solo,
        duetSpeakers = if (solo.size == 2) solo[0] to solo[1] else null)
}

private fun parseTtml(raw: String): Lyrics {
    // Reject declarations before parsing, including on Android XML readers without feature switches.
    require(!raw.contains("<!DOCTYPE", true) && !raw.contains("<!ENTITY", true))
    val handler = VocalHandler()
    val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
    parser.parse(InputSource(StringReader(raw)), handler)
    return handler.result()
}

private class VocalHandler : DefaultHandler() {
    private class Part(
        val speaker: String?, val background: Boolean, val begin: Long?, val end: Long?,
        val parent: Part?,
    ) {
        val text = StringBuilder()
        val words = ArrayList<LyricWord>()
        val translation = StringBuilder()
    }
    private class Span(val part: Part, val start: Long?, val end: Long?, val offset: Int,
                       val translation: Boolean, val skip: Boolean)

    private val rows = mutableListOf<Part>()
    private val agents = mutableMapOf<String, String>()
    private val stack = ArrayDeque<Span>()
    private var agent: String? = null
    private var name: StringBuilder? = null
    private var depth = 0
    private var inBody = false
    private val lineBreak = Regex("""[ \t]*[\r\n]+\s*""")

    override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
        throw SAXException("External entities are disabled")

    override fun startElement(uri: String, local: String, qName: String, a: Attributes) {
        require(++depth <= 48)
        fun attr(key: String) = (0 until a.length).firstOrNull { a.getLocalName(it) == key }?.let(a::getValue)
        if (local == "body") inBody = true
        if (!inBody) {
            if (local == "agent") agent = attr("id")
            if (local == "name" && agent != null) name = StringBuilder()
            return
        }
        if (local == "br") {
            val span = stack.lastOrNull() ?: return
            if (!span.skip) (if (span.translation) span.part.translation else span.part.text).append('\n')
            return
        }
        if (local != "p" && local != "span") return
        val parent = stack.lastOrNull()
        val role = attr("role")
        val bg = role == "x-bg" || role == "background" || role == "x-background"
        val speaker = attr("agent")?.removePrefix("#") ?: parent?.part?.speaker
        val start = timeMs(attr("begin"))
        val end = timeMs(attr("end")) ?: timeMs(attr("dur"))?.let { (start ?: parent?.part?.begin ?: 0L) + it }
        val part = when {
            local == "p" || bg -> Part(speaker, bg, start, end, parent?.part).also {
                require(rows.size < 2000)
                rows.add(it)
            }
            else -> parent?.part ?: return
        }
        stack.addLast(Span(part, start, end, part.text.length,
            parent?.translation == true || role == "x-translation",
            parent?.skip == true || role == "x-roman" || role == "x-romanization"))
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        name?.let { if (it.length + length <= 150) it.append(ch, start, length) }
        val span = stack.lastOrNull() ?: return
        if (span.skip) return
        val buffer = if (span.translation) span.part.translation else span.part.text
        require(buffer.length + length <= 4096)
        if ((start until start + length).any { ch[it] == '\n' || ch[it] == '\r' }) {
            val chunk = String(ch, start, length).trim().replace(lineBreak, " ")
            if (chunk.isNotEmpty()) buffer.append(chunk)
        } else {
            buffer.append(ch, start, length)
        }
    }

    override fun endElement(uri: String, local: String, qName: String) {
        depth--
        if (local == "name") {
            val label = name?.toString()?.trim().orEmpty()
            agent?.let { if (label.isNotBlank()) agents[it] = label }
            name = null
        }
        if (local == "agent") agent = null
        if (local == "body") inBody = false
        if (!inBody || (local != "p" && local != "span")) return
        val s = stack.removeLastOrNull() ?: return
        if (local != "span" || s.skip || s.translation || s.start == null || s.end == null || s.end < s.start) return
        val text = s.part.text.substring(s.offset)
        if (text.isNotBlank() && s.part.words.lastOrNull()?.let { it.startMs >= s.start } != true)
            s.part.words.add(LyricWord(s.start, s.end - s.start, text))
    }

    fun result(): Lyrics {
        val timed = rows.mapNotNull { part ->
            val text = part.text.toString().trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val firstWord = part.words.firstOrNull()?.startMs
            val begin = part.begin ?: firstWord ?: part.parent?.begin ?: return@mapNotNull null
            val end = part.end ?: part.words.maxOfOrNull { it.startMs + it.durationMs } ?: part.parent?.end ?: begin
            if (end < begin || end > 86_400_000L) return@mapNotNull null
            val voice = part.speaker?.let { agents[it] ?: it }
            LyricLine(begin, (end - begin).coerceAtLeast(0), text, part.words,
                part.translation.toString().trim().ifBlank { null }, voice) to part.background
        }.sortedWith(compareBy({ it.first.startMs }, { it.second }))
        val lines = timed.map { it.first }
        val backing = timed.indices.filterTo(mutableSetOf()) { timed[it].second }
        val speakers = lines.indices.filterNot(backing::contains).mapNotNull { lines[it].speaker }
            .filterNot(LyricsParser::isEnsembleSpeaker).distinct()
        return Lyrics(lines, lines.any { it.words.isNotEmpty() },
            if (speakers.size == 2) speakers[0] to speakers[1] else null, speakers, backingLines = backing)
    }
}
