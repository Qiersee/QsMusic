package app.qsmusic.core.data.alignment.neri

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin port of `cwuom/neri-lyric-alignment` v3 CTC Viterbi + Forward-Backward onset
 * refinement + offset voting + dual-model cross-verification + voicing end-frame detection.
 */
internal object NeriCtcAligner {
    const val SCORE_FPS = 50
    const val FRAME_MS = 1000 / SCORE_FPS // 20 ms
    const val SYMBOL_COUNT = 127 // 0 = blank, 1..126 = phonetic symbols; column 127 = voicing logit
    const val SCORE_COLUMNS = 128

    private const val SCORE_STEP = 1.0f / 1024f
    private const val LOWEST_LOG_PROB = -7.0f
    private const val FOREIGN_VOICE_COST = 1.0f
    private const val HINT_SLACK_FRAMES = 15
    private const val HINT_FRAME_COST = 0.5f
    private const val MAX_HINT_COST = 10.0f

    private const val SKIPPED_ASIDE_COST = 16.0f
    private const val MISSING_LINE_COST = 30.0f
    private const val MISSING_SYMBOL_COST = 4.0f
    private const val PAUSE_FRAMES = 35
    private const val PAUSE_FRAME_COST = 0.1f
    private const val HEARD_BLANK = 0.5f
    private const val MAX_BACKTRACK_BYTES = 12 * 1024 * 1024
    private const val MAX_CELLS = 1L shl 30
    private const val DETOUR_STEP = 3

    // Song-level confidence & offset constants
    private const val TRUSTED = 0.08f
    private const val PLAUSIBLE = 0.03f
    private const val MAX_PLAUSIBLE_RUN = 3
    private const val MIN_MUMBLED = 0.02f
    private const val TOUCHING_FRAMES = SCORE_FPS / 10
    private const val OFFSET_SPREAD_MS = 500
    private const val MIN_OFFSET_VOTES = 5
    private const val MIN_OFFSET_SHARE = 0.4
    private const val MIN_JUMP_MS = 2000
    private const val MIN_JUMP_VOTES = 4
    private const val MIN_JUMP_GAIN = 1.15
    private const val CORROBORATED_FRAMES = 2 * SCORE_FPS / 5
    private const val CORROBORATED = 0.015f
    private const val CORROBORATED_BY_ALL = 0.005f
    private const val SONG_EVIDENCE = 1.35
    private const val AGREED_FRAMES = SCORE_FPS
    private const val DETACHED_FRAMES = 2 * SCORE_FPS
    private const val OPENING_FRAMES = 7 * SCORE_FPS / 10
    private const val OPENING_PREFERENCE = 0.2f
    private const val MIN_OPENING_CONFIDENCE = 0.005f
    private const val RELEASE_MS = 300
    private const val QUIET_THRESHOLD = 20.0f
    private const val SEAMLESS_FRAMES = SCORE_FPS / 10

    // Word-level Forward-Backward settling constants
    private const val LEAD_FRAMES = 10
    private const val TAIL_FRAMES = 25
    private const val REACH_FRAMES = 10
    private const val MAX_WORD_CELLS = 1 shl 19

    class FrameScores(
        val values: ShortArray,
        val frames: Int,
        val symbols: Int = SYMBOL_COUNT,
        val voicing: FloatArray? = null,
    ) {
        fun raw(frame: Int, symbol: Int): Int = values[frame * symbols + symbol].toInt() and 0xFFFF
        fun at(frame: Int, symbol: Int): Float = -SCORE_STEP * raw(frame, symbol)
    }

    class NeriLyrics(
        val symbols: IntArray,
        val unitEnds: IntArray,
        val lineEnds: IntArray,
        val asides: BooleanArray = BooleanArray(0),
    ) {
        val units: Int get() = unitEnds.size
        val lines: Int get() = lineEnds.size
        fun aside(unit: Int): Boolean = asides.isNotEmpty() && asides[unit]
        fun firstSymbol(unit: Int): Int = if (unit == 0) 0 else unitEnds[unit - 1]
        fun firstUnit(line: Int): Int = if (line == 0) 0 else lineEnds[line - 1]
        fun symbolCount(line: Int): Int = unitEnds[lineEnds[line] - 1] - firstSymbol(firstUnit(line))

        fun valid(symbolKinds: Int): Boolean {
            if (unitEnds.isEmpty() || lineEnds.isEmpty()) return false
            var p = 0
            for (e in unitEnds) { if (e <= p) return false; p = e }
            if (p != symbols.size) return false
            p = 0
            for (e in lineEnds) { if (e <= p) return false; p = e }
            if (p != unitEnds.size) return false
            if (asides.isNotEmpty() && asides.size != unitEnds.size) return false
            for (s in symbols) if (s <= 0 || s >= symbolKinds) return false
            if (asides.isNotEmpty()) {
                for (l in 0 until lines) {
                    var anyNonAside = false
                    for (u in firstUnit(l) until lineEnds[l]) {
                        if (!asides[u]) { anyNonAside = true; break }
                    }
                    if (!anyNonAside) return false
                }
            }
            return true
        }
    }

    class Span(var first: Int = -1, var last: Int = -1, var evidence: Float = 0f)

    data class LineHint(val frame: Int, val otherFrame: Int = frame) {
        fun distance(from: Int): Int = min(abs(from - frame), abs(from - otherFrame))
        fun cost(from: Int): Float = min(HINT_FRAME_COST * max(distance(from) - HINT_SLACK_FRAMES, 0), MAX_HINT_COST)
    }

    data class LineRules(val mayBeMissing: Boolean = false, val hints: List<LineHint> = emptyList())

    class SongTiming(
        val startMs: IntArray,
        val endMs: IntArray,
        val confidence: FloatArray,
        val trusted: BooleanArray,
        val offsetMs: Int?,
    )

    /** Packs `[frameCount, stride]` float logits into quantized log-softmax [packed] + [voicing]. */
    fun packWindowScores(
        src: FloatBuffer,
        srcFrameOffset: Int,
        dstFrameOffset: Int,
        frameCount: Int,
        symbols: Int,
        stride: Int,
        packed: ShortArray,
        voicing: FloatArray?,
    ) {
        val row = FloatArray(stride)
        for (f in 0 until frameCount) {
            val sPos = (srcFrameOffset + f) * stride
            src.position(sPos)
            src.get(row, 0, stride)
            var top = Float.NEGATIVE_INFINITY
            for (s in 0 until symbols) if (row[s] > top) top = row[s]
            var sum = 0.0
            for (s in 0 until symbols) sum += exp((row[s] - top).toDouble())
            val total = top + ln(sum).toFloat()
            val outBase = (dstFrameOffset + f) * symbols
            for (s in 0 until symbols) {
                val steps = (total - row[s]) / SCORE_STEP + 0.5f
                val u = if (steps < 65535f) max(steps, 0f).toInt() else 65535
                packed[outBase + s] = u.toShort()
            }
            if (voicing != null && stride > symbols) {
                val v = row[symbols]
                voicing[dstFrameOffset + f] = if (v.isFinite()) v else 0f
            }
        }
    }

    private class Entrance(val state: Int, val hint: LineHint)
    private class Detour(val from: Int, val to: Int, val cost: Float, val entrance: Int = -1)

    private class StateChain {
        val column = ArrayList<Int>()
        val unit = ArrayList<Int>()
        val skipCost = ArrayList<Float>()
        val entrances = ArrayList<Entrance>()
        val detours = ArrayList<Detour>()

        fun add(source: Int, previousOptional: Boolean, owner: Int) {
            column.add(source)
            skipCost.add(if (previousOptional) 0f else Float.NEGATIVE_INFINITY)
            unit.add(owner)
        }

        val size: Int get() = column.size
        fun detourInto(state: Int): Int = detours.first { it.to == state }.from
    }

    private fun buildChain(lyrics: NeriLyrics, rules: LineRules, foreignVoice: Int): StateChain {
        val pause = foreignVoice + 1
        val chain = StateChain()
        chain.add(foreignVoice, false, -1)
        fun landAfterAsides(before: Int) {
            val blank = chain.size - 2
            chain.detours.add(Detour(before, blank, SKIPPED_ASIDE_COST))
            if (chain.column[blank + 1] != chain.column[before]) {
                chain.detours.add(Detour(before, blank + 1, SKIPPED_ASIDE_COST))
            }
        }
        for (line in 0 until lyrics.lines) {
            var previous = -1
            var beforeAsides = -1
            val beforeLine = chain.size - 1
            if (rules.hints.isNotEmpty()) {
                chain.entrances.add(Entrance(beforeLine + 2, rules.hints[line]))
            }
            for (unit in lyrics.firstUnit(line) until lyrics.lineEnds[line]) {
                if (lyrics.aside(unit) && beforeAsides < 0) beforeAsides = chain.size - 1
                for (i in lyrics.firstSymbol(unit) until lyrics.unitEnds[unit]) {
                    val sym = lyrics.symbols[i]
                    chain.add(if (previous < 0) 0 else pause, false, -1)
                    chain.add(sym, sym != previous, unit)
                    previous = sym
                    if (beforeAsides >= 0 && !lyrics.aside(unit)) {
                        if (beforeAsides == beforeLine && rules.hints.isNotEmpty()) {
                            chain.detours.add(Detour(beforeLine + 1, chain.size - 1, SKIPPED_ASIDE_COST, line))
                        } else {
                            landAfterAsides(beforeAsides)
                        }
                        beforeAsides = -1
                    }
                }
            }
            chain.add(0, false, -1)
            if (beforeAsides >= 0) chain.detours.add(Detour(beforeAsides, chain.size - 1, SKIPPED_ASIDE_COST))
            chain.add(foreignVoice, true, -1)
            if (rules.mayBeMissing) {
                val syms = lyrics.symbolCount(line).toFloat()
                chain.detours.add(Detour(beforeLine, chain.size - 1, MISSING_LINE_COST + MISSING_SYMBOL_COST * syms))
            }
        }
        return chain
    }

    private fun quietFrames(scores: FrameScores, firstFrame: Int, frames: Int): BooleanArray {
        val limit = -ln(HEARD_BLANK) / SCORE_STEP
        val quiet = BooleanArray(frames) { true }
        var clearedTo = 0
        for (t in 0 until frames) {
            if (scores.raw(firstFrame + t, 0).toFloat() > limit) {
                val end = min(t + PAUSE_FRAMES + 1, frames)
                val start = max(clearedTo, t - PAUSE_FRAMES)
                for (k in start until end) quiet[k] = false
                clearedTo = end
            }
        }
        return quiet
    }

    private class Backtrack(frames: Int, states: Int) {
        private val stride = (states + 3) / 4
        private val bits = ByteArray(stride * frames)

        fun store(frame: Int, steps: ByteArray) {
            val base = stride * frame
            for (i in 0 until stride) {
                val s4 = i * 4
                val b = (steps[s4].toInt() and 3) or
                    ((steps[s4 + 1].toInt() and 3) shl 2) or
                    ((steps[s4 + 2].toInt() and 3) shl 4) or
                    ((steps[s4 + 3].toInt() and 3) shl 6)
                bits[base + i] = b.toByte()
            }
        }

        fun step(frame: Int, state: Int): Int =
            ((bits[stride * frame + (state ushr 2)].toInt() and 0xFF) ushr ((state and 3) * 2)) and 3

        companion object {
            fun framesThatFit(states: Int): Int = max(MAX_BACKTRACK_BYTES / ((states + 3) / 4), 1)
        }
    }

    private class Search(
        private val scores: FrameScores,
        private val chain: StateChain,
        private val firstFrame: Int,
        private val quiet: BooleanArray,
    ) {
        private val states = chain.size
        private val colArr = IntArray(states) { chain.column[it] }
        private val skipArr = FloatArray(states) { chain.skipCost[it] }
        private var bufA = FloatArray(states + 2) { Float.NEGATIVE_INFINITY }
        private var bufB = FloatArray(states + 2) { Float.NEGATIVE_INFINITY }
        private val emission = FloatArray(states)
        private val row = FloatArray(scores.symbols + 2)
        val steps = ByteArray(((states + 3) / 4) * 4)

        fun start() {
            bufA.fill(Float.NEGATIVE_INFINITY)
            loadEmission(0)
            bufA[2] = emission[0]
            bufA[3] = emission[1]
            bufA[4] = emission[2]
        }

        fun save(): FloatArray = bufA.copyOfRange(2, 2 + states)
        fun restore(saved: FloatArray) { System.arraycopy(saved, 0, bufA, 2, states) }

        fun advanceTo(frame: Int): ByteArray {
            loadEmission(frame)
            val prev = bufA
            val cur = bufB
            val em = emission
            val sk = skipArr
            val st = steps
            for (s in 0 until states) {
                val pIdx = s + 2
                val stay = prev[pIdx]
                val next = prev[pIdx - 1]
                val skip = prev[pIdx - 2] + sk[s]
                val better: Float
                val bestStep: Int
                if (next > stay) { better = next; bestStep = 1 } else { better = stay; bestStep = 0 }
                if (skip > better) {
                    cur[pIdx] = skip + em[s]
                    st[s] = 2
                } else {
                    cur[pIdx] = better + em[s]
                    st[s] = bestStep.toByte()
                }
            }
            for (ent in chain.entrances) {
                val s = ent.state
                val pIdx = s + 2
                val entering = ent.hint.cost(firstFrame + frame)
                val stay = prev[pIdx]
                val next = prev[pIdx - 1] - entering
                val skip = prev[pIdx - 2] + sk[s] - entering
                val better: Float
                val bestStep: Int
                if (next > stay) { better = next; bestStep = 1 } else { better = stay; bestStep = 0 }
                if (skip > better) {
                    cur[pIdx] = skip + em[s]
                    st[s] = 2
                } else {
                    cur[pIdx] = better + em[s]
                    st[s] = bestStep.toByte()
                }
            }
            for (way in chain.detours) {
                val late = if (way.entrance < 0) 0f else chain.entrances[way.entrance].hint.cost(firstFrame + frame)
                val sc = prev[way.from + 2] - way.cost - late + em[way.to]
                if (sc > cur[way.to + 2]) {
                    cur[way.to + 2] = sc
                    st[way.to] = DETOUR_STEP.toByte()
                }
            }
            val tmp = bufA; bufA = bufB; bufB = tmp
            return st
        }

        fun finalState(): Int {
            var bestIdx = states - 3
            var bestVal = bufA[bestIdx + 2]
            for (s in (states - 2) until states) {
                if (bufA[s + 2] > bestVal) { bestVal = bufA[s + 2]; bestIdx = s }
            }
            return if (bestVal.isFinite()) bestIdx else -1
        }

        private fun loadEmission(frame: Int) {
            val base = (firstFrame + frame) * scores.symbols
            val vals = scores.values
            var best = Int.MAX_VALUE
            for (s in 0 until scores.symbols) {
                val v = vals[base + s].toInt() and 0xFFFF
                if (v < best) best = v
            }
            for (s in 0 until scores.symbols) {
                val v = vals[base + s].toInt() and 0xFFFF
                row[s] = SCORE_STEP * (best - v).toFloat()
            }
            row[scores.symbols] = -FOREIGN_VOICE_COST
            row[scores.symbols + 1] = row[0] - if (quiet[frame]) PAUSE_FRAME_COST else 0f
            for (s in 0 until states) emission[s] = row[colArr[s]]
        }
    }

    fun alignLines(
        scores: FrameScores,
        lyrics: NeriLyrics,
        firstFrame: Int,
        endFrame: Int,
        rules: LineRules,
    ): Array<Span>? {
        val chain = buildChain(lyrics, rules, scores.symbols)
        val frames = endFrame - firstFrame
        if (frames <= 0 || chain.size < 3 || frames.toLong() * chain.size > MAX_CELLS) return null

        val search = Search(scores, chain, firstFrame, quietFrames(scores, firstFrame, frames))
        val blockFrames = min(Backtrack.framesThatFit(chain.size), frames)
        val backtrack = Backtrack(blockFrames, chain.size)
        val saved = ArrayList<FloatArray>()
        search.start()
        for (frame in 1 until frames) {
            if (frame % blockFrames == 0) saved.add(search.save())
            backtrack.store(frame % blockFrames, search.advanceTo(frame))
        }
        var state = search.finalState()
        if (state < 0) return null
        var blockStart = ((frames - 1) / blockFrames) * blockFrames

        fun replay(start: Int) {
            if (start == 0) search.start() else search.restore(saved[start / blockFrames - 1])
            for (f in max(start, 1) until (start + blockFrames)) {
                backtrack.store(f - start, search.advanceTo(f))
            }
            blockStart = start
        }

        val spans = Array(lyrics.units) { Span() }
        var heard = LOWEST_LOG_PROB
        for (t in frames - 1 downTo 0) {
            val curState = state
            val back = if (t > 0) {
                if (t < blockStart) replay(blockStart - blockFrames)
                var b = backtrack.step(t - blockStart, state)
                if (b == DETOUR_STEP) b = state - chain.detourInto(state)
                state -= b
                b
            } else 0
            val u = chain.unit[curState]
            if (u >= 0) {
                val sp = spans[u]
                sp.first = firstFrame + t
                sp.last = max(sp.last, firstFrame + t)
                heard = max(heard, scores.at(firstFrame + t, chain.column[curState]))
                if (back > 0 || t == 0) {
                    sp.evidence += heard
                    heard = LOWEST_LOG_PROB
                }
            }
        }
        return spans
    }

    private fun lineConfidence(lyrics: NeriLyrics, line: Int, spans: Array<Span>): Float {
        var sum = 0f
        var count = 0
        for (u in lyrics.firstUnit(line) until lyrics.lineEnds[line]) {
            if (lyrics.aside(u)) continue
            if (spans[u].first < 0) return 0f
            sum += spans[u].evidence
            count += lyrics.unitEnds[u] - lyrics.firstSymbol(u)
        }
        return if (count == 0) 0f else exp(sum / count.toFloat())
    }

    private class Draft(val spans: Array<Span>, val confidence: FloatArray)
    private data class LineShape(val line: Int, val first: Int, val last: Int, val pace: Float)
    private data class MumbledLimits(val share: Float, val minPace: Float, val maxPace: Float)
    private data class OffsetVote(val offsetMs: Int, val votes: Int) {
        fun convincing(lines: Int) = votes >= max(MIN_OFFSET_VOTES.toDouble(), MIN_OFFSET_SHARE * lines)
    }
    private data class SongOffset(val beforeMs: Int, val afterMs: Int, val mainMs: Int)

    private val withoutLineTimes = MumbledLimits(0.4f, 0.55f, 2.4f)
    private val againstLineTimes = MumbledLimits(0.6f, 0.65f, 2.0f)

    private fun firstFrame(lyrics: NeriLyrics, draft: Draft, line: Int): Int {
        for (u in lyrics.firstUnit(line) until lyrics.lineEnds[line]) {
            if (draft.spans[u].first >= 0) return draft.spans[u].first
        }
        return -1
    }

    private fun openingFrame(lyrics: NeriLyrics, draft: Draft, line: Int): Int {
        var u = lyrics.firstUnit(line)
        while (u < lyrics.lineEnds[line] && lyrics.aside(u)) u++
        return if (u < lyrics.lineEnds[line]) draft.spans[u].first else -1
    }

    private fun attachOpening(scores: FrameScores, lyrics: NeriLyrics, line: Int, spans: Array<Span>) {
        val unit = lyrics.firstUnit(line)
        if (unit + 1 >= lyrics.lineEnds[line] || spans[unit].first < 0 ||
            spans[unit + 1].first - spans[unit].first < DETACHED_FRAMES
        ) return
        val opening = lyrics.symbols.copyOfRange(lyrics.firstSymbol(unit), lyrics.unitEnds[unit])
        val alone = NeriLyrics(opening, intArrayOf(opening.size), intArrayOf(1))
        val end = spans[unit + 1].first
        val moved = alignLines(scores, alone, max(end - OPENING_FRAMES, 0), end, LineRules()) ?: return
        val there = lineConfidence(alone, 0, moved)
        if (there >= MIN_OPENING_CONFIDENCE && there >= OPENING_PREFERENCE * lineConfidence(alone, 0, arrayOf(spans[unit]))) {
            spans[unit] = moved[0]
        }
    }

    private fun alignSong(scores: FrameScores, lyrics: NeriLyrics, rules: LineRules): Draft {
        val spans = alignLines(scores, lyrics, 0, scores.frames, rules)
            ?: return Draft(Array(lyrics.units) { Span() }, FloatArray(lyrics.lines))
        val conf = FloatArray(lyrics.lines)
        for (line in 0 until lyrics.lines) {
            attachOpening(scores, lyrics, line, spans)
            conf[line] = lineConfidence(lyrics, line, spans)
        }
        return Draft(spans, conf)
    }

    private fun sungLines(lyrics: NeriLyrics, draft: Draft): List<LineShape> {
        val out = ArrayList<LineShape>()
        for (line in 0 until lyrics.lines) {
            val first = firstFrame(lyrics, draft, line)
            if (first < 0) continue
            var last = first
            for (u in lyrics.firstUnit(line) until lyrics.lineEnds[line]) last = max(last, draft.spans[u].last)
            out.add(LineShape(line, first, last, (last - first + 1).toFloat() / lyrics.symbolCount(line).toFloat()))
        }
        return out
    }

    private fun median(values: FloatArray): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.copyOf()
        sorted.sort()
        return sorted[sorted.size / 2]
    }

    private fun trustedLines(confidence: FloatArray): BooleanArray {
        val n = confidence.size
        val trusted = BooleanArray(n) { confidence[it] >= TRUSTED }
        var i = 0
        while (i < n) {
            var end = i
            var plausible = true
            while (end < n && confidence[end] < TRUSTED) {
                plausible = plausible && confidence[end] >= PLAUSIBLE
                end++
            }
            if (plausible && i > 0 && end < n && end - i <= MAX_PLAUSIBLE_RUN) {
                for (k in i until end) trusted[k] = true
            }
            i = max(end, i + 1)
        }
        return trusted
    }

    private fun trustMumbled(lyrics: NeriLyrics, draft: Draft, limits: MumbledLimits, trusted: BooleanArray) {
        val sung = sungLines(lyrics, draft)
        val usual = median(draft.confidence)
        val enough = max(MIN_MUMBLED, limits.share * usual)
        val paces = sung.filter { draft.confidence[it.line] >= usual }.map { it.pace }.toFloatArray()
        if (paces.isEmpty()) return
        val pace = median(paces)
        fun touches(idx: Int) = idx > 0 && idx < sung.size && sung[idx].first - sung[idx - 1].last <= TOUCHING_FRAMES
        for (i in sung.indices) {
            val steady = sung[i].pace in (limits.minPace * pace)..(limits.maxPace * pace)
            val squeezed = touches(i) && touches(i + 1)
            if (draft.confidence[sung[i].line] >= enough && steady && !squeezed) {
                trusted[sung[i].line] = true
            }
        }
    }

    private fun resemblance(scores: FrameScores, lyrics: NeriLyrics, spans: Array<Span>): Double {
        var sum = 0.0
        var count = 0
        for (u in 0 until lyrics.units) {
            if (lyrics.aside(u)) continue
            for (i in lyrics.firstSymbol(u) until lyrics.unitEnds[u]) {
                var best = LOWEST_LOG_PROB
                val fStart = max(spans[u].first, 0)
                for (f in fStart..spans[u].last) best = max(best, scores.at(f, lyrics.symbols[i]))
                sum += best
                count++
            }
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun reversedLyrics(lyrics: NeriLyrics): NeriLyrics {
        fun flip(ends: IntArray): IntArray {
            val out = IntArray(ends.size)
            val last = ends.last()
            for (i in 0 until ends.size - 1) out[i] = last - ends[ends.size - 2 - i]
            out[ends.size - 1] = last
            return out
        }
        return NeriLyrics(
            lyrics.symbols.reversedArray(),
            flip(lyrics.unitEnds),
            flip(lyrics.lineEnds),
            lyrics.asides.reversedArray(),
        )
    }

    private fun belongsToSong(scores: FrameScores, lyrics: NeriLyrics): Boolean {
        val back = reversedLyrics(lyrics)
        val fwd = alignSong(scores, lyrics, LineRules())
        val rev = alignSong(scores, back, LineRules())
        val ev = resemblance(scores, lyrics, fwd.spans) - resemblance(scores, back, rev.spans)
        return ev >= ln(SONG_EVIDENCE)
    }

    private fun densest(shifts: List<Pair<Int, Int>>, firstLine: Int, endLine: Int): OffsetVote {
        val sorted = shifts.filter { it.first in firstLine until endLine }.map { it.second }.sorted()
        var bestStart = 0
        var bestCount = 0
        var end = 0
        for (start in sorted.indices) {
            while (end < sorted.size && sorted[end] - sorted[start] <= OFFSET_SPREAD_MS) end++
            if (end - start > bestCount) { bestCount = end - start; bestStart = start }
        }
        return OffsetVote(if (bestCount == 0) 0 else sorted[bestStart + bestCount / 2], bestCount)
    }

    private fun voteOffset(lyrics: NeriLyrics, draft: Draft, lineStartMs: IntArray): SongOffset? {
        val lines = lyrics.lines
        val shifts = sungLines(lyrics, draft).map { it.line to (it.first * FRAME_MS - lineStartMs[it.line]) }
        val whole = densest(shifts, 0, lines)
        val needed = max(whole.votes + MIN_JUMP_VOTES, ceil(MIN_JUMP_GAIN * whole.votes).toInt())
        var bestVotes = needed - 1
        var offset = if (whole.convincing(lines)) SongOffset(whole.offsetMs, whole.offsetMs, whole.offsetMs) else null
        val lastCut = if (needed <= lines) lines - MIN_OFFSET_VOTES else 0
        for (cut in MIN_OFFSET_VOTES..lastCut) {
            val before = densest(shifts, 0, cut)
            val after = densest(shifts, cut, lines)
            val jumped = before.convincing(cut) && after.convincing(lines - cut) &&
                abs(before.offsetMs - after.offsetMs) >= MIN_JUMP_MS
            if (jumped && before.votes + after.votes > bestVotes) {
                bestVotes = before.votes + after.votes
                offset = SongOffset(before.offsetMs, after.offsetMs, if (before.votes >= after.votes) before.offsetMs else after.offsetMs)
            }
        }
        return offset
    }

    private fun dropMisordered(lyrics: NeriLyrics, draft: Draft, trusted: BooleanArray) {
        val kept = ArrayList<Int>()
        for (line in 0 until lyrics.lines) {
            if (!trusted[line]) continue
            val start = firstFrame(lyrics, draft, line)
            val conflictIdx = kept.indexOfFirst { firstFrame(lyrics, draft, it) > start }
            if (conflictIdx >= 0) {
                var convincing = true
                for (k in conflictIdx until kept.size) {
                    if (draft.confidence[kept[k]] > draft.confidence[line]) { convincing = false; break }
                }
                if (!convincing) { trusted[line] = false; continue }
                for (k in conflictIdx until kept.size) trusted[kept[k]] = false
                while (kept.size > conflictIdx) kept.removeAt(kept.size - 1)
            }
            kept.add(line)
        }
    }

    // —— Forward-Backward word onset refinement (settleWords) ——
    private fun settleWords(scores: FrameScores, lyrics: NeriLyrics, hints: List<LineHint>, spans: Array<Span>) {
        data class Place(val line: Int, val first: Int, val last: Int)
        val places = ArrayList<Place>()
        for (line in 0 until lyrics.lines) {
            var first = -1; var last = -1
            for (u in lyrics.firstUnit(line) until lyrics.lineEnds[line]) {
                if (spans[u].first >= 0) {
                    if (first < 0) first = spans[u].first
                    last = spans[u].last
                }
            }
            if (first >= 0) places.add(Place(line, first, last))
        }

        var taken = 0
        for (i in places.indices) {
            val place = places[i]
            val prevEnd = if (i > 0) max(places[i - 1].last + 1, taken) else 0
            val begin = max(place.first - LEAD_FRAMES, min(prevEnd, place.first))
            var end = min(place.last + 1 + TAIL_FRAMES, scores.frames)
            if (i + 1 < places.size && places[i + 1].first > place.last) {
                end = min(end, places[i + 1].first)
            }
            val frames = end - begin
            if (frames <= 0) { taken = 0; continue }

            val colList = ArrayList<Int>()
            val skipList = ArrayList<Double>()
            val unitList = ArrayList<Int>()
            val onsetList = ArrayList<Int>()
            fun addState(col: Int, opt: Boolean) { colList.add(col); skipList.add(if (opt) 1.0 else 0.0) }
            addState(-1, false)
            var prevSym = -1
            for (u in lyrics.firstUnit(place.line) until lyrics.lineEnds[place.line]) {
                if (spans[u].first < 0) continue
                unitList.add(u)
                onsetList.add(colList.size + 1)
                for (k in lyrics.firstSymbol(u) until lyrics.unitEnds[u]) {
                    addState(0, false)
                    addState(lyrics.symbols[k], lyrics.symbols[k] != prevSym)
                    prevSym = lyrics.symbols[k]
                }
            }
            addState(0, false)
            addState(-1, true)
            val states = colList.size
            taken = 0
            if (unitList.isEmpty() || frames.toLong() * states > MAX_WORD_CELLS) continue

            val cols = IntArray(states) { colList[it] }
            val skips = DoubleArray(states) { skipList[it] }
            val onsets = IntArray(onsetList.size) { onsetList[it] }
            val hint = hints.getOrNull(place.line)
            val firstOnset = onsets[0]

            val punct = DoubleArray(frames) { f -> if (hint == null) 1.0 else exp(-hint.cost(begin + f).toDouble()) }
            val emission = DoubleArray(frames * states)
            for (f in 0 until frames) {
                val base = (begin + f) * scores.symbols
                var best = Int.MAX_VALUE
                for (s in 0 until scores.symbols) {
                    val v = scores.values[base + s].toInt() and 0xFFFF
                    if (v < best) best = v
                }
                val eBase = f * states
                for (s in 0 until states) {
                    val c = cols[s]
                    val cost = if (c < 0) FOREIGN_VOICE_COST else SCORE_STEP * ((scores.values[base + c].toInt() and 0xFFFF) - best)
                    emission[eBase + s] = exp(-cost.toDouble())
                }
            }

            val forward = DoubleArray(frames * states)
            val total = DoubleArray(frames)
            var ok = true
            for (f in 0 until frames) {
                val curOff = f * states
                val prevOff = (f - 1) * states
                var sum = 0.0
                for (s in 0 until states) {
                    val disc = if (s == firstOnset) punct[f] else 1.0
                    val ent = if (f == 0) {
                        if (s < 3) disc else 0.0
                    } else {
                        val arr = (if (s > 0) forward[prevOff + s - 1] else 0.0) +
                            (if (s > 1) skips[s] * forward[prevOff + s - 2] else 0.0)
                        arr * disc
                    }
                    val stay = if (f > 0) forward[prevOff + s] else 0.0
                    val v = (stay + ent) * emission[curOff + s]
                    forward[curOff + s] = v
                    sum += v
                }
                if (!(sum > 0.0)) { ok = false; break }
                for (s in 0 until states) forward[curOff + s] /= sum
                total[f] = sum
            }
            if (!ok) continue

            val chances = Array(onsets.size) { DoubleArray(frames) }
            var backward = DoubleArray(states + 2)
            var nextBack = DoubleArray(states + 2)
            for (s in (states - 3) until states) backward[s] = 1.0
            for (f in frames - 1 downTo 0) {
                val curOff = f * states
                val prevOff = (f - 1) * states
                var all = 0.0
                for (s in 0 until states) all += forward[curOff + s] * backward[s]
                all *= total[f]
                if (!(all > 0.0)) { ok = false; break }
                for (k in onsets.indices) {
                    val s = onsets[k]
                    val disc = if (s == firstOnset) punct[f] else 1.0
                    val ent = if (f == 0) {
                        if (s < 3) disc else 0.0
                    } else {
                        ((if (s > 0) forward[prevOff + s - 1] else 0.0) +
                            (if (s > 1) skips[s] * forward[prevOff + s - 2] else 0.0)) * disc
                    }
                    chances[k][f] = ent * emission[curOff + s] * backward[s] / all
                }
                var largest = 0.0
                for (s in 0 until states) {
                    var sum = emission[curOff + s] * backward[s]
                    if (s + 1 < states) {
                        val d1 = if (s + 1 == firstOnset) punct[f] else 1.0
                        sum += d1 * emission[curOff + s + 1] * backward[s + 1]
                    }
                    if (s + 2 < states) {
                        val d2 = if (s + 2 == firstOnset) punct[f] else 1.0
                        sum += d2 * skips[s + 2] * emission[curOff + s + 2] * backward[s + 2]
                    }
                    nextBack[s] = sum
                    if (sum > largest) largest = sum
                }
                if (largest > 0.0) for (s in 0 until states) nextBack[s] /= largest
                val tmp = backward; backward = nextBack; nextBack = tmp
            }
            if (!ok) continue

            val starts = IntArray(onsets.size) { k -> likeliestFrame(chances[k]) }
            for (k in 1 until starts.size) starts[k] = max(starts[k], starts[k - 1] + 1)
            var limit = frames - 1
            for (k in starts.size - 1 downTo 0) {
                starts[k] = min(starts[k], limit)
                limit = starts[k] - 1
            }
            for (k in starts.indices) {
                val sp = spans[unitList[k]]
                sp.first = begin + starts[k]
                sp.last = max(sp.last, sp.first)
            }
            taken = begin + starts.last() + 1
        }
    }

    private fun likeliestFrame(chance: DoubleArray): Int {
        val n = chance.size
        val before = DoubleArray(n + 1)
        for (i in 0 until n) before[i + 1] = before[i] + chance[i]
        var best = 0
        var bestMass = before[min(REACH_FRAMES + 1, n)] - before[0]
        for (c in 1 until n) {
            val m = before[min(c + REACH_FRAMES + 1, n)] - before[max(c - REACH_FRAMES, 0)]
            if (m > bestMass) { bestMass = m; best = c }
        }
        val from = max(best - REACH_FRAMES, 0)
        val to = min(best + REACH_FRAMES + 1, n)
        val middle = (before[from] + before[to]) * 0.5
        for (i in (from + 1)..to) {
            if (before[i] >= middle) return i - 1
        }
        return best
    }

    private fun lastVoicedFrame(voicing: FloatArray, span: Span, nextFrame: Int): Int {
        var total = 0f
        var best = 0f
        var end = span.first
        var f = span.first
        while (f < nextFrame && best - total <= QUIET_THRESHOLD) {
            total += voicing[f]
            if (total > best || f == span.last) {
                best = total
                end = f + 1
            }
            f++
        }
        return if (nextFrame - end < SEAMLESS_FRAMES) nextFrame else end
    }

    private fun endFrame(scores: FrameScores, span: Span, nextFrame: Int): Int {
        val end = if (scores.voicing != null) {
            lastVoicedFrame(scores.voicing, span, nextFrame)
        } else {
            min(span.last + 1 + RELEASE_MS / FRAME_MS, nextFrame)
        }
        return max(end, span.first + 1)
    }

    private fun writeTimes(scores: FrameScores, lyrics: NeriLyrics, draft: Draft, trusted: BooleanArray, offsetMs: Int?): SongTiming {
        val startMs = IntArray(lyrics.units) { -1 }
        val endMs = IntArray(lyrics.units) { -1 }
        var trustedStart = scores.frames * FRAME_MS
        var followingStart = trustedStart
        for (line in lyrics.lines - 1 downTo 0) {
            if (firstFrame(lyrics, draft, line) < 0) continue
            val first = lyrics.firstUnit(line)
            var maxUnitFirst = -1
            for (u in first until lyrics.lineEnds[line]) maxUnitFirst = max(maxUnitFirst, draft.spans[u].first)
            val limit = if (followingStart > maxUnitFirst * FRAME_MS) min(trustedStart, followingStart) else trustedStart
            var next = limit
            for (u in lyrics.lineEnds[line] - 1 downTo first) {
                val sp = draft.spans[u]
                if (sp.first < 0) continue
                startMs[u] = sp.first * FRAME_MS
                endMs[u] = endFrame(scores, sp, next / FRAME_MS) * FRAME_MS
                next = startMs[u]
            }
            // Place skipped asides
            for (u in first until lyrics.lineEnds[line]) {
                if (draft.spans[u].first >= 0) continue
                var sung = u
                while (sung < lyrics.lineEnds[line] && draft.spans[sung].first < 0) sung++
                val lim = if (sung < lyrics.lineEnds[line]) startMs[sung] else min(endMs[u - 1] + RELEASE_MS, limit)
                val st = if (u > first) min(endMs[u - 1], lim) else lim
                startMs[u] = st
                endMs[u] = max(min(st + RELEASE_MS, lim), st + FRAME_MS)
            }
            followingStart = startMs[first]
            if (trusted[line]) trustedStart = followingStart
        }
        return SongTiming(startMs, endMs, draft.confidence, trusted, offsetMs)
    }

    private fun timeHeard(scores: FrameScores, listeners: List<FrameScores>, lyrics: NeriLyrics, lineStartMs: IntArray): SongTiming {
        var rules = LineRules(mayBeMissing = true)
        var draft = alignSong(scores, lyrics, rules)
        val timed = lineStartMs.size == lyrics.lines
        val offset = if (timed) voteOffset(lyrics, draft, lineStartMs) else null
        if (offset != null) {
            val hints = lineStartMs.map { LineHint((it + offset.beforeMs) / FRAME_MS, (it + offset.afterMs) / FRAME_MS) }
            rules = LineRules(mayBeMissing = true, hints = hints)
            draft = alignSong(scores, lyrics, rules)
        }
        val agreed = if (listeners.isEmpty()) BooleanArray(0) else BooleanArray(lyrics.lines) { true }.also { ag ->
            for (alone in listeners) {
                val other = alignSong(alone, lyrics, rules)
                for (l in 0 until lyrics.lines) {
                    val there = openingFrame(lyrics, other, l)
                    if (there < 0 || abs(openingFrame(lyrics, draft, l) - there) > AGREED_FRAMES) ag[l] = false
                }
            }
        }
        val trusted = if (offset != null) {
            trustedLines(draft.confidence).also { tr ->
                for (sh in sungLines(lyrics, draft)) {
                    val corr = rules.hints[sh.line].distance(sh.first) <= CORROBORATED_FRAMES
                    val disputed = agreed.isNotEmpty() && !agreed[sh.line]
                    val enough = if (agreed.isEmpty() || disputed) CORROBORATED else CORROBORATED_BY_ALL
                    if (corr && draft.confidence[sh.line] >= enough) tr[sh.line] = true
                    else if (!corr && disputed) tr[sh.line] = false
                }
            }
        } else {
            if (!belongsToSong(scores, lyrics)) BooleanArray(lyrics.lines)
            else trustedLines(draft.confidence).also { tr ->
                trustMumbled(lyrics, draft, if (timed) againstLineTimes else withoutLineTimes, tr)
                if (agreed.isNotEmpty()) for (l in tr.indices) tr[l] = tr[l] && agreed[l]
            }
        }
        dropMisordered(lyrics, draft, trusted)
        settleWords(scores, lyrics, rules.hints, draft.spans)
        return writeTimes(scores, lyrics, draft, trusted, offset?.mainMs)
    }

    fun timeSong(scores: FrameScores, lyrics: NeriLyrics, lineStartMs: IntArray): SongTiming =
        timeHeard(scores, emptyList(), lyrics, lineStartMs)

    fun timeSongTwice(first: FrameScores, second: FrameScores, lyrics: NeriLyrics, lineStartMs: IntArray): SongTiming {
        val farApart = (10.0f / SCORE_STEP).toInt()
        val lower = IntArray(farApart + 1) { apart ->
            val share = 0.5 * (1.0 + exp(-SCORE_STEP * apart.toDouble()))
            (-ln(share) / SCORE_STEP).roundToInt()
        }
        val total = first.frames * first.symbols
        val mean = ShortArray(total) { i ->
            val a = first.values[i].toInt() and 0xFFFF
            val b = second.values[i].toInt() and 0xFFFF
            val lo = min(a, b); val hi = max(a, b)
            min(lo + lower[min(hi - lo, farApart)], 65535).toShort()
        }
        val meanVoicing = if (first.voicing != null && second.voicing != null) {
            FloatArray(first.frames) { i -> (first.voicing[i] + second.voicing[i]) * 0.5f }
        } else null
        val both = FrameScores(mean, first.frames, first.symbols, meanVoicing)
        return timeHeard(both, listOf(first, second), lyrics, lineStartMs)
    }
}
