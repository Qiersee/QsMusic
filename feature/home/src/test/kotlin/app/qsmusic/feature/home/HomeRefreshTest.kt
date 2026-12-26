package app.qsmusic.feature.home

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HomeRefreshTest {
    @Test fun midnightAndResumeUseTheCurrentLocalDay() {
        val before = Clock.fixed(Instant.parse("2026-12-25T15:59:59Z"), ZoneId.of("Asia/Shanghai"))
        val after = Clock.fixed(before.instant().plusSeconds(1), before.zone)
        assertEquals("2026-12-25", homeDate(before).toString())
        assertEquals("2026-12-26", homeDate(after).toString())
        assertEquals(homeDate(before), homeDate(after.withZone(ZoneId.of("America/New_York"))))
    }

    @Test fun failedRefreshKeepsPlayableCache() {
        val cached = Section(listOf("track"))
        assertSame(cached, cached.afterRefresh(Result.failure(Exception("detail")), "unavailable"))
    }

    @Test fun emptyResponseIsDistinctFromFailure() {
        val initial = Section<List<String>>()
        assertEquals(Section(emptyList<String>()), initial.afterRefresh(Result.success(emptyList()), "unavailable"))
        assertEquals(Section<List<String>>(error = "unavailable"),
            initial.afterRefresh(Result.failure(Exception("detail")), "unavailable"))
    }
}
