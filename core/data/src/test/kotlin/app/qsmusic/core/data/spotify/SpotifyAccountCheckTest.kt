package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.spotify.nativeplayback.NativePlayback
import org.junit.Assert.*
import org.junit.Test

class SpotifyAccountCheckTest {
    @Test fun missingProductAllowsServerCheckWithoutAssumingPremium() {
        for (product in listOf(null, "", " ", "unknown", "null")) {
            val state = spotifyPremium(product)
            assertNull(state)
            SpotifyAccountCheck.verify(true, state)
        }
    }

    @Test fun explicitFreeIsDistinctFromMissingProduct() {
        for (product in listOf("free", "open")) {
            val error = assertThrows(NativePlayback.Rejected::class.java) {
                SpotifyAccountCheck.verify(true, spotifyPremium(product))
            }
            assertEquals(NativePlayback.Failure.ACCOUNT, error.stage)
            assertEquals(-3, error.status)
        }
    }

    @Test fun premiumPreserved() {
        val state = spotifyPremium(" Premium ")
        assertEquals(true, state)
        SpotifyAccountCheck.verify(true, state)
    }

    @Test fun changedAccountNeverUsesOldSession() {
        for (state in listOf(true, false, null)) {
            val error = assertThrows(NativePlayback.Rejected::class.java) {
                SpotifyAccountCheck.verify(false, state)
            }
            assertEquals(-2, error.status)
        }
    }
}
