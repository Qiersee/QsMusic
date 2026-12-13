package app.qsmusic.feature.settings

import app.qsmusic.core.model.UiText

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.netease.NeteaseAccount
import app.qsmusic.core.data.netease.NeteaseApi
import app.qsmusic.core.data.netease.NeteaseException
import app.qsmusic.core.model.QrStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NeteaseLoginUiState(

    val qrContent: String? = null,
    val status: String = UiText.LoadingQrCode(),
    val loggedIn: Boolean = false,
)

@HiltViewModel
class NeteaseLoginViewModel @Inject constructor(
    private val api: NeteaseApi,
    private val account: NeteaseAccount,
) : ViewModel() {
    private val _state = MutableStateFlow(NeteaseLoginUiState())
    val state: StateFlow<NeteaseLoginUiState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        _state.value = NeteaseLoginUiState()
        job = viewModelScope.launch {
            val (key, content) = runCatching { api.createQrLogin() }.getOrElse {
                _state.update { s -> s.copy(status = UiText.CouldnTLoadQrCode() + ": " + it.describe()) }
                return@launch
            }
            _state.update { it.copy(qrContent = content, status = UiText.ScanWithTheApp(UiText.NetEaseMusic())) }
            while (true) {
                delay(2_000)
                val check = runCatching { api.checkQrLogin(key) }.getOrElse {
                    _state.update { s -> s.copy(status = UiText.CouldnTCheckSignInStatus() + ": " + it.describe()) }
                    continue
                }
                when (check.status) {
                    QrStatus.Waiting -> Unit
                    QrStatus.Scanned -> _state.update { it.copy(status = UiText.ScannedConfirmOnYourPhone()) }
                    QrStatus.Expired -> {
                        _state.update { it.copy(status = UiText.QrCodeExpiredRefreshToTryAgain()) }
                        return@launch
                    }
                    QrStatus.Confirmed -> {
                        account.refresh()
                        _state.update { it.copy(status = UiText.SignedInSuccessfully(), loggedIn = true) }
                        return@launch
                    }
                    QrStatus.Unknown -> _state.update { it.copy(status = check.message ?: UiText.UnknownStatus()) }
                }
            }
        }
    }
}

private fun Throwable.describe(): String = when (this) {
    is NeteaseException -> if (code > 0) "$message ($code)" else message.orEmpty()
    else -> "${javaClass.simpleName}：$message"
}
