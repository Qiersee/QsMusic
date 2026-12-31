package app.qsmusic.core.data.qq

import org.junit.Assert.*
import org.junit.Test

class QqSessionTest {
    @Test fun signedIdentityMayUseADifferentMusicId() {
        assertTrue(QqSession.verified("42", "0", "o00042"))
        assertFalse(QqSession.verified("42", "142", null))
        assertFalse(QqSession.verified("42", "42x", "0"))
        assertTrue(QqSession.expired(true, "0", false))
        assertFalse(QqSession.expired(false, "503", false))
        assertTrue(QqSession.expired(false, "-100", false))
    }
    @Test fun rejectsExpiredPollUntilCredentialsChange() {
        val old = "uin=o0042; qm_keyst=mock_session_a"
        val denied = QqSession.musicKeys(listOf(old))
        assertNull(QqSession.read(listOf(old), denied))
        val fresh = QqSession.read(listOf(old, "wxuin=61; qqmusic_key=mock_session_b; qm_keyst=mock_session_a"), denied)
        assertEquals("61", fresh?.second)
        assertFalse(fresh!!.first.contains("mock_session_a"))
    }

    @Test fun neverMixesPartialHeadersOrLetsParentOverride() {
        assertNull(QqSession.read(listOf("uin=42","qm_keyst=mock_session_a")))
        assertNull(QqSession.read(listOf("uin=o000; qm_keyst=mock_session_a")))
        val ok = QqSession.read(listOf("uin=o0042; qm_keyst=mock_session_a; qm_keyst=mock_session_b"))
        assertEquals("42", ok?.second)
        assertFalse(ok!!.first.contains("mock_session_b"))
    }

    @Test fun profileFailureAloneDoesNotOverwriteVerifiedLogin() {
        assertFalse(QqSession.expired(true, "-100", true))
        assertTrue(QqSession.expired(false, "1000", false))
        assertTrue(QqSession.expired(true, null, false))
        assertFalse(QqSession.expired(false, null, false))
    }
}
