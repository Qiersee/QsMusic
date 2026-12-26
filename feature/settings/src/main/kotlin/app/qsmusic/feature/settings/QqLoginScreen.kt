package app.qsmusic.feature.settings

import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.qsmusic.core.data.qq.QqMusicApi
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.theme.Qs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

data class QqLoginState(val error: String? = null, val done: Boolean = false)

@HiltViewModel
class QqLoginViewModel @Inject constructor(
    private val qq: QqMusicApi,
) : ViewModel() {
    private val _state = MutableStateFlow(QqLoginState())
    val state: StateFlow<QqLoginState> = _state

    val expired get() = qq.profile.value?.expired == true

    fun save(cookie: String, uin: String) {
        qq.saveCookie(cookie, uin)
        _state.value = QqLoginState(done = true)
    }

    fun fail(msg: String) { _state.value = QqLoginState(error = msg) }
    fun clearError() { _state.value = QqLoginState() }
}

@Composable
fun QqLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: QqLoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var launched by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(QqLoginActivity.Contract()) { result ->
        when {
            result == null -> onBack()
            result.rendererGone -> viewModel.fail("QQ Music: " + UiText.SignInPageClosedUnexpectedlyTryAgain())
            else -> viewModel.save(result.cookie, result.uin)
        }
    }
    LaunchedEffect(Unit) {
        if (!launched) { launched = true; launcher.launch(viewModel.expired) }
    }
    LaunchedEffect(state.done) { if (state.done) onLoggedIn() }

    GlassPage(
        onBack = onBack,
        contentPadding = contentPadding,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val error = state.error
            if (error != null) {
                Text(error, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                PillButton(UiText.Retry(), onClick = { viewModel.clearError(); launcher.launch(viewModel.expired) })
            } else {
                CircularProgressIndicator(color = Qs.colors.action)
            }
        }
    }
}
