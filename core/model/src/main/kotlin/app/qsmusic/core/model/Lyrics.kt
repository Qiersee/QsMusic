package app.qsmusic.core.model

data class LyricWord(
    val startMs: Long,
    val durationMs: Long,
    val text: String,
)

data class LyricLine(
    val startMs: Long,
    val durationMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    val translation: String? = null,

    val speaker: String? = null,
) {
    val endMs: Long get() = startMs + durationMs
}

data class Lyrics(
    val lines: List<LyricLine>,
    val isWordSynced: Boolean,

    val duetSpeakers: Pair<String, String>? = null,

    val speakers: List<String> = emptyList(),

    val source: Source? = null,
    val backingLines: Set<Int> = emptySet(),
    val untimed: Boolean = false,
) {

    fun indexAt(positionMs: Long): Int {
        if (untimed) return -1
        var low = 0
        var high = lines.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (lines[middle].startMs <= positionMs) low = middle + 1 else high = middle
        }
        return low - 1
    }

    /** Single-line surfaces prefer the lead while its harmony overlaps. */
    fun leadIndexAt(positionMs: Long): Int {
        val current = indexAt(positionMs)
        if (current !in backingLines) return current
        var lead = current - 1
        while (lead in backingLines) lead--
        val line = lines.getOrNull(lead) ?: return current
        val end = line.words.maxOfOrNull { it.startMs + it.durationMs } ?: line.endMs
        return if (end > positionMs || line.startMs == lines[current].startMs && line.durationMs == 0L)
            lead else current
    }

    companion object {
        val Empty = Lyrics(emptyList(), false)
    }
}

object LyricsParser {
    private val lrcTime = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val yrcLine = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val yrcWord = Regex("""\((\d+),(\d+),\d+\)([^(]*)""")

    private val colonSpeaker = Regex("""^\s*([^\s:：\[\]［］【】，。！？,.!?]{1,14}(?:\s+[^\s:：\[\]［］【】，。！？,.!?]{1,10})?)\s*[:：]\s*(.+)$""")
    private val bracketSpeaker = Regex("""^\s*[\[\［【]\s*([^\]\］】]{1,14})\s*[\]\］】]\s*[:：]?\s*(.+)$""")

    private val creditPrefixes = setOf(
        "作词", "作曲", "编曲", "制作", "制作人", "混音", "混音师", "录音", "录音师", "录音室",
        "吉他", "贝斯", "鼓", "和声", "和音", "母带", "母带处理", "监制", "出品", "出品人",
        "发行", "统筹", "企划", "词", "曲", "唱", "演唱", "原唱", "翻唱", "演奏", "弦乐",
        "钢琴", "键盘", "配唱", "声乐指导", "音乐总监", "视觉", "封面", "文案", "推广",
        "op", "sp", "lyricist", "lyrics", "composer", "arranger", "producer", "mix",
        "mixing", "mastering", "vocal", "vocals", "guitar", "bass", "drums", "piano", "strings",
    )

    private val sectionTags = setOf(
        "verse", "verse 1", "verse 2", "verse 3", "chorus", "pre-chorus", "post-chorus",
        "bridge", "intro", "outro", "hook", "solo", "instrumental", "interlude", "rap",
        "主歌", "副歌", "间奏", "尾奏", "前奏", "桥段", "独奏", "纯音乐",
    )

    private val narrativeBlacklist = setOf(
        "我说", "你说", "他说", "她说", "我想", "你想", "他想", "她想", "问", "答",
        "注", "例如", "比如", "因为", "所以", "如果", "但是", "可是", "提示", "时间", "地点",
        "http", "https",
    )

    private val ensembleKeywords = setOf("合", "合唱", "齐唱", "男女合", "男/女合", "all", "both", "together", "chorus")

    fun isEnsembleSpeaker(name: String): Boolean = name.trim().lowercase() in ensembleKeywords

    fun fromNetease(lrc: String?, yrc: String?, translation: String?): Lyrics {
        val translations = translation?.let { parseLrc(it) }.orEmpty().associate { it.startMs to it.text }
        val yrcLines = yrc?.let { parseYrc(it) }.orEmpty()
        val base = yrcLines.ifEmpty { parseLrc(lrc.orEmpty()) }
        val withTranslation = base.map { line ->
            val t = translations[line.startMs] ?: translations.entries
                .firstOrNull { kotlin.math.abs(it.key - line.startMs) < 600 }?.value
            line.copy(translation = t?.takeIf { it.isNotBlank() })
        }
        return extractSpeakers(withTranslation, isWordSynced = yrcLines.isNotEmpty())
    }

    internal fun extractSpeakers(lines: List<LyricLine>, isWordSynced: Boolean): Lyrics {
        data class Parsed(val speaker: String, val body: String, val prefixLen: Int)

        val matches = arrayOfNulls<Parsed>(lines.size)
        for (i in lines.indices) {
            val raw = lines[i].text
            val bracket = bracketSpeaker.find(raw)
            if (bracket != null) {
                val tag = bracket.groupValues[1].trim()
                val body = bracket.groupValues[2].trim()
                if (isValidSpeaker(tag, fromBracket = true) && body.isNotEmpty()) {
                    val bodyStart = raw.indexOf(body, startIndex = bracket.groups[1]!!.range.last + 1).coerceAtLeast(0)
                    matches[i] = Parsed(tag, body, bodyStart)
                    continue
                }
            }
            val colon = colonSpeaker.find(raw)
            if (colon != null) {
                val tag = colon.groupValues[1].trim()
                val body = colon.groupValues[2].trim()
                if (isValidSpeaker(tag, fromBracket = false) && body.isNotEmpty()) {
                    val bodyStart = raw.indexOf(body, startIndex = colon.groups[1]!!.range.last + 1).coerceAtLeast(0)
                    matches[i] = Parsed(tag, body, bodyStart)
                }
            }
        }

        val hitCount = matches.count { it != null }
        val mainSpeakers = LinkedHashSet<String>()
        matches.filterNotNull().forEach { p ->
            if (!isEnsembleSpeaker(p.speaker)) mainSpeakers += p.speaker
        }

        if (mainSpeakers.size < 2 && hitCount < 3) {
            return Lyrics(lines, isWordSynced = isWordSynced)
        }

        val cleaned = lines.mapIndexed { i, line ->
            val m = matches[i] ?: return@mapIndexed line
            val strippedWords = if (line.words.isNotEmpty()) stripWordPrefix(line.words, m.prefixLen) else emptyList()
            line.copy(
                text = m.body,
                words = strippedWords,
                speaker = m.speaker,
            )
        }
        val speakerList = mainSpeakers.toList()
        val duet = if (speakerList.size == 2) speakerList[0] to speakerList[1] else null
        return Lyrics(
            lines = cleaned,
            isWordSynced = isWordSynced,
            duetSpeakers = duet,
            speakers = speakerList,
        )
    }

    private fun isValidSpeaker(tag: String, fromBracket: Boolean): Boolean {
        if (tag.isBlank() || tag.length > 14) return false
        val low = tag.lowercase()
        if (low.all { it.isDigit() || it == ':' || it == '.' || it == '-' }) return false
        if (low in creditPrefixes) return false
        if (fromBracket && low in sectionTags) return false
        if (!fromBracket && low in narrativeBlacklist) return false

        if (tag.any { it in "，。！？,.!?;；\"“”" }) return false
        return true
    }

    private fun stripWordPrefix(words: List<LyricWord>, charsToSkip: Int): List<LyricWord> {
        if (charsToSkip <= 0) return words
        var remaining = charsToSkip
        val out = ArrayList<LyricWord>(words.size)
        for (w in words) {
            if (remaining <= 0) {
                out += w
            } else if (w.text.length <= remaining) {
                remaining -= w.text.length
            } else {
                val tail = w.text.substring(remaining).trimStart()
                remaining = 0
                if (tail.isNotEmpty()) out += w.copy(text = tail)
            }
        }
        return out
    }

    fun parseLrc(text: String): List<LyricLine> {
        val entries = mutableListOf<Pair<Long, String>>()
        text.lineSequence().forEach { raw ->
            val times = lrcTime.findAll(raw).toList()
            if (times.isEmpty()) return@forEach
            val content = raw.substring(times.last().range.last + 1).trim()
            times.forEach { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fraction = m.groupValues[3]
                val ms = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100
                    2 -> fraction.toLong() * 10
                    else -> fraction.take(3).toLong()
                }
                entries += (min * 60_000 + sec * 1000 + ms) to content
            }
        }
        val sorted = entries.sortedBy { it.first }.filter { it.second.isNotBlank() }
        return sorted.mapIndexed { i, (start, content) ->
            val next = sorted.getOrNull(i + 1)?.first ?: (start + 5_000)
            LyricLine(startMs = start, durationMs = next - start, text = content)
        }
    }

    fun parseYrc(text: String): List<LyricLine> =
        text.lineSequence().mapNotNull { raw ->
            val m = yrcLine.find(raw.trim()) ?: return@mapNotNull null
            val words = yrcWord.findAll(m.groupValues[3]).map { w ->
                LyricWord(w.groupValues[1].toLong(), w.groupValues[2].toLong(), w.groupValues[3])
            }.toList()
            val content = words.joinToString("") { it.text }.trim()
            if (content.isEmpty()) return@mapNotNull null
            LyricLine(
                startMs = m.groupValues[1].toLong(),
                durationMs = m.groupValues[2].toLong(),
                text = content,
                words = words,
            )
        }.sortedBy { it.startMs }.toList()
}
