package app.qsmusic.feature.player

import java.util.Locale
import kotlin.math.abs

/**
 * 歌词语义换行引擎。
 *
 * 目标：
 * 1. 绝不把完整的英文单词或中文/日文词组拆到两行（结合空格、标点、逐字词元边界与 ICU 词典分词）；
 * 2. 识别长歌词中自带的空格（如 `"我曾经跨过山和大海 也穿过人山人海"`），一行放不下时优先在空格处断开；
 * 3. 在保证词完整与最少行数的前提下，尽量均衡各行宽度并避免单字孤儿行。
 */
internal object LyricLineBreaker {

    data class Result(
        val displayText: String,
        /** 原文下标 [0..origLen] 对应的显示文本下标映射（开始边界：插入的换行归到前一行）。 */
        val startMap: IntArray,
        /** 原文下标 [0..origLen] 对应的显示文本下标映射（结束边界：插入的换行归到后一行）。 */
        val endMap: IntArray,
        val broken: Boolean,
    )

    private const val COST_SPACE = 0.0f
    private const val COST_CLAUSE_PUNCT = 0.35f
    private const val COST_BRACKET = 0.65f
    private const val COST_SCRIPT_SWITCH = 1.50f
    private const val COST_TIMED_TOKEN = 1.85f
    private const val COST_DICT_WORD = 2.30f
    private const val COST_FALLBACK_CHAR = 60.0f

    private const val CLOSING_PUNCT = "，。、！？；：）》」』”’.,!?;:)]}%～~—…"
    private const val OPENING_PUNCT = "（《「『“‘(["

    /**
     * 对单行歌词 [text] 计算最优换行方案，返回替换/插入 `\n` 后的显示文本与索引映射。
     *
     * @param maxWidth 可用行宽（px）
     * @param measure 测量 `[from, until)` 子串宽度的回调（px）
     * @param timedWordEnds 逐词时间轴提供的多字词元边界（仅包含长度 >= 2 的词元边界，避免逐字 YRC 误当成词边界）
     * @param dictWordBoundaries ICU / 分词器提供的自然词边界集合
     */
    fun layout(
        text: String,
        maxWidth: Float,
        measure: (from: Int, until: Int) -> Float,
        timedWordEnds: Set<Int> = emptySet(),
        dictWordBoundaries: Set<Int> = emptySet(),
    ): Result {
        val n = text.length
        if (n <= 1 || maxWidth <= 0f || '\n' in text) {
            return identity(text)
        }
        val fullWidth = measure(0, n)
        if (fullWidth <= maxWidth) {
            return identity(text)
        }

        // 收集所有合法候选断点及其语义代价
        val candidateCost = FloatArray(n + 1) { Float.POSITIVE_INFINITY }
        candidateCost[0] = 0f
        candidateCost[n] = 0f

        for (i in 1 until n) {
            val prev = text[i - 1]
            val curr = text[i]

            // 1. 空格：最高优先级（跳过连续空格中间位置，统一断在连续空格的末尾，让后续空格替换为空）
            if (isBreakSpace(prev) && !isBreakSpace(curr)) {
                candidateCost[i] = minOf(candidateCost[i], COST_SPACE)
                continue
            }
            if (isBreakSpace(curr)) continue

            // 2. 禁则：行首不能出现闭标点，行尾不能出现开标点
            if (curr in CLOSING_PUNCT || prev in OPENING_PUNCT) continue

            // 3. 禁止拆分连续拉丁字母/数字/撇号单词（如 don't, Spotify, 2024）
            if (isLatinWordChar(prev) && isLatinWordChar(curr)) continue

            // 4. 句中标点之后断行
            if (prev in CLOSING_PUNCT || prev == '/' || prev == '·' || prev == '・') {
                candidateCost[i] = minOf(candidateCost[i], COST_CLAUSE_PUNCT)
                continue
            }

            // 5. 开括号之前断行
            if (curr in OPENING_PUNCT) {
                candidateCost[i] = minOf(candidateCost[i], COST_BRACKET)
                continue
            }

            // 6. 中英文 / 数字脚本切换边界
            if (isCjk(prev) != isCjk(curr) && (isCjk(prev) || isCjk(curr))) {
                candidateCost[i] = minOf(candidateCost[i], COST_SCRIPT_SWITCH)
            }

            // 7. 逐词歌词中的多字词边界
            if (i in timedWordEnds) {
                candidateCost[i] = minOf(candidateCost[i], COST_TIMED_TOKEN)
            }

            // 8. 词典分词边界（如 ICU Chinese/Japanese word break）
            if (i in dictWordBoundaries) {
                candidateCost[i] = minOf(candidateCost[i], COST_DICT_WORD)
            }
        }

        // 先尝试仅用自然断点（空格/标点/词边界）求解；若存在超长无断点段，再对超长段补兜底字符断点
        var breakPoints = solveDp(text, maxWidth, measure, candidateCost)
        if (breakPoints == null) {
            // 为无法单行放下的区段补充字符级兜底断点（高惩罚，仅在万不得已时启用）
            for (i in 1 until n) {
                if (candidateCost[i].isInfinite() && !isBreakSpace(text[i]) &&
                    !Character.isLowSurrogate(text[i]) &&
                    text[i] !in CLOSING_PUNCT && text[i - 1] !in OPENING_PUNCT
                ) {
                    candidateCost[i] = COST_FALLBACK_CHAR
                }
            }
            breakPoints = solveDp(text, maxWidth, measure, candidateCost)
        }

        if (breakPoints.isNullOrEmpty()) return identity(text)
        return applyBreaks(text, breakPoints)
    }

    /**
     * 动态规划：在最少行数 `minLines` 约束下，联合优化语义断点代价 + 行宽均衡 + 避免单字孤儿行。
     */
    private fun solveDp(
        text: String,
        maxWidth: Float,
        measure: (Int, Int) -> Float,
        candidateCost: FloatArray,
    ): List<Int>? {
        val n = text.length
        val nodes = IntArray(n + 1)
        var nodeCount = 0
        for (i in 0..n) {
            if (candidateCost[i].isFinite()) nodes[nodeCount++] = i
        }
        if (nodeCount <= 2) return null

        // 计算每段可视文本的宽度（去掉末尾空格，因为末尾空格在断行时会转为换行符）
        fun segEndTrimmed(from: Int, to: Int): Int {
            var e = to
            while (e > from && isBreakSpace(text[e - 1])) e--
            return e
        }

        val widthCache = HashMap<Long, Float>(nodeCount * 4)
        fun segWidth(from: Int, to: Int): Float {
            val trimmed = segEndTrimmed(from, to)
            if (trimmed <= from) return 0f
            val key = (from.toLong() shl 20) or trimmed.toLong()
            return widthCache.getOrPut(key) { measure(from, trimmed) }
        }

        // 第一步：求最短可行行数 minLines
        val minLinesAt = IntArray(nodeCount) { Int.MAX_VALUE / 4 }
        minLinesAt[0] = 0
        for (a in 0 until nodeCount - 1) {
            val base = minLinesAt[a]
            if (base >= Int.MAX_VALUE / 8) continue
            val from = nodes[a]
            for (b in a + 1 until nodeCount) {
                val w = segWidth(from, nodes[b])
                if (w > maxWidth) break
                if (base + 1 < minLinesAt[b]) minLinesAt[b] = base + 1
            }
        }
        val targetLines = minLinesAt[nodeCount - 1]
        if (targetLines >= Int.MAX_VALUE / 8 || targetLines <= 1) return null

        val totalWidth = segWidth(0, n)
        val idealWidth = (totalWidth / targetLines).coerceAtMost(maxWidth)
        val hasSpaceCandidate = (1 until nodeCount - 1).any { candidateCost[nodes[it]] == COST_SPACE }

        // 第二步：在恰好 targetLines 行内最小化综合代价
        val dp = Array(targetLines + 1) { FloatArray(nodeCount) { Float.POSITIVE_INFINITY } }
        val prev = Array(targetLines + 1) { IntArray(nodeCount) { -1 } }
        dp[0][0] = 0f

        for (line in 1..targetLines) {
            for (a in 0 until nodeCount - 1) {
                val prefix = dp[line - 1][a]
                if (!prefix.isFinite()) continue
                val from = nodes[a]
                val bStart = if (line == targetLines) nodeCount - 1 else a + 1
                val bEnd = if (line == targetLines) nodeCount - 1 else nodeCount - 2
                for (b in bStart..bEnd) {
                    val to = nodes[b]
                    val trimmed = segEndTrimmed(from, to)
                    if (trimmed <= from) continue
                    val w = segWidth(from, to)
                    if (w > maxWidth) break

                    val breakPenalty = if (b < nodeCount - 1) candidateCost[to] else 0f
                    // 均衡度代价：以理想行宽为基准，轻度偏好略长的上行（避免头轻脚重或孤儿行）
                    val ratioDiff = (w - idealWidth) / maxWidth
                    // 如果歌词含显式空格，适度放宽均衡权重，确保空格优先胜过拆词/任意中点
                    val balanceWeight = if (hasSpaceCandidate) 2.4f else 4.2f
                    var cost = breakPenalty + balanceWeight * ratioDiff * ratioDiff

                    // 孤儿行惩罚：某行过短（尤其是末行只有 1 个字或不足 18% 宽度）
                    val visibleChars = trimmed - from
                    val fillRatio = w / maxWidth
                    if (visibleChars <= 1 && n >= 4) {
                        cost += 6.0f
                    } else if (fillRatio < 0.22f && idealWidth / maxWidth > 0.38f) {
                        val shortBy = (0.22f - fillRatio) / 0.22f
                        cost += 2.2f * shortBy * shortBy
                    }
                    // 轻微倾向第一行略长于第二行（更符合中文阅读视觉重心）
                    if (line == 1 && targetLines == 2 && w < idealWidth * 0.78f) {
                        cost += 0.35f * abs(ratioDiff)
                    }

                    val total = prefix + cost
                    if (total < dp[line][b]) {
                        dp[line][b] = total
                        prev[line][b] = a
                    }
                }
            }
        }

        if (!dp[targetLines][nodeCount - 1].isFinite()) return null
        val breaks = ArrayList<Int>(targetLines - 1)
        var cur = nodeCount - 1
        for (line in targetLines downTo 2) {
            val p = prev[line][cur]
            if (p <= 0) break
            breaks.add(nodes[p])
            cur = p
        }
        breaks.reverse()
        return breaks
    }

    private fun applyBreaks(text: String, breaks: List<Int>): Result {
        val n = text.length
        val sb = StringBuilder(n + breaks.size)
        val startMap = IntArray(n + 1)
        val endMap = IntArray(n + 1)
        val breakSet = breaks.toHashSet()

        var i = 0
        while (i < n) {
            if (i in breakSet) {
                // 如果断点前是空格，把前面最后一个空格原地替换为 '\n'（并移除多余尾随空格），否则插入 '\n'
                if (sb.isNotEmpty() && isBreakSpace(sb[sb.lastIndex])) {
                    sb.setCharAt(sb.lastIndex, '\n')
                } else {
                    sb.append('\n')
                }
            }
            startMap[i] = sb.length
            sb.append(text[i])
            endMap[i] = sb.length
            i++
        }
        startMap[n] = sb.length
        endMap[n] = sb.length

        // 修正 endMap：endMap[k] 表示区间 [from, k) 的结束下标，应指向第 k 个字符之前（即不含紧跟在 k 处插入的 '\n'）
        val adjustedEnd = IntArray(n + 1)
        adjustedEnd[0] = 0
        for (k in 1..n) {
            adjustedEnd[k] = endMap[k - 1]
        }
        return Result(
            displayText = sb.toString(),
            startMap = startMap,
            endMap = adjustedEnd,
            broken = true,
        )
    }

    private fun identity(text: String): Result {
        val n = text.length
        val id = IntArray(n + 1) { it }
        return Result(text, id, id, broken = false)
    }

    /** 使用 Android ICU 分词器提取自然词边界（对中文/日文使用词典分词，不拆分词组）。 */
    fun icuWordBoundaries(text: String): Set<Int> {
        if (text.length <= 1) return emptySet()
        val hasKana = text.any { it in '\u3040'..'\u30ff' }
        val hasCjk = text.any { isCjk(it) }
        val locale = when {
            hasKana -> Locale.JAPANESE
            hasCjk -> Locale.SIMPLIFIED_CHINESE
            else -> Locale.getDefault()
        }
        val out = HashSet<Int>()
        runCatching {
            val it = android.icu.text.BreakIterator.getWordInstance(locale)
            it.setText(text)
            var pos = it.first()
            while (pos != android.icu.text.BreakIterator.DONE) {
                if (pos in 1 until text.length) out.add(pos)
                pos = it.next()
            }
        }.onFailure {
            val it = java.text.BreakIterator.getWordInstance(locale)
            it.setText(text)
            var pos = it.first()
            while (pos != java.text.BreakIterator.DONE) {
                if (pos in 1 until text.length) out.add(pos)
                pos = it.next()
            }
        }
        return out
    }

    private fun isBreakSpace(c: Char): Boolean = c == ' ' || c == '\u3000' || c == '\t'

    private fun isCjk(c: Char): Boolean =
        c in '\u3400'..'\u9fff' || c in '\u3040'..'\u30ff' || c in '\uac00'..'\ud7af' || c in '\uf900'..'\ufaff'

    private fun isLatinWordChar(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '\'' || c == '’' || c == '-'
}
