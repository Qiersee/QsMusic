package app.qsmusic.core.data.di

import android.util.Log
import app.qsmusic.core.data.spotify.WebSpotifyGateway
import app.qsmusic.core.data.spotify.SpotifyGateway
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AppScope

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides @Singleton @AppScope
    fun appScope(): CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +

            CoroutineExceptionHandler { _, error -> Log.e("QsMusic", "background task failed", error) },
    )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingModule {
    @Binds abstract fun spotify(impl: WebSpotifyGateway): SpotifyGateway
}
