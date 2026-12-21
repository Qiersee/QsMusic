package app.qsmusic

import android.Manifest
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.designsystem.component.reapplyStatusBarIconRequests
import app.qsmusic.core.designsystem.theme.QsMusicTheme
import app.qsmusic.core.model.ThemeMode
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

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val api = kugou.get()
            val uid = api.profile.value?.userId ?: return@launch
            if (api.rewards.value.automatic) api.claimReward(uid, automatic = true)
        }
    }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(app.qsmusic.core.data.AppLanguage.localized(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < 33) {
            app.qsmusic.core.data.AppLanguage.localized(applicationContext).installLocalizedText()
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val rootModel: AppViewModel = hiltViewModel()
            val settings by rootModel.settings.collectAsStateWithLifecycle()
            val barStyle = when (settings.themeMode) {
                ThemeMode.Light -> SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                ThemeMode.Dark -> SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                ThemeMode.System -> SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            }
            LaunchedEffect(barStyle) {
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                reapplyStatusBarIconRequests(window)
            }
            val choice = settings.personalization.accent
            val accent = if (choice == app.qsmusic.core.model.Personalization.COVER) {
                val player: app.qsmusic.feature.player.PlayerViewModel = hiltViewModel()
                val playback = player.state.collectAsStateWithLifecycle()
                val cover by androidx.compose.runtime.remember(playback) {
                    androidx.compose.runtime.derivedStateOf { playback.value.track?.coverUrl }
                }
                androidx.compose.runtime.key(cover) {
                    app.qsmusic.core.designsystem.component.rememberCoverTint(cover)
                }
            } else choice.toIntOrNull(16)?.let { androidx.compose.ui.graphics.Color(it or 0xff000000.toInt()) }
            QsMusicTheme(settings.themeMode, accent) {
                app.qsmusic.core.designsystem.theme.DisplayProvider(settings.personalization.display) {
                    QsMusicApp()
                }
            }
        }
    }
}
