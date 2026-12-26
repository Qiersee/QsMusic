package app.qsmusic.feature.search

import app.qsmusic.core.model.UiText

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.qsmusic.core.data.player.PlayerController
import app.qsmusic.core.data.recognize.AudioCapture
import app.qsmusic.core.data.recognize.CaptureSource
import app.qsmusic.core.data.recognize.RecognizeProvider
import app.qsmusic.core.data.recognize.RecognizedSong
import app.qsmusic.core.data.recognize.SongRecognizer
import app.qsmusic.core.data.search.TrackMatcher
import app.qsmusic.core.data.settings.SettingsRepository
import app.qsmusic.core.model.PlayContext
import app.qsmusic.core.model.PlayContextKind
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RecognizePhase { Idle, Listening, Done, NotFound, Error }

data class RecognizeUiState(
    val source: CaptureSource = CaptureSource.Microphone,
    val phase: RecognizePhase = RecognizePhase.Idle,
    val level: Float = 0f,
    val results: List<RecognizedSong> = emptyList(),
    val error: String? = null,
    val needsPermission: Boolean = false,
    val needsSharing: Boolean = false,
    val resolvingKey: String? = null,
    val message: String? = null,
)

@HiltViewModel
class RecognizeViewModel @Inject constructor(
    private val capture: AudioCapture,
    private val recognizer: SongRecognizer,
    private val matcher: TrackMatcher,
    private val player: PlayerController,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(RecognizeUiState())
    val state: StateFlow<RecognizeUiState> = _state.asStateFlow()
    private var job: Job? = null
    private var autoStarted = false

    fun messageShown() = _state.update { it.copy(message = null) }

    fun screenCaptureIntent(): Intent = capture.screenCaptureIntent()

    fun setSource(source: CaptureSource) = _state.update {
        if (it.needsSharing && source != CaptureSource.System) it.copy(
            source = source, phase = if (it.results.isEmpty()) RecognizePhase.Idle else RecognizePhase.Done,
            needsSharing = false, error = null,
        ) else it.copy(source = source)
    }

    fun screenSharingDeclined() = _state.update {
        if (it.source == CaptureSource.System) it.copy(
            phase = RecognizePhase.Error, needsSharing = true, error = UiText.ScreenSharingPermissionRequired(),
        ) else it
    }

    fun autoStartIfIdle(begin: () -> Unit) {
        if (autoStarted) return
        autoStarted = true
        if (_state.value.phase == RecognizePhase.Idle && _state.value.source == CaptureSource.Microphone) begin()
    }

    fun permissionDenied() = _state.update {
        it.copy(phase = RecognizePhase.Error, needsPermission = true, needsSharing = false, error = UiText.MicrophonePermissionRequired())
    }

    fun permissionRestored() = _state.update {
        if (it.needsPermission) it.copy(
            phase = if (it.results.isEmpty()) RecognizePhase.Idle else RecognizePhase.Done,
            needsPermission = false, error = null,
        ) else it
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { if (it.phase == RecognizePhase.Listening) it.copy(phase = if (it.results.isEmpty()) RecognizePhase.Idle else RecognizePhase.Done, level = 0f) else it.copy(level = 0f) }
    }

    fun start(source: CaptureSource, projection: Intent?) {
        job?.cancel()
        _state.update { it.copy(source = source, phase = RecognizePhase.Listening, results = emptyList(), error = null, needsPermission = false, needsSharing = false, level = 0f) }
        job = viewModelScope.launch {
            val pcm = ShortArray(MAX_SECONDS * RATE)
            var size = 0
            val pending = RecognizeProvider.entries.toMutableSet()
            val found = mutableListOf<RecognizedSong>()
            val errors = mutableMapOf<RecognizeProvider, String>()
            var nextAttempt = 0
            var attempt: Job? = null
            fun finish() {
                val merged = recognizer.merge(found)
                _state.update {
                    it.copy(
                        phase = when {
                            merged.isNotEmpty() -> RecognizePhase.Done
                            errors.size >= RecognizeProvider.entries.size -> RecognizePhase.Error
                            else -> RecognizePhase.NotFound
                        },
                        results = merged, level = 0f,
                        error = errors.values.firstOrNull(),
                    )
                }
            }
            val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
            val recording = launch {
                try {
                    capture.record(source, projection).collect { chunk ->
                        val n = minOf(chunk.size, pcm.size - size)
                        chunk.copyInto(pcm, size, 0, n)
                        size += n
                        var sum = 0.0
                        for (s in chunk) sum += s.toDouble() * s
                        val rms = sqrt(sum / chunk.size) / 32768.0
                        _state.update { it.copy(level = (rms * 6).toFloat().coerceIn(0f, 1f)) }
                        val full = size >= pcm.size
                        val due = nextAttempt < ATTEMPTS.size && (full || size / RATE >= ATTEMPTS[nextAttempt])
                        if (attempt?.isActive != true && due) {
                            nextAttempt = if (full) ATTEMPTS.size else nextAttempt + 1
                            val last = nextAttempt >= ATTEMPTS.size
                            val snapshot = pcm.copyOf(size)
                            val ask = pending.toSet()
                            attempt = launch {
                                val results = recognizer.recognize(snapshot, ask)
                                for (r in results) {
                                    if (r.songs.isNotEmpty()) { found += r.songs; pending -= r.provider }
                                    else r.error?.let { e -> errors[r.provider] = "${r.provider.label}：$e" }
                                }
                                if (found.isNotEmpty() || last) finished.complete(Unit)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    finished.completeExceptionally(e)
                }
            }
            try {
                finished.await()
                recording.cancel()
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recording.cancel()
                _state.update { it.copy(phase = RecognizePhase.Error, error = e.message ?: UiText.RecordingFailed(), level = 0f) }
            }
        }
    }


    fun play(song: RecognizedSong) {
        val key = song.title + "|" + song.artistText
        if (_state.value.resolvingKey != null) return
        _state.update { it.copy(resolvingKey = key) }
        viewModelScope.launch {
            try {
                val track = resolve(song)
                if (track != null) player.playTracks(listOf(track), 0, PlayContext(UiText.IdentifyMusic(), PlayContextKind.Search))
                else _state.update { it.copy(message = UiText.NoPlayableVersionFound()) }
            } finally {
                _state.update { it.copy(resolvingKey = null) }
            }
        }
    }

    private suspend fun resolve(song: RecognizedSong): Track? {
        val allowed = player.allowedPlaybackSources()
        val order = settings.currentSettings().playbackPriority.filter { it in allowed }
        song.track?.takeIf { it.source in order.take(1) }?.let { return it }
        val query = song.asQuery()
        for (src in order) {
            val appleId = song.appleMusicId
            if (src == Source.AppleMusic && appleId != null) return query.copy(source = Source.AppleMusic, id = appleId)
            if (song.track?.source == src) return song.track
            val probe = query.copy(source = Source.entries.first { it != src }, id = "rec:" + song.title + "|" + song.artistText)
            matcher.find(probe, listOf(src))?.let { return it }
        }
        return song.track
    }

    override fun onCleared() {
        job?.cancel()
    }

    private companion object {
        const val RATE = AudioCapture.SAMPLE_RATE
        const val MAX_SECONDS = 14
        val ATTEMPTS = intArrayOf(4, 8, 12)
    }
}
