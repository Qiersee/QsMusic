package app.qsmusic.core.data

import app.qsmusic.core.data.spotify.SpotifyAuth
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerOriginTest {
    @Test fun restrictsPlayerToExactHttpsOrigin() {
        val origin = "https://music.apple.com"
        assertTrue(trustedPage("$origin/us/browse", origin))
        assertTrue(trustedPage("$origin:443/", origin))
        for (url in listOf(null, "http://music.apple.com", "$origin.example", "$origin:8443", "https://user@music.apple.com", "about:blank")) {
            assertFalse(trustedPage(url, origin))
        }
    }

    @Test fun clientIdFormat() {
        assertTrue(SpotifyAuth.validClientId("a1".repeat(16)))
        assertFalse(SpotifyAuth.validClientId(""))
        assertFalse(SpotifyAuth.validClientId("a".repeat(31)))
        assertFalse(SpotifyAuth.validClientId("a".repeat(33)))
        assertFalse(SpotifyAuth.validClientId("a".repeat(31) + "/"))
    }

    @Test fun requiresExactCallbackRoute() {
        val url = SpotifyAuth.REDIRECT_URI
        assertTrue(SpotifyAuth.isRedirect("$url?code=example&state=example"))
        assertFalse(SpotifyAuth.isRedirect("$url/other?code=example"))
        assertFalse(SpotifyAuth.isRedirect("$url?code=example#fragment"))
        assertFalse(SpotifyAuth.isRedirect(url.replace("8989", "8990")))
    }
}
