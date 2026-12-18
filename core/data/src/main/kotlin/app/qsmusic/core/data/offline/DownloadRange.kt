package app.qsmusic.core.data.offline

internal data class DownloadRange(val endExclusive: Long, val total: Long)

private val byteRange = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)

internal fun checkedRange(header: String?, expectedStart: Long, knownTotal: Long): DownloadRange {
    val fields = requireNotNull(byteRange.matchEntire(header.orEmpty().trim())).groupValues
    val start = fields[1].toLong()
    val end = fields[2].toLong()
    val total = fields[3].toLong()
    require(start == expectedStart && end >= start && end < total)
    require(knownTotal < 0 || knownTotal == total)
    return DownloadRange(end + 1, total)
}
