package app.qsmusic.core.data.lyrics

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.Source
import kotlinx.coroutines.CancellationException

sealed interface LyricsFetchResult {
    data class Found(val lyrics: Lyrics) : LyricsFetchResult
    data object Instrumental : LyricsFetchResult
    data object NotFound : LyricsFetchResult
    data class SourceDisabled(val source: Source) : LyricsFetchResult
    data class Failed(
        val detail: DiagnosticDetail,
        val provider: LyricsRepository.LyricProvider,
    ) : LyricsFetchResult
}

sealed interface CandidateSearchResult {
    data class Success(val candidates: List<LyricsRepository.LyricSearchCandidate>) : CandidateSearchResult
    data class Failed(val detail: DiagnosticDetail) : CandidateSearchResult
}

sealed interface LyricApplyResult {
    data class Applied(val lyrics: Lyrics) : LyricApplyResult
    data object EmptyCandidate : LyricApplyResult
    data class Failed(val detail: DiagnosticDetail) : LyricApplyResult
}

sealed interface LyricImportResult {
    data class Saved(val lyrics: Lyrics) : LyricImportResult
    data object UnreadableFile : LyricImportResult
    data object InvalidFormat : LyricImportResult
    data object SaveFailed : LyricImportResult
}

data class LyricsPaneState(
    val trackKey: String? = null,
    val provider: LyricsRepository.LyricProvider = LyricsRepository.LyricProvider.Auto,
    val loading: Boolean = false,
    val lyrics: Lyrics? = null,
    val emptyReason: LyricsEmptyReason? = null,
    val failureDetail: DiagnosticDetail? = null,
    val refreshError: DiagnosticDetail? = null,
)

enum class LyricsEmptyReason {
    Instrumental,
    NotFound,
    SourceDisabled,
    Failed,
}

fun reduceLyricsResponse(
    current: LyricsPaneState,
    responseTrackKey: String,
    responseProvider: LyricsRepository.LyricProvider,
    result: LyricsFetchResult,
): LyricsPaneState {
    if (current.trackKey != responseTrackKey || current.provider != responseProvider) {
        return current
    }
    return when (result) {
        is LyricsFetchResult.Found -> current.copy(
            loading = false,
            lyrics = result.lyrics,
            emptyReason = null,
            failureDetail = null,
            refreshError = null,
        )
        LyricsFetchResult.Instrumental -> current.copy(
            loading = false,
            lyrics = Lyrics.Empty,
            emptyReason = LyricsEmptyReason.Instrumental,
            failureDetail = null,
            refreshError = null,
        )
        LyricsFetchResult.NotFound -> current.copy(
            loading = false,
            lyrics = Lyrics.Empty,
            emptyReason = LyricsEmptyReason.NotFound,
            failureDetail = null,
            refreshError = null,
        )
        is LyricsFetchResult.SourceDisabled -> current.copy(
            loading = false,
            lyrics = Lyrics.Empty,
            emptyReason = LyricsEmptyReason.SourceDisabled,
            failureDetail = null,
            refreshError = null,
        )
        is LyricsFetchResult.Failed -> {
            val existingValid = current.lyrics?.takeIf { it.lines.isNotEmpty() }
            if (existingValid != null) {
                current.copy(
                    loading = false,
                    lyrics = existingValid,
                    emptyReason = null,
                    failureDetail = null,
                    refreshError = result.detail,
                )
            } else {
                current.copy(
                    loading = false,
                    lyrics = Lyrics.Empty,
                    emptyReason = LyricsEmptyReason.Failed,
                    failureDetail = result.detail,
                    refreshError = null,
                )
            }
        }
    }
}

object LyricImportValidator {
    fun importRawText(
        rawText: String?,
        parse: (String) -> Lyrics = { parseTimedLyrics(it) },
        persist: (cleanText: String, parsed: Lyrics) -> Boolean,
    ): LyricImportResult {
        if (rawText == null) return LyricImportResult.UnreadableFile
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return LyricImportResult.InvalidFormat
        val parsed = try {
            parse(trimmed)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Lyrics.Empty
        }
        if (parsed.lines.isEmpty()) return LyricImportResult.InvalidFormat
        val saved = try {
            persist(trimmed, parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        return if (saved) LyricImportResult.Saved(parsed) else LyricImportResult.SaveFailed
    }
}
