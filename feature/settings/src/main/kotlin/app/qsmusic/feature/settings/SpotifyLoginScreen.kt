package app.qsmusic.feature.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import app.qsmusic.core.designsystem.theme.QsText as Text
import app.qsmusic.core.model.UiText

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.spotify.SpotifyApi
import app.qsmusic.core.data.spotify.SpotifyAuth
import app.qsmusic.core.designsystem.component.GlassPage
import app.qsmusic.core.designsystem.component.GlassPillButton
import app.qsmusic.core.designsystem.component.PillButton
import app.qsmusic.core.designsystem.theme.Qs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SpotifyLoginState(val working: Boolean = false, val error: String? = null, val done: Boolean = false)

@HiltViewModel
class SpotifyLoginViewModel @Inject constructor(
    private val auth: SpotifyAuth,
    private val api: SpotifyApi,
) : ViewModel() {
    val configured get() = auth.clientId.isNotBlank()
    fun cancelLogin() = auth.cancelLogin()
    fun newAuthorizeUrl(): String = auth.authorizeUrl()

    fun fail(message: String) { _state.value = SpotifyLoginState(error = message) }

    fun clearError() { _state.value = SpotifyLoginState() }

    private val _state = MutableStateFlow(SpotifyLoginState())
    val state: StateFlow<SpotifyLoginState> = _state

    fun finish(url: String) {
        if (_state.value.working) return
        _state.value = SpotifyLoginState(working = true)
        viewModelScope.launch {
            runCatching {
                auth.finishLogin(url)
                runCatching { api.me() }.getOrNull()?.let(auth::saveProfile)
            }.onSuccess { _state.value = SpotifyLoginState(done = true) }
                .onFailure { _state.value = SpotifyLoginState(error = UiText.SignInFailed()) }
        }
    }
}

@Composable
fun SpotifyLoginScreen(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onOpenFeatures: () -> Unit = {},
    viewModel: SpotifyLoginViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var launched by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(SpotifyLoginActivity.Contract()) { result ->
        when (result) {
            null -> { viewModel.cancelLogin(); onBack() }
            SpotifyLoginActivity.CONFIGURATION -> {
                viewModel.cancelLogin()
                viewModel.fail(UiText.SpotifySetup() + "\n" + SpotifyAuth.REDIRECT_URI)
            }
            SpotifyLoginActivity.RENDERER_GONE -> { viewModel.cancelLogin(); viewModel.fail("Spotify: " + UiText.SignInPageClosedUnexpectedlyTryAgain()) }
            else -> viewModel.finish(result)
        }
    }
    fun authorize() {
        if (state.working || state.done) return
        launched = true
        viewModel.clearError()
        runCatching { launcher.launch(viewModel.newAuthorizeUrl()) }.onFailure {
            viewModel.cancelLogin()
            viewModel.fail(UiText.SignInFailed())
        }
    }
    LaunchedEffect(Unit) {
        if (!viewModel.configured) viewModel.fail(UiText.Disabled())
        else if (!launched) authorize()
    }
    LaunchedEffect(state.done) { if (state.done) onLoggedIn() }

    GlassPage(
        onBack = onBack,
        contentPadding = contentPadding,
        actions = { backdrop -> GlassPillButton(backdrop, UiText.EnabledFeatures(), onOpenFeatures) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val error = state.error
            if (error != null) {
                Text(error, style = MaterialTheme.typography.bodyLarge, color = Qs.colors.secondaryLabel, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                if (viewModel.configured) PillButton(UiText.Retry(), onClick = { authorize() })
                PillButton(UiText.EnabledFeatures(), onClick = onOpenFeatures)
            } else {
                CircularProgressIndicator(color = Qs.colors.action)
            }
        }
    }
}
