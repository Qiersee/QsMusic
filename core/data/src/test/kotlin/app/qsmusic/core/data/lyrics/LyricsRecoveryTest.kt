package app.qsmusic.core.data.lyrics

import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.LyricLine
import app.qsmusic.core.model.Lyrics
import app.qsmusic.core.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRecoveryTest {
    private val sampleLyrics = Lyrics(
        lines = listOf(LyricLine(0L, 4_000L, "Hello world", emptyList(), null, null)),
        isWordSynced = false,
        source = Source.Netease,
    )

    @Test
    fun g3_distinguishesInstrumentalNotFoundDisabledFailedAndRejectsStaleTrackResponse() {
        val stateB = LyricsPaneState(
            trackKey = "netease:B",
            provider = LyricsRepository.LyricProvider.Auto,
            loading = true,
        )
        // Late response for track A MUST be rejected when track B is active!
        val afterStaleA = reduceLyricsResponse(
            current = stateB,
            responseTrackKey = "netease:A",
            responseProvider = LyricsRepository.LyricProvider.Auto,
            result = LyricsFetchResult.Found(sampleLyrics),
        )
        assertTrue(afterStaleA.loading)
        assertNull(afterStaleA.lyrics)

        // Late response for old provider MUST be rejected when user picked QQ!
        val stateQQ = stateB.copy(provider = LyricsRepository.LyricProvider.QQ)
        val afterOldProvider = reduceLyricsResponse(
            current = stateQQ,
            responseTrackKey = "netease:B",
            responseProvider = LyricsRepository.LyricProvider.Auto,
            result = LyricsFetchResult.NotFound,
        )
        assertTrue(afterOldProvider.loading)

        // Explicit instrumental
        val instrumental = reduceLyricsResponse(stateB, "netease:B", LyricsRepository.LyricProvider.Auto, LyricsFetchResult.Instrumental)
        assertEquals(LyricsEmptyReason.Instrumental, instrumental.emptyReason)

        // Confirmed not found
        val notFound = reduceLyricsResponse(stateB, "netease:B", LyricsRepository.LyricProvider.Auto, LyricsFetchResult.NotFound)
        assertEquals(LyricsEmptyReason.NotFound, notFound.emptyReason)

        // Source disabled
        val disabled = reduceLyricsResponse(stateB, "netease:B", LyricsRepository.LyricProvider.Auto, LyricsFetchResult.SourceDisabled(Source.Netease))
        assertEquals(LyricsEmptyReason.SourceDisabled, disabled.emptyReason)

        // Timeout failure on empty state -> Failed (never NotFound)
        val timeout = DiagnosticDetail(Source.Netease, FailureKind.Timeout)
        val failed = reduceLyricsResponse(
            stateB,
            "netease:B",
            LyricsRepository.LyricProvider.Auto,
            LyricsFetchResult.Failed(timeout, LyricsRepository.LyricProvider.Auto),
        )
        assertEquals(LyricsEmptyReason.Failed, failed.emptyReason)
        assertEquals(FailureKind.Timeout, failed.failureDetail?.kind)

        // Refresh failure when valid lyrics already exist -> keeps existing valid lyrics + lightweight refreshError!
        val withValid = LyricsPaneState(
            trackKey = "netease:B",
            provider = LyricsRepository.LyricProvider.Auto,
            loading = true,
            lyrics = sampleLyrics,
        )
        val afterRefreshFail = reduceLyricsResponse(
            withValid,
            "netease:B",
            LyricsRepository.LyricProvider.Auto,
            LyricsFetchResult.Failed(timeout, LyricsRepository.LyricProvider.Auto),
        )
        assertEquals(sampleLyrics, afterRefreshFail.lyrics)
        assertNull(afterRefreshFail.emptyReason)
        assertEquals(FailureKind.Timeout, afterRefreshFail.refreshError?.kind)
    }

    @Test
    fun g4_failedImportsNeverOverwriteExistingCustomLyricsOrSyncOffset() {
        var storedText = "[00:01.00]Original manual lyric"
        var storedOffsetMs = -600L

        // 1. Unreadable file -> UnreadableFile, stored untouched
        val unreadable = LyricImportValidator.importRawText(
            rawText = null,
            persist = { text, _ -> storedText = text; true },
        )
        assertEquals(LyricImportResult.UnreadableFile, unreadable)
        assertEquals("[00:01.00]Original manual lyric", storedText)
        assertEquals(-600L, storedOffsetMs)

        // 2. File without valid timestamps -> InvalidFormat, stored untouched
        val noTimestamps = LyricImportValidator.importRawText(
            rawText = "Just plain prose without any timeline tags",
            persist = { text, _ -> storedText = text; true },
        )
        assertEquals(LyricImportResult.InvalidFormat, noTimestamps)
        assertEquals("[00:01.00]Original manual lyric", storedText)
        assertEquals(-600L, storedOffsetMs)

        // 3. Blank text -> InvalidFormat, does NOT silently wipe existing custom lyrics
        val blank = LyricImportValidator.importRawText(
            rawText = "   ",
            persist = { text, _ -> storedText = text; true },
        )
        assertEquals(LyricImportResult.InvalidFormat, blank)
        assertEquals("[00:01.00]Original manual lyric", storedText)

        // 4. Simulated persistence save failure -> SaveFailed, stored untouched
        val saveFailed = LyricImportValidator.importRawText(
            rawText = "[00:02.00]New valid line",
            persist = { _, _ -> false },
        )
        assertEquals(LyricImportResult.SaveFailed, saveFailed)
        assertEquals("[00:01.00]Original manual lyric", storedText)
        assertEquals(-600L, storedOffsetMs)

        // 5. Valid timed file & save succeeds -> updates stored lyrics while keeping offset
        val valid = LyricImportValidator.importRawText(
            rawText = "[00:02.00]New valid line\n[00:06.50]Second line",
            persist = { text, _ -> storedText = text; true },
        )
        assertTrue(valid is LyricImportResult.Saved)
        assertEquals(2, (valid as LyricImportResult.Saved).lyrics.lines.size)
        assertEquals("[00:02.00]New valid line\n[00:06.50]Second line", storedText)
        assertEquals(-600L, storedOffsetMs)
    }
}
