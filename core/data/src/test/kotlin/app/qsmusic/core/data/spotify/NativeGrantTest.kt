package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.spotify.nativeplayback.NativeGrant
import org.junit.Assert.*
import org.junit.Test

class NativeGrantTest {
    private val url = "https://media.example.test/sample?signature=private"
    private fun grant(media: String = url, license: String = url) =
        NativeGrant("track", "account", media, license, 1234L)

    @Test fun requiresExactIdentityAndRemainingLifetime() {
        val g = grant()
        assertTrue(g.validFor("track", "account", 1233))
        assertFalse(g.validFor("track", "account", 1234))
        assertFalse(g.validFor("other", "account", 1233))
        assertFalse(g.validFor("track", "other", 1233))
        assertFalse(NativeGrant("", "", url, url, 1234).validFor("", "", 1))
    }

    @Test fun rejectsUnsafeAddressesForBothRequests() {
        for (bad in listOf("", "http://test", "https:///path", "file:///private", "https://user@host",
            "https://host#fragment", "https://host:0", "https://host:65536", "https://bad host")) {
            assertFalse(grant(media = bad).validFor("track", "account", 10))
            assertFalse(grant(license = bad).validFor("track", "account", 10))
        }
    }

    @Test fun diagnosticsOmitUrls() {
        assertFalse(grant().toString().contains("signature"))
    }
}
