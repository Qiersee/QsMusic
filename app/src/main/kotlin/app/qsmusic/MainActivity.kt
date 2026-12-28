package app.qsmusic

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat
import app.qsmusic.core.designsystem.theme.QsMusicTheme
import app.qsmusic.navigation.QsMusicApp
import dagger.hilt.android.AndroidEntryPoint
import android.graphics.Color as AndroidColor

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @javax.inject.Inject lateinit var kugou: dagger.Lazy<app.qsmusic.core.data.kugou.KugouApi>

    override fun onResume() {
        super.onResume()
        app.qsmusic.core.data.player.WebPlaybackWake.foreground()
    }

    @javax.inject.Inject lateinit var cacheCare: dagger.Lazy<app.qsmusic.core.data.offline.CacheCare>

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(5000L)
            cacheCare.get().automatic()
        }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val api = kugou.get()
            val uid = api.profile.value?.userId ?: return@launch
            if (api.rewards.value.automatic) api.claimReward(uid, automatic = true)
        }
    }

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(app.qsmusic.core.data.AppLanguage.localized(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < 33) {
            app.qsmusic.core.data.AppLanguage.localized(applicationContext).installLocalizedText()
        }

        val transparent = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        setContent {
            val rootModel: AppViewModel = hiltViewModel()
            val settings by rootModel.settings.collectAsStateWithLifecycle()
            val choice = settings.personalization.accent
            val accent = if (choice == app.qsmusic.core.model.Personalization.COVER) {
                val player: app.qsmusic.feature.player.PlayerViewModel = hiltViewModel()
                val playback = player.state.collectAsStateWithLifecycle()
                val coverOwner by androidx.compose.runtime.remember(playback) {
                    androidx.compose.runtime.derivedStateOf {
                        val t = playback.value.track
                        (t?.key ?: "") to t?.coverUrl
                    }
                }
                androidx.compose.runtime.key(coverOwner.first, coverOwner.second) {
                    app.qsmusic.core.designsystem.component.rememberCoverTint(
                        url = coverOwner.second,
                        ownerKey = coverOwner.first,
                    )
                }
            } else choice.toIntOrNull(16)?.let { androidx.compose.ui.graphics.Color(it or 0xff000000.toInt()) }
            QsMusicTheme(settings.themeMode, accent, settings.personalization.softenDarkAccent) {
                app.qsmusic.core.designsystem.theme.DisplayProvider(settings.personalization.display) {
                    app.qsmusic.core.designsystem.component.PhoneFeedback {
                        QsMusicApp { darkSurface ->
                            bars.isAppearanceLightStatusBars = !darkSurface
                            bars.isAppearanceLightNavigationBars = !darkSurface
                        }
                    }
                }
            }
        }
    }
}
