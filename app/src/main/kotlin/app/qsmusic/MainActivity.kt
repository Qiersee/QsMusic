package app.qsmusic

import android.Manifest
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
            val app: AppViewModel = hiltViewModel()
            val settings by app.settings.collectAsStateWithLifecycle()
            val barStyle = when (settings.themeMode) {
                ThemeMode.Light -> SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                ThemeMode.Dark -> SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                ThemeMode.System -> SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            }
            LaunchedEffect(barStyle) {
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                reapplyStatusBarIconRequests(window)
            }
            QsMusicTheme(settings.themeMode) {
                QsMusicApp()
            }
        }
    }
}
