package app.qsmusic.core.data.settings

import app.qsmusic.core.model.AudioQuality.*
import app.qsmusic.core.model.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveQualityTest {
    private val meter = AdaptiveQuality()
    private fun now(id: Long = 1, time: Long = 50, source: Source = Source.Netease) =
        meter.select(id, time, 0, true, source)

    @Test fun highResolutionNeedsRepeatedEvidenceAndACompatibleSource() {
        meter.sample(1, 10, 1_500_000, 1000)
        assertEquals(Lossless, now())
        meter.sample(1, 20, 1_500_000, 1000)
        assertEquals(HiRes, now())
        assertEquals(HiRes, now(source = Source.Kugou))
        assertEquals(HiRes, now(source = Source.QQ))
        assertEquals(Lossless, now(source = Source.Bilibili))
    }

    @Test fun declineIsImmediateAndRecoveryIsSmoothed() {
        meter.sample(1, 10, 1_500_000, 1000)
        meter.sample(1, 20, 40_000, 1000)
        assertEquals(Standard, now())
        meter.sample(1, 30, 1_500_000, 1000)
        assertEquals(Lossless, now())
    }

    @Test fun staleOtherNetworkAndTinySamplesAreIgnored() {
        meter.sample(1, 1, 40_000, 1000)
        meter.sample(1, 2, 2000, 1)
        assertEquals(Standard, now())
        assertEquals(Exhigh, now(id = 2))
        assertEquals(Exhigh, now(time = 95_000))
    }

    @Test fun initialEstimateIsBoundedAndIntermediateTiersFollowSource() {
        assertEquals(Lossless, meter.select(1, 0, 100_000, true, Source.Netease))
        assertEquals(Exhigh, meter.select(1, 0, 100_000, false, Source.Netease))
        assertEquals(Standard, meter.select(1, 0, 0, false, Source.Netease))
        meter.sample(1, 20, 60_000, 1000)
        assertEquals(Higher, now())
        assertEquals(Higher, now(source = Source.Qishui))
        assertEquals(Higher, now(source = Source.Kugou))
        assertEquals(Higher, now(source = Source.QQ))
    }
}
