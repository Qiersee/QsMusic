package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StartupBannerModelTest {

    @Test
    fun feedbackReplyTakesPriorityOverUpdateUnlessInFeedbackScreen() {
        val both = resolveStartupBanner(
            feedbackBanner = true,
            inFeedbackScreen = false,
            updateUrl = "https://github.com/Qiersee/QsMusic/releases",
        )
        assertEquals(StartupBannerKind.FeedbackReply, both?.kind)
        assertNull(both?.updateUrl)

        val insideFeedback = resolveStartupBanner(
            feedbackBanner = true,
            inFeedbackScreen = true,
            updateUrl = "https://github.com/Qiersee/QsMusic/releases",
        )
        assertEquals(StartupBannerKind.AppUpdate, insideFeedback?.kind)
        assertEquals("https://github.com/Qiersee/QsMusic/releases", insideFeedback?.updateUrl)
    }

    @Test
    fun singleSourcesAndEmptyReturnExpectedDecisions() {
        val onlyUpdate = resolveStartupBanner(
            feedbackBanner = false,
            inFeedbackScreen = false,
            updateUrl = "https://qsmusic.qiersee.com/",
        )
        assertEquals(StartupBannerKind.AppUpdate, onlyUpdate?.kind)
        assertEquals("https://qsmusic.qiersee.com/", onlyUpdate?.updateUrl)

        val onlyFeedback = resolveStartupBanner(
            feedbackBanner = true,
            inFeedbackScreen = false,
            updateUrl = null,
        )
        assertEquals(StartupBannerKind.FeedbackReply, onlyFeedback?.kind)

        assertNull(resolveStartupBanner(feedbackBanner = false, inFeedbackScreen = false, updateUrl = null))
        assertNull(resolveStartupBanner(feedbackBanner = false, inFeedbackScreen = false, updateUrl = "   "))
    }
}
