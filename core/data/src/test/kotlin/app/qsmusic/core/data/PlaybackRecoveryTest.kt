package app.qsmusic.core.data

import app.qsmusic.core.data.netease.replacementIds
import app.qsmusic.core.data.player.*
import app.qsmusic.core.model.*
import app.qsmusic.core.model.Source.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryTest {
    private val original = Track(Netease, "100", "Example", listOf(Artist("1", "Artist")), "Example", null, 216760)
    private val studio = original.copy(id = "101", album = "B")
    private val live = original.copy(id = "102", title = "Example(Live)", durationMs = 218173)
    private val online = Source.entries.toSet() - Local

    @Test fun preferStudioOverLiveRedirect() {
        val data = Json.parseToJsonElement("""{"noCopyrightRcmd":{"type":1,"songId":"102"}}""").jsonObject
        assertEquals(listOf(102L), replacementIds(100L, data))
        assertEquals(studio, original.bestRecording(listOf(live, original, studio), Netease, setOf(original.key)))
        assertNull(original.bestRecording(listOf(live, studio), Netease, setOf(studio.key)))
    }

    @Test fun malformedOrSelfRedirectIsIgnored() {
        for (id in listOf("null", "0", "-1", "47", "\"oops\"")) {
            val data = Json.parseToJsonElement("""{"noCopyrightRcmd":{"type":2,"songId":$id}}""").jsonObject
            assertTrue(replacementIds(47, data).isEmpty())
        }
        val data = Json.parseToJsonElement("""{"noCopyrightRcmd":{"type":1,"songId":48}}""").jsonObject
        assertEquals(listOf(48L), replacementIds(47, data))
    }

    @Test fun allOnlineSourcesTryLocalCatalogFirst() {
        val settings = AppSettings(autoSwitchSource = true, playbackPriority = online.toList())
        for (source in online) {
            val keys = setOf(original.copy(source = source).key)
            val order = settings.recoveryOrder(source, null, online, keys)
            assertEquals(source, order.first())
            assertEquals(online, order.toSet())
            assertEquals(listOf(source), settings.recoveryOrder(source, source, online, keys))
            assertEquals(listOf(source), AppSettings().recoveryOrder(source, null, online, keys))
            assertEquals(studio.copy(source = source), original.copy(source = source).bestRecording(
                listOf(studio.copy(source = source)), source, keys))
        }
        assertTrue(settings.recoveryOrder(Local, null, online, emptySet()).isEmpty())
    }

    @Test fun restrictedAndFailedTargetsStayExcluded() {
        val prefs = AppSettings(autoSwitchSource = true, pinnedSources = setOf(Netease, QQ, Kugou))
        val tried = setOf(original.key, studio.key, live.key, "qq:other")
        assertEquals(listOf(Kugou), prefs.recoveryOrder(Netease, null, online, tried))
        assertTrue(prefs.recoveryOrder(Netease, null, online - Kugou, tried).isEmpty())
        assertTrue(prefs.recoveryOrder(Netease, Netease, online, tried).isEmpty())
    }

    @Test fun skipStopsAtQueueEndRepeatCycleAndSleepTimer() {
        assertFalse(AppSettings().autoSkipUnavailable)
        assertEquals(2, nextPlayableIndex(1, 2, 3, setOf(0), false))
        assertNull(nextPlayableIndex(2, -1, 3, emptySet(), false))
        assertNull(nextPlayableIndex(2, 0, 3, setOf(0, 1), false))
        assertNull(nextPlayableIndex(0, 0, 1, emptySet(), false))
        assertNull(nextPlayableIndex(1, 2, 3, emptySet(), true))
    }
}
