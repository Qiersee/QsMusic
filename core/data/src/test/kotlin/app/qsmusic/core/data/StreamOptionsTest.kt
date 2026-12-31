package app.qsmusic.core.data

import app.qsmusic.core.data.player.*
import app.qsmusic.core.data.netease.NeteaseException
import app.qsmusic.core.data.netease.playableSongUrl
import app.qsmusic.core.data.kugou.*
import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.model.AudioQuality.*
import app.qsmusic.core.model.Source
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StreamOptionsTest {
    private fun row(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun fallbackIsBoundedAndNeverUpgrades() {
        assertEquals(listOf(HiRes, Lossless, Exhigh, Higher, Standard), playbackOptions(Source.Netease, HiRes, 0))
        assertEquals(listOf(Lossless, Exhigh, Higher, Standard), playbackOptions(Source.Kugou, Lossless, 0))
        assertEquals(listOf(Higher, Standard), playbackOptions(Source.Netease, Higher, 0))
        assertEquals(listOf(Standard), playbackOptions(Source.Kugou, Standard, 0))
        assertEquals(listOf(Exhigh), playbackOptions(Source.QQ, Exhigh, 0))
    }

    @Test fun rangeRequestsNeverChangeFileQuality() {
        assertEquals(listOf(Lossless), playbackOptions(Source.Netease, Lossless, 1024))
        assertEquals(listOf(HiRes), playbackOptions(Source.Kugou, HiRes, 1))
    }

    @Test fun kugouUsesTheFileForTheRequestedTier() {
        val search = row("""{"FileHash":"base","HQFileHash":"hq","SQFileHash":"sq"}""")
        val mobile = row("""{"hash":"base","320hash":"hq","sqhash":"sq"}""")
        for (files in listOf(search, mobile).map { KugouFiles.parse(it) }) {
            assertEquals("base", files.fileFor(Standard))
            assertEquals("hq", files.fileFor(Exhigh))
            assertEquals("sq", files.fileFor(Lossless))
        }
        assertEquals("base", KugouFiles.parse(row("""{"hash":"base","sqhash":"0"}""")).fileFor(Lossless))
    }

    @Test fun neteaseRejectsTrialEvenWithWorkingLinks() {
        val url = "https://media.example/full"
        for (trial in listOf("""{"start":0,"end":30}""", "true", "{}")) {
            assertNull(row("""{"data":[{"id":1,"url":"$url","backup_url":"$url","freeTrialInfo":$trial}]}""")
                .playableSongUrl("1"))
        }
        for (trial in listOf("null", "\"null\"", "false")) {
            assertEquals(url, row("""{"data":[{"id":"1","code":200,"url":"$url","freeTrialInfo":$trial}]}""")
                .playableSongUrl("1"))
        }
    }

    @Test fun neteaseUsesExactRowAndRejectsAmbiguousOrFailedResponses() {
        val unknown = """{"url":"https://media.example/unknown"}"""
        val exact = """{"id":2,"backupUrl":"https://media.example/full"}"""
        assertEquals("https://media.example/full", row("""{"data":[$unknown,$exact]}""").playableSongUrl("2"))
        assertEquals("https://media.example/unknown", row("""{"data":[$unknown]}""").playableSongUrl("2"))
        assertNull(row("""{"data":[$unknown,$exact]}""").playableSongUrl("3"))
        assertNull(row("""{"data":[{"id":2,"code":404,"url":"https://media.example/error"}]}""").playableSongUrl("2"))
    }

    @Test fun neteaseStopsRepeatedRequestsForSessionAndRateErrors() {
        for (code in listOf(301, 401, 403, 429, 50000005)) {
            val error = assertThrows(NeteaseException::class.java) {
                row("""{"data":[{"id":1,"code":"$code"}]}""").playableSongUrl("1")
            }
            assertEquals(code, error.code)
            assertTrue(stopPlaybackRetry(java.io.IOException(error)))
        }
        assertFalse(stopPlaybackRetry(NeteaseException(503, "temporary")))
    }

    @Test fun statusErrorsAreNotEmptyStreams() {
        assertEquals(429, row("""{"code":429}""").streamStatus())
        assertEquals(403, row("""{"code":200,"errcode":"403"}""").streamStatus())
        assertNull(row("""{"code":200,"url":null}""").streamStatus())
        assertEquals("hi", KugouFiles.parse(row("""{"hash":"base","hash_high":"hi"}""")).fileFor(HiRes))
    }

    @Test fun skipsInvalidLinksAndReadsAlternatives() {
        assertEquals("https://media.example/a", row("""{"url":[null,"","null","https://media.example/a"]}""").mediaUrl())
        assertEquals("https://media.example/b", row("""{"url":" ","backup_url":["https://media.example/b"]}""").mediaUrl())
        assertEquals("http://media.example/c", row("""{"url":"http://media.example/c"}""").mediaUrl())
        assertNull(row("""{"url":[null,"file:///music","null",false]}""").mediaUrl())
    }

    @Test fun conceptMembershipNeedsServerEvidence() {
        assertNull(ConceptMembership.from(row("""{"status":1,"data":{"userid":42}}""")))
        assertNull(ConceptMembership.from(row("""{"status":0,"data":{"vip_type":6}}""")))
        assertNull(ConceptMembership.from(row("""{"data":{"vip_type":0,"vip_token":"old"}}"""))?.ticket)
        assertEquals("valid", ConceptMembership.from(row("""{"data":{"vip_type":"1","vip_token":"valid"}}"""))?.ticket)
    }

    @Test fun missingHiResUsesLosslessBeforeHigh() {
        val files = KugouFiles.parse(row("""{"FileHash":"low","SQFileHash":"sq","ResFileHash":"","MixSongID":23,"AlbumID":"45"}"""))
        val best = playbackOptions(Source.Kugou, HiRes, 0).first { files.hasTier(it) }
        assertEquals("flac", best.conceptTier())
        assertEquals("sq", files.fileFor(best))
        assertEquals("23", files.albumAudio)
        assertEquals("45", files.album)
    }

    @Test fun conceptRejectsPurchaseAndMobileDenialEvenWhenErrcodeIsZero() {
        val mobile = row("""{"status":0,"errcode":0,"error":"需要付费","fail_process":12}""").conceptReply("128")
        assertEquals(ResultCode.DENIED, mobile.result)
        assertEquals(12, mobile.code)
        val gateway = row("""{"status":2,"fail_process":["pkg","buy"]}""").conceptReply("128")
        assertEquals(ResultCode.DENIED, gateway.result)
        assertNull(gateway.url)
    }

    @Test fun conceptReadsOnlyRequestedTierAndHonorsErrors() {
        val answer = row("""{"data":{"flac":{"backup_url":["https://example.org/song"]}}}""")
        assertNull(answer.conceptReply("128").url)
        assertEquals("https://example.org/song", answer.conceptReply("flac").url)
        assertNull(row("""{"status":0,"url":"https://example.org/song"}""").conceptReply("128").url)
        assertEquals(ResultCode.RATE_LIMIT, row("""{"data":{"error_code":429}}""").conceptReply("128").result)
    }

    @Test fun exhaustedStreamsAreTerminalButTransientFailuresCanRetry() {
        assertTrue(stopPlaybackRetry(java.io.IOException(EmptyStream("no stream"))))
        for (code in listOf(401, 403, 429)) assertTrue(stopPlaybackRetry(StreamStatus(code, "")))
        assertFalse(stopPlaybackRetry(java.net.SocketTimeoutException()))
        assertFalse(stopPlaybackRetry(StreamStatus(503, "")))
    }

    @Test fun onlyConfirmedConceptTicketCanRequestPrivilegePlayback() {
        fun body(type: Int, ticket: String?) = ConceptMembership(type, ticket)
            .privilegeBody("123", "session", "file", "42", "flac", "key")
        assertNull(body(0, "stale"))
        assertNull(body(1, null))
        val request = row(requireNotNull(body(2, "active")))
        assertEquals("2", request["vip"]?.jsonPrimitive?.content)
        assertEquals("active", request["tracker_param"]?.jsonObject?.get("viptoken")?.jsonPrimitive?.content)
        assertEquals("42", request["resource"]?.jsonObject?.get("album_audio_id")?.jsonPrimitive?.content)
        assertEquals("flac", request["qualities"]?.jsonArray?.single()?.jsonPrimitive?.content)
    }
}
