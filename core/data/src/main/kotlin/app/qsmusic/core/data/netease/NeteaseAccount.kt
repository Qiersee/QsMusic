package app.qsmusic.core.data.netease

import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.model.NeteaseProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NeteaseAccount @Inject constructor(
    private val api: NeteaseApi,
    @AppScope private val scope: CoroutineScope,
) {
    private val _profile = MutableStateFlow<NeteaseProfile?>(null)
    val profile: StateFlow<NeteaseProfile?> = _profile.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        if (api.isLoggedIn) refresh()
    }

    fun refresh() {
        scope.launch {
            runCatching { api.profile() }
                .onSuccess { _profile.value = it; _error.value = null }
                .onFailure { _error.value = it.message }
        }
    }

    fun logout() {
        api.logout()
        _profile.value = null
    }
}
