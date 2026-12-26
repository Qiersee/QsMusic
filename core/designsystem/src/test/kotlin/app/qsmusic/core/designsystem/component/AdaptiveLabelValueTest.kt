package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLabelValueTest {
    @Test fun exactFitStaysInline() {
        assertFalse(stackLabelValue(width = 208, label = 96, value = 100, gap = 12))
        assertTrue(stackLabelValue(width = 207, label = 96, value = 100, gap = 12))
    }

    @Test fun fontAndTranslationCanIndependentlyTriggerStacking() {
        assertFalse(stackLabelValue(220, 86, 70, 12))
        assertTrue(stackLabelValue(220, 129, 105, 12))
        assertTrue(stackLabelValue(220, 86, 158, 12))
        assertTrue(stackLabelValue(220, 198, 70, 12))
    }
}
