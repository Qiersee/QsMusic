package app.qsmusic.core.data.alignment.neri

import java.io.File
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.min

internal enum class NeriLanguage { MANDARIN, ENGLISH, JAPANESE, CANTONESE }

internal enum class CharKind { HAN, KANA, WORD, OTHER_LETTER, OPENING, TRAILING }

internal object NeriScript {
    private const val SMALL_KANA = "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵー"
    private const val HAN_MARKS = "々〆"
    private const val APOSTROPHES = "'’"
    private const val FULLWIDTH_FIRST = '！'
    private const val FULLWIDTH_LAST = '～'
    private const val FULLWIDTH_SHIFT = '！' - '!'
    private const val VOICING_MARKS = "\u3099\u309A"
    private val SILENT_KINDS = setOf(CharKind.OPENING, CharKind.TRAILING)
    private val BRACKET_REGEX = Regex("""[(（][^()（）]*[)）]""")

    fun kindOf(c: Char): CharKind = when {
        isHan(c) -> CharKind.HAN
        isKana(c) -> CharKind.KANA
        isWordChar(c) -> CharKind.WORD
        c.isLetter() -> CharKind.OTHER_LETTER
        isOpening(c) -> CharKind.OPENING
        else -> CharKind.TRAILING
    }

    private fun isHan(c: Char) = c in '\u3400'..'\u9FFF' || c in HAN_MARKS
    private fun isKana(c: Char) = c in 'ぁ'..'ゖ' || c in 'ァ'..'ヺ' || c == 'ー'
    private fun isWordChar(c: Char) = c in APOSTROPHES || c.isDigit() || isLatinLetter(c)
    private fun isLatinLetter(c: Char) =
        c.isLetter() && Character.UnicodeScript.of(c.code) == Character.UnicodeScript.LATIN

    private fun isOpening(c: Char) = when (Character.getType(c).toByte()) {
        Character.START_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION -> true
        else -> false
    }

    private fun isDependentKana(c: Char) = c in SMALL_KANA

    fun pronounceable(text: String): String = buildString(text.length) {
        text.forEachIndexed { i, ch ->
            val mark = text.getOrNull(i + 1)?.takeIf { it in VOICING_MARKS }
            append(if (mark == null) plainChar(ch) else voiced(ch, mark))
        }
    }

    private fun voiced(ch: Char, mark: Char): Char =
        Normalizer.normalize("$ch$mark", Normalizer.Form.NFC).singleOrNull() ?: ch

    private fun plainChar(ch: Char): Char = when {
        ch.isWhitespace() -> ' '
        ch in FULLWIDTH_FIRST..FULLWIDTH_LAST -> ch - FULLWIDTH_SHIFT
        ch.code > 0x7F && isLatinLetter(ch) -> Normalizer.normalize(ch.toString(), Normalizer.Form.NFD).first()
        else -> ch
    }

    fun splitUnits(text: String): IntArray {
        val starts = ArrayList<Int>()
        var previous: CharKind? = null
        var openingAt = -1
        text.forEachIndexed { idx, ch ->
            val kind = kindOf(ch)
            if (kind == CharKind.OPENING && openingAt < 0) openingAt = idx
            val startsHere = when (kind) {
                CharKind.HAN, CharKind.OTHER_LETTER -> true
                CharKind.KANA -> !(isDependentKana(ch) && (previous == CharKind.KANA || previous == CharKind.HAN))
                CharKind.WORD -> previous != CharKind.WORD
                CharKind.OPENING, CharKind.TRAILING -> false
            }
            if (startsHere) starts += if (openingAt >= 0) openingAt else idx
            if (kind != CharKind.OPENING) openingAt = -1
            previous = kind
        }
        if (starts.isEmpty()) return if (text.isEmpty()) IntArray(0) else intArrayOf(text.length)
        return IntArray(starts.size) { i -> if (i + 1 < starts.size) starts[i + 1] else text.length }
    }

    fun bracketedUnits(text: String, unitEnds: IntArray): BooleanArray {
        val brackets = BRACKET_REGEX.findAll(text).map { it.range }.toList()
        var start = 0
        return BooleanArray(unitEnds.size) { idx ->
            val end = unitEnds[idx]
            val letter = (start until end).firstOrNull { kindOf(text[it]) !in SILENT_KINDS } ?: -1
            start = end
            letter >= 0 && brackets.any { letter in it }
        }
    }

    class ScriptCount(text: String) {
        var han = 0; private set
        var kana = 0; private set
        var word = 0; private set
        var other = 0; private set

        init {
            for (c in text) when (kindOf(c)) {
                CharKind.HAN -> han++
                CharKind.KANA -> kana++
                CharKind.WORD -> word++
                CharKind.OTHER_LETTER -> other++
                else -> {}
            }
        }

        val letters: Int get() = han + kana + word + other
        val readable: Boolean get() = letters > 0 && other * 5 <= letters
    }

    fun detectLanguages(lines: List<ScriptCount>): List<NeriLanguage> {
        val eastAsian = lines.count { it.han + it.kana > 0 }
        val withKana = lines.count { it.kana > 0 }
        val hanLang = if (withKana > 0 && withKana >= eastAsian * 0.2) NeriLanguage.JAPANESE else NeriLanguage.MANDARIN
        return lines.map { sc ->
            when {
                sc.kana > 0 -> NeriLanguage.JAPANESE
                sc.han > 0 -> hanLang
                else -> NeriLanguage.ENGLISH
            }
        }
    }
}

/**
 * Pure-Kotlin reader for `nla-pron-v3.bin` (`NPR1` + optional `YUE1` Cantonese section).
 * Converts Mandarin, Cantonese, English, and Japanese lyric lines into model CTC symbol IDs.
 */
internal class NeriPronunciationTable private constructor(private val data: ByteArray) {
    companion object {
        private val MAGIC = byteArrayOf('N'.code.toByte(), 'P'.code.toByte(), 'R'.code.toByte(), '1'.code.toByte())
        private val CANTONESE_MAGIC = byteArrayOf('Y'.code.toByte(), 'U'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
        private const val HANZI_FIRST = 0x3400
        private const val HANZI_COUNT = 0xA000 - HANZI_FIRST // 0x6C00
        private const val KANA_FIRST = 0x30A0
        private const val KANA_COUNT = 0x60
        private const val HIRAGANA_TO_KATAKANA = 0x60
        private const val LONG_VOWEL_MARK = 0xFC
        private const val MAX_INFLECTION = 2
        private const val UNKNOWN_KANJI_COST = 30.0f
        private const val COST_SCALE = 8.0f
        private const val MAX_BEATS_PER_KANJI = 5
        private const val HUMMED_BEATS = 3
        private const val SMALL_KANA_STR = "ァィゥェォャュョヮ"
        private const val PARTICLES_STR = "のをにはでもがへとだ"
        private val DIGIT_WORDS = arrayOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

        fun load(file: File): NeriPronunciationTable {
            val bytes = file.readBytes()
            val table = NeriPronunciationTable(bytes)
            check(table.valid) { "Invalid pronunciation table: ${file.name}" }
            return table
        }

        fun fromBytes(bytes: ByteArray): NeriPronunciationTable {
            val table = NeriPronunciationTable(bytes)
            check(table.valid) { "Invalid pronunciation table bytes" }
            return table
        }
    }

    private data class Slice(val off: Int, val len: Int) {
        operator fun get(i: Int): Int = i
    }

    private class Reader(private val buf: ByteArray, var pos: Int, val end: Int) {
        var ok = true
        fun take(n: Int): Slice {
            if (!ok || n < 0 || end - pos < n) {
                ok = false
                return Slice(0, 0)
            }
            val s = Slice(pos, n)
            pos += n
            return s
        }
        fun u32(): Int {
            val s = take(4)
            if (!ok) return 0
            return (buf[s.off].toInt() and 0xFF) or
                ((buf[s.off + 1].toInt() and 0xFF) shl 8) or
                ((buf[s.off + 2].toInt() and 0xFF) shl 16) or
                ((buf[s.off + 3].toInt() and 0xFF) shl 24)
        }
        fun block(): Slice = take(u32())
    }

    private class Spelling(val letters: String, val symbols: Slice)
    private class KanjiReading(val length: Int, val kana: Slice)

    var valid = false; private set
    var hasCantonese = false; private set

    private var mandarinSyllables: Array<Slice> = emptyArray()
    private var mandarinIndexOff = -1

    private var cantoneseSyllables: Array<Slice> = emptyArray()
    private var cantoneseIndexOff = -1
    private var cantoneseWordAt = IntArray(0)
    private var cantoneseWordsOff = -1
    private var cantoneseReadingsOff = -1
    private var longestCantoneseWord = 0

    private var wordAt = IntArray(0)
    private var wordSymbolsAt = IntArray(0)
    private var wordsOff = -1
    private var wordSymbolsOff = -1

    private var spellings: Array<Spelling> = emptyArray()
    private var kanaTable: Array<Slice> = emptyArray()
    private var vowels = Slice(0, 0)
    private var glide = Slice(0, 0)

    private var kanjiAt = IntArray(0)
    private var afterAt = IntArray(0)
    private var readingsAt = IntArray(0)
    private var kanjiOff = -1
    private var afterOff = -1
    private var readingsOff = -1
    private var costOff = -1
    private var longestKanji = 0

    init {
        parse()
    }

    private fun u16At(baseOff: Int, index: Int): Int {
        val p = baseOff + index * 2
        return (data[p].toInt() and 0xFF) or ((data[p + 1].toInt() and 0xFF) shl 8)
    }

    private fun allBelow(baseOff: Int, count: Int, limit: Int): Boolean {
        for (i in 0 until count) {
            if (u16At(baseOff, i) >= limit) return false
        }
        return true
    }

    private fun startsOf(slice: Slice, shift: Int = 0, mask: Int = 255): IntArray {
        val out = IntArray(slice.len + 1)
        for (i in 0 until slice.len) {
            out[i + 1] = out[i] + (((data[slice.off + i].toInt() and 0xFF) ushr shift) and mask)
        }
        return out
    }

    private fun readList(source: Slice, count: Int): Array<Slice>? {
        val r = Reader(data, source.off, source.off + source.len)
        val out = Array(count) {
            val l = r.take(1)
            if (!r.ok) Slice(0, 0) else r.take(data[l.off].toInt() and 0xFF)
        }
        return if (r.ok) out else null
    }

    private fun parse() {
        val r = Reader(data, 0, data.size)
        val magic = r.take(4)
        if (!r.ok) return
        for (i in 0 until 4) if (data[magic.off + i] != MAGIC[i]) return

        val syllableCount = r.u32()
        val syllables = r.block()
        val mIdx = r.take(HANZI_COUNT * 2)

        val wordCount = r.u32()
        val wordLengths = r.block()
        val words = r.block()
        val symbolLengths = r.block()
        val symbols = r.block()

        val spellingCount = r.u32()
        val spellingSlice = r.block()
        val kanaSlice = r.block()
        vowels = r.block()
        glide = r.block()

        val kanjiCount = r.u32()
        val keyLengths = r.block()
        val kanji = r.block()
        val after = r.block()
        val readingLengths = r.block()
        val readings = r.block()
        val cost = r.block()

        if (!r.ok ||
            wordLengths.len != wordCount || symbolLengths.len != wordCount ||
            keyLengths.len != kanjiCount || readingLengths.len != kanjiCount || cost.len != kanjiCount ||
            glide.len != 3
        ) return

        wordAt = startsOf(wordLengths)
        wordSymbolsAt = startsOf(symbolLengths)
        kanjiAt = startsOf(keyLengths, 4, 15)
        afterAt = startsOf(keyLengths, 0, 15)
        readingsAt = startsOf(readingLengths)

        if (wordAt.last() != words.len || wordSymbolsAt.last() != symbols.len ||
            kanjiAt.last() * 2 != kanji.len || afterAt.last() != after.len ||
            readingsAt.last() != readings.len
        ) return

        val mSyl = readList(syllables, syllableCount) ?: return
        val kList = readList(kanaSlice, KANA_COUNT) ?: return
        val spRules = readList(spellingSlice, spellingCount * 2) ?: return
        if (!allBelow(mIdx.off, HANZI_COUNT, syllableCount)) return
        if (!parseCantonese(r.pos, r.end)) return

        mandarinSyllables = mSyl
        mandarinIndexOff = mIdx.off
        kanaTable = kList
        spellings = Array(spellingCount) { i ->
            val lSlice = spRules[i * 2]
            val letters = String(data, lSlice.off, lSlice.len, Charsets.US_ASCII)
            Spelling(letters, spRules[i * 2 + 1])
        }
        var maxK = 0
        for (i in 0 until keyLengths.len) {
            val l = (data[keyLengths.off + i].toInt() and 0xFF) ushr 4
            if (l > maxK) maxK = l
        }
        longestKanji = maxK
        wordsOff = words.off
        wordSymbolsOff = symbols.off
        kanjiOff = kanji.off
        afterOff = after.off
        readingsOff = readings.off
        costOff = cost.off
        valid = true
    }

    private fun parseCantonese(start: Int, end: Int): Boolean {
        if (start >= end) return true
        val r = Reader(data, start, end)
        val magic = r.take(4)
        if (!r.ok) return false
        for (i in 0 until 4) if (data[magic.off + i] != CANTONESE_MAGIC[i]) return false

        val syllableCount = r.u32()
        val syllables = r.block()
        val idx = r.take(HANZI_COUNT * 2)
        val lengths = r.block()
        val words = r.block()
        val readings = r.block()
        if (!r.ok) return false

        val cSyl = readList(syllables, syllableCount) ?: return false
        val wAt = startsOf(lengths)
        val chars = wAt.last()
        if (words.len != chars * 2 || readings.len != chars * 2) return false
        if (!allBelow(idx.off, HANZI_COUNT, syllableCount) || !allBelow(readings.off, chars, syllableCount)) return false

        cantoneseSyllables = cSyl
        cantoneseIndexOff = idx.off
        cantoneseWordAt = wAt
        cantoneseWordsOff = words.off
        cantoneseReadingsOff = readings.off
        var maxL = 0
        for (i in 0 until lengths.len) {
            val l = data[lengths.off + i].toInt() and 0xFF
            if (l > maxL) maxL = l
        }
        longestCantoneseWord = maxL
        hasCantonese = true
        return true
    }

    fun read(text: String, unitEnds: IntArray, language: NeriLanguage): Array<IntArray> {
        val out = Array(unitEnds.size) { ArrayList<Int>(4) }
        val ownerList = ArrayList<Int>(text.length)
        for (u in unitEnds.indices) {
            val end = unitEnds[u].coerceIn(0, text.length)
            while (ownerList.size < end) ownerList.add(u)
        }
        if (!valid || ownerList.isEmpty()) return Array(unitEnds.size) { IntArray(0) }
        val covered = text.substring(0, ownerList.size)
        val owner = IntArray(ownerList.size) { ownerList[it] }

        when (language) {
            NeriLanguage.MANDARIN -> {
                readMandarin(covered, owner, out)
                readWords(covered, owner, out)
            }
            NeriLanguage.CANTONESE -> {
                if (hasCantonese) readCantonese(covered, owner, out) else readMandarin(covered, owner, out)
                readWords(covered, owner, out)
            }
            NeriLanguage.JAPANESE -> {
                val words = readJapaneseLine(covered, owner, out)
                readWords(words, owner, out)
            }
            NeriLanguage.ENGLISH -> {
                readWords(covered, owner, out)
            }
        }
        return Array(unitEnds.size) { i -> IntArray(out[i].size) { out[i][it] } }
    }

    private fun appendSlice(slice: Slice, dst: ArrayList<Int>) {
        for (i in 0 until slice.len) dst.add(data[slice.off + i].toInt() and 0xFF)
    }

    private fun readHanziChar(indexOff: Int, syllables: Array<Slice>, ch: Char): Slice {
        if (indexOff < 0) return Slice(0, 0)
        val pos = ch.code - HANZI_FIRST
        if (pos < 0 || pos >= HANZI_COUNT) return Slice(0, 0)
        return syllables[u16At(indexOff, pos)]
    }

    private fun readMandarin(text: String, owner: IntArray, out: Array<ArrayList<Int>>) {
        for (i in text.indices) {
            val syl = readHanziChar(mandarinIndexOff, mandarinSyllables, text[i])
            if (syl.len > 0) appendSlice(syl, out[owner[i]])
        }
    }

    private fun readCantonese(text: String, owner: IntArray, out: Array<ArrayList<Int>>) {
        var i = 0
        while (i < text.length) {
            var length = min(longestCantoneseWord, text.length - i)
            var word = -1
            while (length > 1) {
                word = findCantoneseWord(text, i, length)
                if (word >= 0) break
                length--
            }
            length = max(length, 1)
            for (k in 0 until length) {
                val syl = if (word < 0) {
                    readHanziChar(cantoneseIndexOff, cantoneseSyllables, text[i])
                } else {
                    cantoneseSyllables[u16At(cantoneseReadingsOff, cantoneseWordAt[word] + k)]
                }
                if (syl.len > 0) appendSlice(syl, out[owner[i]])
                i++
            }
        }
    }

    private fun findCantoneseWord(text: String, offset: Int, len: Int): Int {
        val count = cantoneseWordAt.size - 1
        var low = 0
        var high = count
        while (low < high) {
            val mid = (low + high) ushr 1
            if (compareCantoneseWord(mid, text, offset, len) < 0) low = mid + 1 else high = mid
        }
        return if (low < count && compareCantoneseWord(low, text, offset, len) == 0) low else -1
    }

    private fun compareCantoneseWord(index: Int, text: String, offset: Int, len: Int): Int {
        val from = cantoneseWordAt[index]
        val wLen = cantoneseWordAt[index + 1] - from
        val n = min(wLen, len)
        for (i in 0 until n) {
            val diff = u16At(cantoneseWordsOff, from + i) - text[offset + i].code
            if (diff != 0) return diff
        }
        return wLen - len
    }

    // —— Japanese ——
    private fun isKanji(c: Char) = c in '\u3400'..'\u9FFF' || c == '々' || c == '〆' || c == 'ヶ'
    private fun isHiragana(c: Char) = c in 'ぁ'..'ゖ'
    private fun isKatakana(c: Char) = c in 'ァ'..'ヺ'
    private fun isNumberMark(c: Char) = c == '.' || c == ',' || c == '/' || c == ':'
    private fun isSmallKanaByte(b: Int) = ((0x3000 or b).toChar()) in SMALL_KANA_STR
    private fun isAsciiWordChar(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
    private fun isApostrophe(c: Char) = c == '\'' || c == '’'
    private fun lowerAscii(c: Char) = when {
        isApostrophe(c) -> '\''
        c in 'A'..'Z' -> (c.code + 32).toChar()
        else -> c
    }

    private fun kanjiNumber(digits: String): String {
        if (digits.isEmpty() || digits.length > 4 || digits[0] == '0') return ""
        val dChars = "〇一二三四五六七八九"
        val places = "　十百千"
        val sb = StringBuilder()
        for (i in digits.indices) {
            val d = digits[i] - '0'
            val place = digits.length - 1 - i
            if (d > 1 || (d == 1 && place == 0)) sb.append(dChars[d])
            if (d > 0 && place > 0) sb.append(places[place])
        }
        return sb.toString()
    }

    private fun readJapaneseLine(text: String, owner: IntArray, out: Array<ArrayList<Int>>): String {
        val words = text.toCharArray()
        val spelled = StringBuilder(text.length)
        val spelledOwner = ArrayList<Int>(text.length)
        var start = 0
        while (start < text.length) {
            var end = start
            while (end < text.length && text[end] in '0'..'9') end++
            val isCounted = end > start && end < text.length &&
                (isKanji(text[end]) || isHiragana(text[end]) || isKatakana(text[end])) &&
                (start == 0 || !(isAsciiWordChar(text[start - 1]) || isNumberMark(text[start - 1])))
            val num = if (isCounted) kanjiNumber(text.substring(start, end)) else ""
            val stepEnd = max(end, start + 1)
            if (num.isEmpty()) {
                for (i in start until stepEnd) {
                    spelled.append(text[i])
                    spelledOwner.add(owner[i])
                }
            } else {
                spelled.append(num)
                repeat(num.length) { spelledOwner.add(owner[start]) }
                for (i in start until stepEnd) words[i] = ' '
            }
            start = stepEnd
        }
        readJapanese(spelled.toString(), IntArray(spelledOwner.size) { spelledOwner[it] }, out)
        return String(words)
    }

    private fun particleSound(c: Char, prev: Char, next: Char): Char {
        if (c == 'は' && (isKanji(prev) || next !in "じずなるしやらねれげくぐがか")) return 'ワ'
        if (c == 'へ' && prev != ' ' && next !in "やんこ") return 'エ'
        return if (isHiragana(c)) (c.code + HIRAGANA_TO_KATAKANA).toChar() else c
    }

    private fun readJapanese(text: String, owner: IntArray, out: Array<ArrayList<Int>>) {
        val kana = Array(out.size) { ArrayList<Int>(4) }
        var prev = ' '
        var i = 0
        while (i < text.length) {
            if (isKanji(text[i])) {
                prev = text[i]
                i = readKanjiRun(text, i, owner, kana)
                continue
            }
            val next = if (i + 1 < text.length) text[i + 1] else ' '
            val sound = particleSound(text[i], prev, next)
            if (sound.code in KANA_FIRST until (KANA_FIRST + KANA_COUNT)) {
                kana[owner[i]].add(sound.code and 0xFF)
            }
            prev = text[i]
            i++
        }
        for (u in kana.indices) appendKana(kana[u], out[u])
    }

    private fun beatsOf(kana: List<Int>): IntArray {
        val beats = ArrayList<Int>(kana.size + 1)
        for (i in kana.indices) {
            if (i == 0 || (!isSmallKanaByte(kana[i]) && kana[i] != LONG_VOWEL_MARK)) beats.add(i)
        }
        beats.add(kana.size)
        return IntArray(beats.size) { beats[it] }
    }

    private fun isHummed(kana: List<Int>, beats: IntArray): Boolean {
        var rep = 1
        var i = 1
        while (i + 1 < beats.size && rep < HUMMED_BEATS) {
            val len1 = beats[i] - beats[i - 1]
            val len2 = beats[i + 1] - beats[i]
            var same = len1 == len2
            if (same) {
                for (k in 0 until len1) {
                    if (kana[beats[i - 1] + k] != kana[beats[i] + k]) { same = false; break }
                }
            }
            rep = if (same) rep + 1 else 1
            i++
        }
        return rep >= HUMMED_BEATS
    }

    private fun takeBracketedKana(text: String, startAt: Int): Pair<List<Int>, Int> {
        if (startAt >= text.length || (text[startAt] != '(' && text[startAt] != '（')) return emptyList<Int>() to startAt
        val kana = ArrayList<Int>()
        var i = startAt + 1
        while (i < text.length && text[i] != ')' && text[i] != '）') {
            val s = if (isHiragana(text[i])) (text[i].code + HIRAGANA_TO_KATAKANA).toChar() else text[i]
            val isSpace = s == ' ' || s == '　'
            if (!isSpace && !isKatakana(s) && s != 'ー') return emptyList<Int>() to startAt
            if (!isSpace) kana.add(s.code and 0xFF)
            i++
        }
        if (i >= text.length || kana.isEmpty()) return emptyList<Int>() to startAt
        return kana to (i + 1)
    }

    private fun inflectionAt(text: String, startAt: Int): IntArray {
        val tmp = ArrayList<Int>(MAX_INFLECTION)
        var i = startAt
        while (tmp.size < MAX_INFLECTION && i < text.length && isHiragana(text[i])) {
            tmp.add(text[i++].code and 0xFF)
        }
        return IntArray(tmp.size) { tmp[it] }
    }

    private fun readKanjiRun(text: String, start: Int, owner: IntArray, kana: Array<ArrayList<Int>>): Int {
        var end = start
        while (end < text.length && isKanji(text[end])) end++
        val run = text.substring(start, end)
        val (gloss, afterGloss) = takeBracketedKana(text, end)
        val glossed = if (gloss.isEmpty()) 0 else countGlossedKanji(run, gloss, inflectionAt(text, afterGloss))

        var pos = start
        fun give(length: Int, reading: List<Int>) {
            val beats = beatsOf(reading)
            val bCount = beats.size - 1
            for (i in 0 until length) {
                val from = beats[bCount * i / length]
                val to = beats[bCount * (i + 1) / length]
                val dst = kana[owner[pos++]]
                for (k in from until to) dst.add(reading[k])
            }
        }
        val after = if (glossed > 0) IntArray(0) else inflectionAt(text, end)
        for (rd in splitKanji(run.substring(0, run.length - glossed), after)) {
            val list = ArrayList<Int>(rd.kana.len)
            for (k in 0 until rd.kana.len) list.add(data[rd.kana.off + k].toInt() and 0xFF)
            give(rd.length, list)
        }
        if (glossed == 0) return end
        give(glossed, gloss)
        return afterGloss
    }

    private fun countGlossedKanji(run: String, gloss: List<Int>, after: IntArray): Int {
        val beats = beatsOf(gloss)
        val beatCount = beats.size - 1
        if (beatCount > run.length * MAX_BEATS_PER_KANJI || isHummed(gloss, beats)) return 0
        for (length in run.length downTo 1) {
            val usual = ArrayList<Int>()
            for (rd in splitKanji(run.substring(run.length - length), after)) {
                for (k in 0 until rd.kana.len) usual.add(data[rd.kana.off + k].toInt() and 0xFF)
            }
            if (usual == gloss) return length
        }
        return min(run.length, beatCount)
    }

    private fun appendKana(kana: List<Int>, out: ArrayList<Int>) {
        val g0 = data[glide.off].toInt() and 0xFF
        val g1 = data[glide.off + 1].toInt() and 0xFF
        val g2 = data[glide.off + 2].toInt() and 0xFF
        for (ch in kana) {
            val index = (0x3000 or ch) - KANA_FIRST
            if (index !in 0 until KANA_COUNT) continue
            var sym = kanaTable[index]
            if (isSmallKanaByte(ch) && out.isNotEmpty()) {
                val last = out[out.size - 1]
                var isVowel = false
                for (v in 0 until vowels.len) {
                    if ((data[vowels.off + v].toInt() and 0xFF) == last) { isVowel = true; break }
                }
                if (isVowel) out.removeAt(out.size - 1)
                if (sym.len > 0 && (data[sym.off].toInt() and 0xFF) == g0 && out.isNotEmpty()) {
                    val prev = out[out.size - 1]
                    if (prev == g1 || prev == g2) sym = Slice(sym.off + 1, sym.len - 1)
                }
            }
            appendSlice(sym, out)
        }
    }

    private fun compareKanji(index: Int, kanji: String, kStart: Int, kLen: Int, after: IntArray, afterCount: Int): Int {
        val storedLen = kanjiAt[index + 1] - kanjiAt[index]
        val storedBase = kanjiOff + kanjiAt[index] * 2
        val n = min(storedLen, kLen)
        for (i in 0 until n) {
            val s = (data[storedBase + 2 * i].toInt() and 0xFF) or ((data[storedBase + 2 * i + 1].toInt() and 0xFF) shl 8)
            val w = kanji[kStart + i].code
            if (s != w) return if (s < w) -1 else 1
        }
        if (storedLen != kLen) return if (storedLen < kLen) -1 else 1
        val storedAfterCount = afterAt[index + 1] - afterAt[index]
        val storedAfterBase = afterOff + afterAt[index]
        val m = min(storedAfterCount, afterCount)
        for (i in 0 until m) {
            val s = data[storedAfterBase + i].toInt() and 0xFF
            val w = after[i]
            if (s != w) return if (s < w) -1 else 1
        }
        return storedAfterCount - afterCount
    }

    private fun findKanji(kanji: String, kStart: Int, kLen: Int, after: IntArray, afterCount: Int): Int {
        val count = kanjiAt.size - 1
        var low = 0
        var high = count
        while (low < high) {
            val mid = (low + high) ushr 1
            if (compareKanji(mid, kanji, kStart, kLen, after, afterCount) < 0) low = mid + 1 else high = mid
        }
        return if (low < count && compareKanji(low, kanji, kStart, kLen, after, afterCount) == 0) low else -1
    }

    private fun isNounParticle(b: Int): Boolean {
        for (c in PARTICLES_STR) if ((c.code and 0xFF) == b) return true
        return false
    }

    private val insideRunArr = intArrayOf(0)

    private fun bestKanji(kanji: String, kStart: Int, kLen: Int, after: IntArray, afterCount: Int, insideRun: Boolean): Int {
        val isVerb = afterCount == MAX_INFLECTION && findKanji(kanji, kStart, kLen, after, MAX_INFLECTION) >= 0
        if (insideRun && (afterCount == 0 || (isNounParticle(after[0]) && !isVerb))) {
            val found = findKanji(kanji, kStart, kLen, insideRunArr, 1)
            if (found >= 0) return found
        }
        for (c in min(afterCount, MAX_INFLECTION) downTo 0) {
            val found = findKanji(kanji, kStart, kLen, after, c)
            if (found >= 0) return found
        }
        return -1
    }

    private fun splitKanji(kanji: String, after: IntArray): List<KanjiReading> {
        val count = kanji.length
        if (count == 0) return emptyList()
        val costs = FloatArray(count + 1) { 1e30f }
        val from = IntArray(count + 1)
        val entry = IntArray(count + 1) { -1 }
        costs[0] = 0f
        for (end in 1..count) {
            val minStart = max(0, end - longestKanji)
            for (start in minStart until end) {
                val avail = if (end == count) after.size else 0
                val e = bestKanji(kanji, start, end - start, after, avail, start > 0)
                if (e < 0 && end > start + 1) continue
                val own = if (e < 0) UNKNOWN_KANJI_COST else (data[costOff + e].toInt() and 0xFF) / COST_SCALE
                val total = costs[start] + own
                if (total < costs[end]) {
                    costs[end] = total
                    from[end] = start
                    entry[end] = e
                }
            }
        }
        val res = ArrayList<KanjiReading>()
        var end = count
        while (end > 0) {
            val e = entry[end]
            val kSlice = if (e < 0) Slice(0, 0) else Slice(readingsOff + readingsAt[e], readingsAt[e + 1] - readingsAt[e])
            res.add(KanjiReading(end - from[end], kSlice))
            end = from[end]
        }
        res.reverse()
        return res
    }

    // —— English / Latin words ——
    private fun readWords(text: String, owner: IntArray, out: Array<ArrayList<Int>>) {
        var start = 0
        while (start < text.length) {
            if (!isAsciiWordChar(text[start])) { start++; continue }
            var end = start
            val sb = StringBuilder()
            while (end < text.length && (isAsciiWordChar(text[end]) || isApostrophe(text[end]))) {
                sb.append(lowerAscii(text[end++]))
            }
            val symbols = ArrayList<Int>(8)
            spellWord(sb.toString(), symbols)
            val length = end - start
            var from = start
            while (from < end) {
                var to = from
                while (to < end && owner[to] == owner[from]) to++
                val dst = out[owner[from]]
                val sFrom = symbols.size * (from - start) / length
                val sTo = symbols.size * (to - start) / length
                for (k in sFrom until sTo) dst.add(symbols[k])
                from = to
            }
            start = end
        }
    }

    private fun spellWord(word: String, out: ArrayList<Int>) {
        if (word.all { it in '0'..'9' }) {
            for (d in word) findWord(DIGIT_WORDS[d - '0'])?.let { appendSlice(it, out) }
            return
        }
        val bare = word.trim('\'')
        val letters = word.replace("'", "")
        val droppedG = word.endsWith("in'") || word.endsWith("in")
        val found = findWord(word)
            ?: findWord(bare)
            ?: (if (droppedG) findWord(bare + "g") else null)
            ?: findWord(letters)
        if (found != null) {
            appendSlice(found, out)
        } else {
            var i = 0
            while (i < letters.length) {
                val rule = spellings.firstOrNull { sp ->
                    sp.letters.isNotEmpty() && letters.startsWith(sp.letters, i)
                }
                if (rule == null) { i++; continue }
                appendSlice(rule.symbols, out)
                i += rule.letters.length
            }
        }
    }

    private fun findWord(word: String): Slice? {
        if (word.isEmpty()) return null
        val count = wordAt.size - 1
        var low = 0
        var high = count
        while (low < high) {
            val mid = (low + high) ushr 1
            if (compareAsciiWord(mid, word) < 0) low = mid + 1 else high = mid
        }
        if (low == count || compareAsciiWord(low, word) != 0) return null
        return Slice(wordSymbolsOff + wordSymbolsAt[low], wordSymbolsAt[low + 1] - wordSymbolsAt[low])
    }

    private fun compareAsciiWord(index: Int, word: String): Int {
        val base = wordsOff + wordAt[index]
        val wLen = wordAt[index + 1] - wordAt[index]
        val n = min(wLen, word.length)
        for (i in 0 until n) {
            val diff = (data[base + i].toInt() and 0xFF) - word[i].code
            if (diff != 0) return diff
        }
        return wLen - word.length
    }
}
