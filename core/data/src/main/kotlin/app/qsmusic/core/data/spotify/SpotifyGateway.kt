package app.qsmusic.core.data.spotify

import app.qsmusic.core.model.Track
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

interface SpotifyGateway {
    val connected: StateFlow<Boolean>
    suspend fun relink(track: Track): Track? = null
    suspend fun searchTracks(query: String): List<Track>
}

class WebSpotifyGateway @Inject constructor(
    private val auth: SpotifyAuth,
    private val api: SpotifyApi,
) : SpotifyGateway {
    override val connected: StateFlow<Boolean> = auth.loggedIn
    override suspend fun relink(track: Track): Track? = api.relink(track)
    override suspend fun searchTracks(query: String): List<Track> =
        if (!auth.loggedIn.value) emptyList() else api.searchTracks(query)
}
