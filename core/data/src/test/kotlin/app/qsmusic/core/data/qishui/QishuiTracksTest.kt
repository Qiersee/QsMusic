package app.qsmusic.core.data.qishui

import app.qsmusic.core.data.log.ResultCode
import app.qsmusic.core.data.log.Step
import app.qsmusic.core.data.player.StreamStatus
import app.qsmusic.core.model.AudioQuality
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class QishuiTracksTest {
    private val id = "1234567890123456789"
    private val calls = mutableListOf<Request>()
    private val remembered = mutableListOf<String>()
    private val model = """{"video_id":"full","video_duration":210.125,"video_list":{
        "2":{"main_url":"https://audio.example/high","video_meta":{"bitrate":257470,"vtype":"m4a"}},
        "0":{"main_url":"https://audio.example/low","video_meta":{"bitrate":65446}},
        "1":{"main_url":"https://audio.example/mid","video_meta":{"bitrate":129439}}
    }}"""
    private fun web(video: String = JsonPrimitive(model).toString()) =
        """{"seo_track":{"track":{"id":"$id","vid":"full","duration":210100,
            "preview":{"vid":"preview"},"audition_info":{"vid":"trial"}}},
            "track_player":{"media_id":"full","video_model":$video}}"""
    private fun client(pc: String = "", page: String = web(), status: Int = 200, account: String? = null, cookie: String = "sessionid=test"): QishuiTracks {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls.add(request)
            val primary = request.url.host == "api.qishui.com"
            Response.Builder().protocol(Protocol.HTTP_1_1).request(request)
                .code(if (primary) status else 200).message("fixture")
                .body((if (!primary) page else if (request.url.queryParameter("iid") != null) account.orEmpty() else pc).toResponseBody()).build()
        }.build()
        return QishuiTracks(http, { cookie }, { account?.let { "123456789012345" } }) { track, _ -> remembered.add(track) }
    }

    @Test fun emptySuccessUsesSameTrackWithoutSessionOrFalseLosslessLabel() {
        val streams = client().streams(id, playback = true)
        assertEquals(listOf("/luna/pc/track_v2", "/luna/h5/seo_track"), calls.map { it.url.encodedPath })
        assertTrue(calls.all { it.url.queryParameter("track_id") == id })
        assertEquals("sessionid=test", calls.first().header("Cookie"))
        assertNull(calls.last().header("Cookie"))
        assertEquals(listOf(id), remembered)
        assertEquals(listOf(65446, 129439, 257470), streams.map { it.bitrate })
        assertEquals(listOf(AudioQuality.Standard, AudioQuality.Higher, AudioQuality.Exhigh), streams.map { it.quality })
        assertEquals("https://audio.example/high", streams.forQuality(AudioQuality.HiRes))
        assertEquals("https://audio.example/high", streams.forQuality(AudioQuality.Lossless))
        assertEquals("https://audio.example/mid", streams.forQuality(AudioQuality.Higher))
        assertEquals("https://audio.example/low", streams.forQuality(AudioQuality.Standard))
    }

    @Test fun directPcResponseKeepsPriorityAndDecodesBase64() {
        val url = "https://audio.example/pc?part=1%2F2"
        val encoded = Base64.getEncoder().encodeToString(url.toByteArray())
        val pc = """{"data":{"track_player":{"track":{"id":"$id","audio_info":{"play_info_list":[
            {"main_play_url":"$encoded","bitrate":320000}]}}}}}"""
        assertEquals(url, client(pc).streams(id, true).single().url)
        assertEquals(1, calls.size)
    }

    @Test fun legacyNestedModelAndBackupAreAccepted() {
        val row = """{"main_url":"invalid","backup_url":"https://audio.example/backup"}"""
        val nested = JsonPrimitive(JsonPrimitive("""{"video_list":[$row]}""").toString())
        assertEquals("https://audio.example/backup", client("""{"track_player":{"video_model":$nested}}""")
            .streams(id, true).single().url)
        assertEquals(1, calls.size)
    }

    @Test fun fallbackHandlesMalformedAndMetadataOnlyResponses() {
        for (pc in listOf("   ", "{", "{}", """{"track":{"id":"$id"}}""")) {
            assertEquals(3, client(pc, web(model)).streams(id, true).size)
        }
    }

    @Test fun rejectsPreviewShortOrUnidentifiedWebAudio() {
        for (page in listOf(
            web().replace("210.125", "60.0"), web().replace("210.125", "30.0"),
            web().replace("""media_id":"full""", """media_id":"preview"""),
            web().replace("""media_id":"full""", """media_id":"trial"""),
            web().replace("210100", "0"), web().replace("video_duration", "absent"),
            web().replace(id, "other"), web().replace("video_id", "absent").replace("media_id", "absent"),
            web(model.replace("https://", "file:///")), "{}", "{"
        )) assertTrue(client(page = page).streams(id, true).isEmpty())
    }

    @Test fun mismatchedWebModelCannotOverridePlayerIdentity() {
        val wrong = web(model.replace("full", "different"))
        assertTrue(client(page = wrong).streams(id, true).isEmpty())
    }

    @Test fun downloadDoesNotUseWebFallback() {
        assertTrue(client().streams(id, playback = false).isEmpty())
        assertEquals(1, calls.size)
    }

    @Test fun explicitFailureOrWrongPcTrackDoesNotTriggerAnotherRequest() {
        for (code in listOf(401, 403, 429, 503)) {
            val failure = assertThrows(StreamStatus::class.java) { client(status = code).streams(id, true) }
            assertEquals(code, failure.status)
        }
        assertTrue(client("""{"status_info":{"status_code":403}}""").streams(id, true).isEmpty())
        assertTrue(client("""{"track":{"id":"wrong"}}""").streams(id, true).isEmpty())
        assertEquals(6, calls.size)
        assertTrue(remembered.isEmpty())
    }

    @Test fun loggedInEmptyPayloadCanRecoverBeforeLeavingQishui() {
        val pc = """{"track_player":{"track":{"id":"$id"},"audio_info":{"play_info_list":[
            {"main_play_url":"","backup_play_url":["bad","https://audio.example/full"],"bitrate":256000}]}}}"""
        val result = client(account = pc).streams(id, true)
        assertEquals("https://audio.example/full", result.forQuality(AudioQuality.Lossless))
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.url.host == "api.qishui.com" && it.header("Cookie") == "sessionid=test" })
        assertEquals(QISHUI_PC_UA, calls.last().header("User-Agent"))
        assertEquals("123456789012345", calls.last().url.queryParameter("iid"))
    }

    @Test fun guestAndDownloadDoNotStartAccountRetry() {
        client(account = "{}", cookie = "").streams(id, true)
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.url.queryParameter("iid") == null && it.header("Cookie") == null })
        assertTrue(client(account = "{}").streams(id, false).isEmpty())
        assertEquals(3, calls.size)
    }

    @Test fun emptyAccountResponseDoesNotLeakSessionOrInstallId() {
        val marks = mutableListOf<Pair<Step, ResultCode>>()
        val result = client(account = "").streams(id, true) { step, code -> marks.add(step to code) }
        assertEquals(3, result.size)
        assertEquals(3, calls.size)
        assertNull(calls.last().header("Cookie"))
        assertNull(calls.last().url.queryParameter("iid"))
        assertTrue(Step.QS_ACCOUNT to ResultCode.NOT_READY in marks)
    }

    @Test fun explicitDenialAndWrongAccountTrackStopRecovery() {
        for (body in listOf("""{"status_code":403}""", """{"track":{"id":"bad"}}""")) {
            assertTrue(client(account = body).streams(id, true).isEmpty())
        }
        assertTrue(calls.all { it.url.host == "api.qishui.com" })
        assertEquals(4, calls.size)
    }

    @Test fun previewAndMissingUrlsHaveDistinctDiagnostics() {
        val results = mutableListOf<ResultCode>()
        for (response in listOf(web(model.replace("full", "preview")).replace("media_id\":\"full", "media_id\":\"preview"),
                web(model.replace("https://", "file:///")), web(model.replace("210.125", "29.999")))) {
            assertTrue(client(page = response).streams(id, true) { step, reason ->
                if (step == Step.QS_WEB) results.add(reason)
            }.isEmpty())
        }
        assertEquals(listOf(ResultCode.PREVIEW, ResultCode.UNAVAILABLE, ResultCode.MISMATCH), results)
    }
}
