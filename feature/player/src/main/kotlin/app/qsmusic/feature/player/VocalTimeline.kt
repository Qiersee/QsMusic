package app.qsmusic.feature.player

import app.qsmusic.core.model.LyricAlignment
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.LyricsParser
import java.util.TreeSet

/** One row can be singing even while another row owns the scroll anchor. */
internal data class VocalCue(
    val atMs: Long,
    val endMs: Long,
    val line: LyricLine?,
    val align: LyricAlignment,
    val backing: Boolean = false,
    val label: String? = null,
) {
    fun singing(time: Long) = time >= atMs && time < endMs
}

internal class VocalTimeline(lyrics: Lyrics, alignment: LyricAlignment) {
    val rows = buildCues(lyrics, alignment)
    val stacked = BooleanArray(rows.size)
    private val edges: LongArray
    private val anchors: IntArray
    private val highlights: IntArray

    init {
        var longest = -1
        for ((i, row) in rows.withIndex()) {
            if (row.line == null) continue
            if (longest >= 0 && minOf(row.endMs, rows[longest].endMs) - row.atMs > 240L) {
                stacked[longest] = true
                stacked[i] = true
            }
            if (longest < 0 || row.endMs > rows[longest].endMs) longest = i
        }
        // Precompute focus changes once. A long harmony cannot pin subsequent lead vocals offscreen.
        // Avoid two boxed timestamps and a temporary list per row on long lyrics.
        val times = LongArray(rows.size * 2)
        rows.forEachIndexed { i, row ->
            times[2 * i] = row.atMs
            times[2 * i + 1] = row.endMs
        }
        times.sort()
        var unique = 0
        for (time in times) {
            if (unique == 0 || times[unique - 1] != time) times[unique++] = time
        }
        edges = if (unique == times.size) times else times.copyOf(unique)
        anchors = IntArray(edges.size)
        highlights = IntArray(edges.size)
        val ends = rows.indices.sortedBy { rows[it].endMs }
        val leads = TreeSet<Int>()
        val backing = TreeSet<Int>()
        var starting = 0
        var ending = 0
        var anchor = -1
        var highlight = -1
        for ((i, t) in edges.withIndex()) {
            while (ending < ends.size && rows[ends[ending]].endMs <= t) {
                val row = ends[ending++]
                leads.remove(row)
                backing.remove(row)
            }
            while (starting < rows.size && rows[starting].atMs <= t) {
                val row = starting++
                if (rows[row].backing) backing.add(row) else leads.add(row)
            }
            if (leads.isNotEmpty()) {
                val first = leads.first()
                // Slightly overlapping timestamps are common at ordinary line transitions.
                val next = if (leads.size > 1 && rows[first].endMs - t < 240 &&
                    rows[first].atMs != rows[leads.last()].atMs) leads.higher(first) else first
                // Keep two singing leads together, but advance when the next phrase arrives.
                val recent = if (leads.size > 2) leads.lower(leads.last()) else first
                highlight = maxOf(next, recent)
            } else if (backing.isNotEmpty()) {
                highlight = backing.last()
            }
            anchor = maxOf(anchor, highlight)
            anchors[i] = anchor
            highlights[i] = highlight
        }
    }

    // Every cue starts and ends on an edge. Between two edges all active flags are constant.
    fun intervalAt(time: Long): Int = edges.lyricIndexAt(time)
    fun anchorIn(interval: Int): Int = anchors.getOrElse(interval) { -1 }
    fun highlightIn(interval: Int): Int = highlights.getOrElse(interval) { -1 }
    fun singingIn(row: Int, interval: Int): Boolean =
        interval in edges.indices && rows[row].singing(edges[interval])

    fun anchorAt(time: Long): Int = anchorIn(intervalAt(time))
    fun highlightAt(time: Long): Int = highlightIn(intervalAt(time))
}

private val unnamedAgent = Regex("v[0-9]+", RegexOption.IGNORE_CASE)

private fun buildCues(lyrics: Lyrics, alignment: LyricAlignment): List<VocalCue> {
    val lines = lyrics.lines
    if (lines.isEmpty()) return emptyList()
    val duet = lyrics.duetSpeakers
    val out = ArrayList<VocalCue>(lines.size + 4)
    val first = lines.first().startMs
    if (first >= 4_000) out.add(VocalCue(0, first, null, alignment))
    var side = if (duet == null) alignment else LyricAlignment.Start
    var lastSpeaker: String? = null
    var lastEnd = 0L
    var next = 0
    for ((i, line) in lines.withIndex()) {
        val start = line.startMs
        if (start !in 0L..Long.MAX_VALUE - 86_400_000L) continue
        if (i > 0 && start - lastEnd >= 6_000L) {
            out.add(VocalCue(lastEnd + 220, start, null, side))
            lastSpeaker = null
        }
        while (next < lines.size && lines[next].startMs <= start) next++
        val following = lines.getOrNull(next)?.startMs
        val wordEnd = line.words.maxOfOrNull { w ->
            if (w.startMs in start..start + 86_400_000 && w.durationMs in 0..86_400_000)
                w.startMs + w.durationMs else start
        } ?: start
        val declared = start + line.durationMs.coerceIn(0L, 86_400_000L)
        val end = when {
            wordEnd > start -> wordEnd
            declared > start -> declared
            else -> following ?: (start + 5_000L)
        }.coerceAtLeast(start + 1)
        lastEnd = maxOf(end, lastEnd)
        val background = i in lyrics.backingLines
        val sp = line.speaker
        val direction = when {
            duet == null -> alignment
            sp == null -> side
            LyricsParser.isEnsembleSpeaker(sp) -> LyricAlignment.Center
            sp.equals(duet.first, true) -> LyricAlignment.Start
            sp.equals(duet.second, true) -> LyricAlignment.End
            else -> side
        }
        val label = sp?.takeIf { !background && it != lastSpeaker && !unnamedAgent.matches(it) }
        if (!background) {
            if (sp != null) lastSpeaker = sp
            if (direction != LyricAlignment.Center || duet == null) side = direction
        }
        out.add(VocalCue(start, end, line, direction, background, label))
    }
    return out
}

/** A wrapped phrase keeps one seek timestamp. Only scroll within it when it exceeds the viewport. */
internal class VocalWrap(
    private val starts: LongArray,
    private val tops: IntArray,
) {
    fun offset(timeMs: Long, space: Int): Int {
        val room = space.coerceAtLeast(1)
        if (tops.last() <= room || starts.size < 2) return 0
        val row = starts.lyricIndexAt(timeMs).coerceAtLeast(0)
        if (row == 0) return 0
        val leading = ((room - (tops[row + 1] - tops[row])) / 3).coerceAtLeast(0)
        return (tops[row] - leading).coerceIn(0, tops.last() - room)
    }
}
