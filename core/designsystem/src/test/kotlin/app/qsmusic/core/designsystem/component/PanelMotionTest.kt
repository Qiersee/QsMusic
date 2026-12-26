package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelMotionTest {
    @Test fun slowDragUsesMeasuredHeightWithLimits() {
        assertFalse(shouldDismissPanel(55f, 140f, 0f))
        assertTrue(shouldDismissPanel(56f, 140f, 0f))
        assertFalse(shouldDismissPanel(80f, 340f, 0f))
        assertTrue(shouldDismissPanel(96f, 340f, 0f))
        assertTrue(shouldDismissPanel(104f, 800f, 0f))
    }

    @Test fun shortFastPullRequiresRealDisplacement() {
        assertFalse(shouldDismissPanel(11f, 400f, 1500f))
        assertFalse(shouldDismissPanel(12f, 400f, 779f))
        assertTrue(shouldDismissPanel(12f, 400f, 780f))
    }

    @Test fun reversingPullReturnsPanel() {
        assertFalse(shouldDismissPanel(155f, 400f, -540f))
        assertFalse(shouldDismissPanel(0f, 400f, 0f))
    }
}
