package app.qsmusic.core.data

import app.qsmusic.core.data.kugou.conceptReply
import app.qsmusic.core.data.netease.playableSong
import app.qsmusic.core.data.offline.*
import app.qsmusic.core.data.player.*
import app.qsmusic.core.data.qq.qqVariants
import app.qsmusic.core.data.settings.AdaptiveQuality
import app.qsmusic.core.model.AudioQuality
import app.qsmusic.core.model.AudioQuality.*
import app.qsmusic.core.model.Source
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class AudioSelectionTest {
    private fun json(value: String) = Json.parseToJsonElement(value).jsonObject
    private fun stream(q: AudioQuality, bps: Int) =
        AudioVariant("https://audio.example/${q.name}", AudioEncoding(q, bitrate = bps))

    private val qishui = listOf(stream(Standard, 65446), stream(Higher, 129439), stream(Exhigh, 257470))

    private fun automatic(streams: List<AudioVariant>, kbps: Int, source: Source = Source.Qishui): Int? {
        val meter = AdaptiveQuality()
        repeat(2) { meter.sample(2, it * 1000L, kbps * 125L, 1000L) }
        val tier = meter.select(2, 2000, 0, true, source)
        return streams.chooseAudio(tier, meter.measuredBudget(2, 2000))?.encoding?.bitrate
    }

    @Test fun actualStreamsUseTheMeasuredBudget() {
        assertEquals(65446, automatic(qishui, 270))
        assertEquals(129439, automatic(qishui, 480))
        assertEquals(257470, automatic(qishui, 710))
        assertEquals(257470, automatic(qishui, 12000))
        assertEquals(129439, qishui.chooseAudio(Higher, null)?.encoding?.bitrate)
        assertEquals(65446, qishui.chooseAudio(Standard, null)?.encoding?.bitrate)
    }

    @Test fun twoBilibiliStreamsDoNotForceTheLargestOne() {
        val pair = listOf(stream(Standard, 69000), stream(Exhigh, 204000))
        assertEquals(69000, automatic(pair, 440, Source.Bilibili))
        assertEquals(204000, automatic(pair, 480, Source.Bilibili))
        assertEquals(135000, automatic(pair.take(1) + stream(Exhigh, 135000), 400, Source.Bilibili))
        assertEquals(204000, pair.chooseAudio(Lossless, null)?.encoding?.bitrate)
        assertNull(emptyList<AudioVariant>().chooseAudio(Lossless, 300000))
    }

    @Test fun noGuessingWhenRatesOrMeasurementsAreUnavailable() {
        val meter = AdaptiveQuality()
        assertNull(meter.measuredBudget(1, 20))
        meter.sample(1, 10, 120000, 1000)
        assertNull(meter.measuredBudget(2, 11))
        assertNull(meter.measuredBudget(1, 91000))
        val streams = qishui + stream(Lossless, 0)
        assertEquals(Lossless, streams.chooseAudio(Lossless, 2000000)?.encoding?.tier)
        assertEquals(Higher, streams.chooseAudio(Higher, 300000)?.encoding?.tier)
    }

    @Test fun losslessRequiresFormatAndHiResRequiresBothSignals() {
        val row = json("""{"data":[{"code":200,"id":7,"url":"https://audio.example/full","level":"exhigh","type":"mp3","br":320000}]}""")
        assertEquals(AudioEncoding(Exhigh, "mp3", 320000), row.playableSong("7")?.encoding)
        assertEquals(Exhigh, providerEncoding(HiRes, "mp3", 320000).tier)
        assertEquals(Higher, providerEncoding(Lossless, "mp3", 192000).tier)
        assertNull(providerEncoding(HiRes, "wav", null).tier)
        assertNull(providerEncoding(null, null, 0).tier)
        assertEquals(HiRes, providerEncoding(HiRes, "flac", 2800000).tier)
        assertEquals(Lossless, providerEncoding(null, "flac", 2800000).tier)
    }

    @Test fun kugouReadsResponseNotRequest() {
        val row = json("""{"url":"https://audio.example/song","bitrate":128,"extName":"mp3"}""")
        assertEquals(Standard, row.conceptReply("flac").encoding.tier)
        val mid = json("""{"data":{"192":{"url":"https://audio.example/m","bitrate":192000}}}""")
        assertEquals(Higher, mid.conceptReply("192").encoding.tier)
        assertNull(json("""{"url":"https://audio.example/u"}""").conceptReply("high").encoding.tier)
    }

    @Test fun qqChecksFileActuallyReturned() {
        val files = listOf("F000a.flac", "M800a.mp3")
        val row = json("""{"midurlinfo":[{"filename":"F000a.flac","purl":"/M800a.mp3?x=1"}]}""")
        assertEquals(Exhigh, qqVariants(row, files).values.single().encoding.tier)
        val unknown = json("""{"midurlinfo":[{"purl":"/unknown"}]}""")
        assertNull(qqVariants(unknown, files).values.single().encoding.tier)
    }

    @Test fun legacyKeysAreReadableButCannotCertifyQuality() {
        val track = "netease/7"
        val slots = audioSlots(track).toList()
        assertEquals(22, slots.distinctBy { it.key }.size)
        val legacy = slots.filter { it.key == "netease/7@HiRes.fill" }
        assertNull(legacy.single().tier)
        assertNull(legacy.preferredCopy(Standard, manual = false, offline = false))
        assertEquals(legacy.single(), legacy.preferredCopy(HiRes, manual = true, offline = true))
        assertTrue(slots.all { audioTrackKey(it.key) == "netease:7" })
        assertTrue(slots.any { it.key == fillResource(audioSlot(track, null)) && it.tier == null })
    }

    @Test fun aDowngradeDoesNotBlockUpgradesOrExplicitLowerTiers() {
        val cached = listOf(AudioCopy(audioSlot("netease/7", Exhigh), Exhigh))
        assertNull(cached.preferredCopy(Lossless, manual = false, offline = false))
        assertNull(cached.preferredCopy(Standard, manual = true, offline = false))
        assertEquals(Exhigh, cached.preferredCopy(Standard, false, false)?.tier)
        assertEquals(Exhigh, cached.preferredCopy(Lossless, false, true)?.tier)
        assertTrue(betterCopy(cached.single(), Exhigh, true))
        assertFalse(betterCopy(cached.single(), Standard, true))
        assertFalse(betterCopy(cached.single(), HiRes, false))
        assertFalse(betterCopy(cached.single(), null, false))
    }

    @Test fun onlyConfirmedEmptyResponsesAllowFallback() {
        val trial = json("""{"data":[{"id":7,"url":"https://audio.example/trial","freeTrialInfo":{}}]}""")
        val error = assertThrows(EmptyStream::class.java) { trial.playableSong("7", stopOnTrial = true) }
        assertFalse(canLowerTier(error))
        assertTrue(stopPlaybackRetry(error))
        assertFalse(canLowerTier(StreamStatus(429, "limited")))
        assertFalse(canLowerTier(java.net.SocketTimeoutException()))
        assertTrue(canLowerTier(java.io.IOException(EmptyStream("empty"))))
    }

    @Test fun noLadderAtNonzeroOffsets() {
        for (source in Source.entries) for (tier in AudioQuality.entries)
            assertEquals(listOf(tier), playbackOptions(source, tier, 4096))
    }
}
