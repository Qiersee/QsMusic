package app.qsmusic.core.data.spotify

import app.qsmusic.core.data.spotify.nativeplayback.NativeGrantProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Only consulted for explicit native playback. */
@Module
@InstallIn(SingletonComponent::class)
internal interface NativePlaybackModule {
    @Binds fun grants(source: SpotifyMediaProvider): NativeGrantProvider
}
