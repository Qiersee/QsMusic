package app.qsmusic.core.data.local

import app.qsmusic.core.data.Failure
import app.qsmusic.core.data.ProviderException
import app.qsmusic.core.data.classifyDataError
import app.qsmusic.core.model.DiagnosticDetail
import app.qsmusic.core.model.FailureKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface LocalScanOutcome {
    data class Success(val tracks: List<Track>) : LocalScanOutcome
    data object PermissionDenied : LocalScanOutcome
    data class Failed(val detail: DiagnosticDetail) : LocalScanOutcome
}

sealed interface LocalScanStatus {
    data object Idle : LocalScanStatus
    data object Scanning : LocalScanStatus
    data class PermissionRequired(val permanentlyDenied: Boolean) : LocalScanStatus
    data object Empty : LocalScanStatus
    data class Ready(val count: Int) : LocalScanStatus
    data class Failed(val detail: DiagnosticDetail, val hasCachedTracks: Boolean) : LocalScanStatus
}

class LocalScanFailedException(val detail: DiagnosticDetail) : Exception(detail.kind.name)

class LocalScanStore {
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _status = MutableStateFlow<LocalScanStatus>(LocalScanStatus.Idle)
    val status: StateFlow<LocalScanStatus> = _status.asStateFlow()

    suspend fun scan(
        hasPermission: () -> Boolean,
        queryTracks: suspend () -> List<Track>,
    ): LocalScanOutcome {
        if (!hasPermission()) {
            val prevPermanent = (_status.value as? LocalScanStatus.PermissionRequired)?.permanentlyDenied ?: false
            _tracks.value = emptyList()
            _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = prevPermanent)
            return LocalScanOutcome.PermissionDenied
        }
        _status.value = LocalScanStatus.Scanning
        return try {
            val result = queryTracks()
            if (!hasPermission()) {
                _tracks.value = emptyList()
                _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = false)
                return LocalScanOutcome.PermissionDenied
            }
            _tracks.value = result
            _status.value = if (result.isEmpty()) LocalScanStatus.Empty else LocalScanStatus.Ready(result.size)
            LocalScanOutcome.Success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            _tracks.value = emptyList()
            _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = false)
            LocalScanOutcome.PermissionDenied
        } catch (e: ProviderException) {
            if (e.failure == Failure.PermissionRequired) {
                _tracks.value = emptyList()
                _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = false)
                LocalScanOutcome.PermissionDenied
            } else {
                val detail = classifyDataError(e, Source.Local)
                _status.value = LocalScanStatus.Failed(detail, hasCachedTracks = _tracks.value.isNotEmpty())
                LocalScanOutcome.Failed(detail)
            }
        } catch (e: Exception) {
            val detail = classifyDataError(e, Source.Local)
            if (detail.kind == FailureKind.PermissionRequired) {
                _tracks.value = emptyList()
                _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = false)
                LocalScanOutcome.PermissionDenied
            } else {
                _status.value = LocalScanStatus.Failed(detail, hasCachedTracks = _tracks.value.isNotEmpty())
                LocalScanOutcome.Failed(detail)
            }
        }
    }

    fun onPermissionDeniedByUser(permanentlyDenied: Boolean) {
        _tracks.value = emptyList()
        _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = permanentlyDenied)
    }

    fun syncPermission(granted: Boolean): Boolean {
        val current = _status.value
        if (!granted) {
            val hadTracks = _tracks.value.isNotEmpty()
            _tracks.value = emptyList()
            if (hadTracks || current is LocalScanStatus.Ready || current is LocalScanStatus.Empty || current is LocalScanStatus.Failed) {
                _status.value = LocalScanStatus.PermissionRequired(permanentlyDenied = false)
            }
            return false
        }
        val newlyGranted = current is LocalScanStatus.PermissionRequired
        if (newlyGranted) {
            _status.value = LocalScanStatus.Idle
        }
        return newlyGranted
    }
}
