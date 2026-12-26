package app.qsmusic.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisabledActionGuardTest {

    @Test
    fun disabledControlNeverInvokesCallbackOrHapticAcrossTouchKeyboardAndSemantics() {
        var calls = 0
        var haptics = 0

        val touch = dispatchControlActivation(enabled = false, fromTouch = true, onActivate = { calls++ }, onHaptic = { haptics++ })
        val keyboard = dispatchControlActivation(enabled = false, fromTouch = false, onActivate = { calls++ }, onHaptic = { haptics++ })
        val semantic = dispatchIfEnabled(enabled = false) { calls++ }

        assertFalse(touch.executed)
        assertFalse(touch.hapticFired)
        assertFalse(keyboard.executed)
        assertFalse(keyboard.hapticFired)
        assertFalse(semantic)
        assertEquals(0, calls)
        assertEquals(0, haptics)
    }

    @Test
    fun reenablingFiresExactlyOnceAndKeyboardDoesNotVibrate() {
        var calls = 0
        var haptics = 0

        val kb = dispatchControlActivation(enabled = true, fromTouch = false, onActivate = { calls++ }, onHaptic = { haptics++ })
        assertTrue(kb.executed)
        assertFalse(kb.hapticFired)
        assertEquals(1, calls)
        assertEquals(0, haptics)

        val touch = dispatchControlActivation(enabled = true, fromTouch = true, onActivate = { calls++ }, onHaptic = { haptics++ })
        assertTrue(touch.executed)
        assertTrue(touch.hapticFired)
        assertEquals(2, calls)
        assertEquals(1, haptics)
    }
}
