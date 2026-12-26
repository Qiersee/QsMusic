package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayPermissionTest {
    @Test fun missingPermissionRequiresAnExplicitRequest() {
        assertEquals(OverlayAction.Request, overlayAction(true, false, false))
        assertEquals(OverlayAction.Enable, overlayAction(true, true, false))
    }

    @Test fun disablingNeverOpensSettings() {
        for (grant in listOf(false, true)) assertEquals(OverlayAction.Disable, overlayAction(false, grant, false))
    }

    @Test fun duplicateTapCannotLaunchTwice() {
        assertEquals(OverlayAction.Ignore, overlayAction(true, false, true))
        assertEquals(OverlayAction.Ignore, overlayAction(true, true, true))
    }

    @Test fun onlyAnExplicitSuccessfulReturnCommits() {
        assertTrue(completeOverlayRequest(pending = true, granted = true))
        assertFalse(completeOverlayRequest(pending = true, granted = false))
        assertFalse(completeOverlayRequest(pending = false, granted = true))
        assertFalse(completeOverlayRequest(pending = false, granted = false))
    }
}
