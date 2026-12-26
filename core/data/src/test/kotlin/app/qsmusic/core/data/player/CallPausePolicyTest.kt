package app.qsmusic.core.data.player

import android.media.AudioManager
import org.junit.Assert.*
import org.junit.Test

class CallPausePolicyTest {
    @Test fun voiceChatInterruptsOnceAndAllowsManualResume() {
        val policy = CallPausePolicy()
        val chat = AudioManager.MODE_IN_COMMUNICATION
        assertTrue(policy.shouldPause(chat, true))
        assertFalse(policy.shouldPause(chat, false))
        repeat(6) { assertFalse(policy.shouldPause(chat, true)) }
        assertFalse(policy.shouldPause(AudioManager.MODE_NORMAL, true))
        assertTrue(policy.shouldPause(chat, true))
        policy.reset(chat)
        assertFalse(policy.shouldPause(chat, true))
    }

    @Test fun incomingAndActivePhoneCallsStillBlockEveryResume() {
        val policy = CallPausePolicy()
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL, AudioManager.MODE_CALL_SCREENING)) {
            policy.reset(mode)
            assertFalse(policy.shouldPause(mode, false))
            repeat(3) { assertTrue(policy.shouldPause(mode, true)) }
        }
    }
}
