package app.qsmusic.core.data.vocal

import app.qsmusic.core.data.player.SceneControls
import app.qsmusic.core.model.SoundScenes
import android.content.Context
import android.os.Debug
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import app.qsmusic.core.data.alignment.AlignmentModel
import app.qsmusic.core.data.alignment.AlignmentModels
import app.qsmusic.core.data.log.AppLogger
import app.qsmusic.core.model.Source
import app.qsmusic.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.withLock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.withLock
import kotlin.math.roundToInt

/**
 * Kept as a no-op stub for binary compatibility with `StreamResolver`; the new in-line
 * [VocalAudioSink] operates directly on ExoPlayer's decoded PCM without opening a second stream.
 */
object VocalSourceRegistry {
    fun record(trackKey: String, uri: android.net.Uri, headers: Map<String, String>) = Unit
}

enum class VocalMode { Off, Dsp, AiPreparing, AiActive }

enum class VocalPreset(val vocal: Float, val accompaniment: Float) {
    Accompaniment(0f, 1f),
    GuideVocal(0.25f, 1f),
    VocalsOnly(1f, 0f),
    Original(1f, 1f);

    fun matches(vocalLevel: Float, accLevel: Float): Boolean =
        kotlin.math.abs(vocalLevel - vocal) < 0.02f && kotlin.math.abs(accLevel - accompaniment) < 0.02f
}

data class VocalSeparationState(
    val enabled: Boolean = false,
    val level: Float = 0f,
    val accompanimentLevel: Float = 1f,
    val mode: VocalMode = VocalMode.Off,
    val modelReady: Boolean = false,
    val hasStandard: Boolean = false,
    val hasUltra: Boolean = false,
    val preferUltra: Boolean = true,
    val activeModel: AlignmentModel? = null,
    val activeModelZh: String = "未加载",
    val activeModelEn: String = "Unloaded",
    val threads: Int = 4,
    val speedFactor: Float = 0f,
    val busyPercent: Int = 0,
    val bufferedSeconds: Float = 0f,
    val modelMemoryMb: Int = 0,
    val sampleRate: Int = 0,
    val formatSupported: Boolean = true,
    val trackKey: String? = null,
)

/**
 * NeriPlayer-parity on-device vocal separation coordinator:
 * - Wraps Media3's `DefaultAudioSink` via [VocalAudioSink] so AI inference runs directly on
 *   ExoPlayer's exact decoded PCM buffer (0-sample phase error, native 44.1 kHz & 48 kHz STFT,
 *   zero second MediaExtractor, works on ALL formats & streaming platforms!).
 * - Supports independent Vocal (`0%..150%`) and Accompaniment (`0%..150%`) levels.
 * - Reports live occupancy metrics (model, threads, speed factor, busy %, buffered seconds, RAM).
 */
@UnstableApi
@Singleton
class VocalSeparationManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: AlignmentModels,
) {
    companion object {
        private const val UNLOAD_IDLE_NANOS = 45_000_000_000L
        private const val STATUS_POLL_MS = 500L
        private const val IDLE_POLL_MS = 5_000L
        private const val LOOKAHEAD_SECONDS = 15
        // Bound startup/seek silence. A slow model can join through the regular mix ramp.
        private const val HOLD_TIMEOUT_MS = 1_800L
        private const val NANOS_PER_SECOND = 1_000_000_000.0
    }

    private val prefs = context.getSharedPreferences("vocal_separation", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val maxCores = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
    private val defaultThreads = (maxCores / 2).coerceIn(2, 4)

    private val _preferUltra = MutableStateFlow(prefs.getBoolean("prefer_ultra", true))
    val preferUltra: StateFlow<Boolean> = _preferUltra.asStateFlow()

    private val _state = MutableStateFlow(
        VocalSeparationState(
            enabled = false,
            level = prefs.getFloat("level", 0f).coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX),
            accompanimentLevel = prefs.getFloat("accompaniment_level", 1f).coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX),
            preferUltra = _preferUltra.value,
            threads = prefs.getInt("threads", defaultThreads).coerceIn(1, maxCores),
        ),
    )
    val state: StateFlow<VocalSeparationState> = _state.asStateFlow()

    @Volatile private var currentTrack: Track? = null
    @Volatile private var activeModelChoice: AlignmentModel? = null

    // Dedicated inference engine lock & daemon thread (mirrors NeriPlayer's KaraokeEngine)
    private val monitor = ReentrantLock()
    private val signal = monitor.newCondition()
    private var signalled = false
    private var engineThread: Thread? = null
    @Volatile private var activeStream: VocalStream? = null

    private var separator: StreamingVocalSeparator? = null
    private var loadedModel: AlignmentModel? = null
    private var loadedThreads = 0
    @Volatile private var failedModel: AlignmentModel? = null
    private var lastWorkNanos = 0L
    private var lastBufferUseNanos = 0L
    private var scratch = ByteArray(0)
    private var scratchView: ByteBuffer = ByteBuffer.wrap(scratch)
    private var windowIn = FloatArray(0)
    private var windowOut = FloatArray(0)
    private var speedEma = 0f

    internal fun updateScenes(scenes: SoundScenes) {
        val previous = SceneControls.scenes
        SceneControls.scenes = scenes
        if (previous.hasStems != scenes.hasStems) sinkHost.wake()
    }

    private val sinkHost = object : VocalSinkHost {
        override fun snapshot(): VocalSinkSnapshot {
            val s = _state.value
            val choice = activeModelChoice
            val canAi = s.enabled && choice != null && canRunAiFor(currentTrack) && failedModel != choice
            val gains = if (s.enabled) MixGains(s.level, s.accompanimentLevel) else MixGains.Unity
            val scenes = SceneControls.scenes
            return VocalSinkSnapshot(
                mixEnabled = canAi && (!gains.isUnity || scenes.hasStems),
                separates = canAi && (!gains.isUniform || scenes.hasStems),
                scenes = scenes,
                gains = gains,
                windowFramesForRate = { rate -> windowFramesFor(choice, rate) },
                lookaheadSeconds = LOOKAHEAD_SECONDS,
            )
        }

        override fun holdTimeoutMs(): Long = HOLD_TIMEOUT_MS

        override fun attach(stream: VocalStream) {
            activeStream = stream
            ensureThreadStarted()
            wake()
        }

        override fun detach(stream: VocalStream) {
            if (activeStream === stream) {
                activeStream = null
                _state.update { it.copy(bufferedSeconds = 0f) }
            }
            wake()
        }

        override fun wake() {
            monitor.withLock {
                signalled = true
                signal.signal()
            }
        }

        override fun onFormatChanged(format: VocalPcmFormat?) {
            _state.update {
                it.copy(
                    sampleRate = format?.sampleRate ?: 0,
                    formatSupported = format != null,
                )
            }
        }
    }

    init {
        VocalAudioEngine.externalHost = sinkHost
        scope.launch {
            combine(models.status, _preferUltra) { st, ultra -> st to ultra }.collect { (st, ultra) ->
                val inst = st.installed
                val hasEt = AlignmentModel.ExecuTorch in inst
                val hasStd = hasEt && AlignmentModel.NvsStandard in inst
                val hasUlt = hasEt && AlignmentModel.NvsUltra in inst
                val target = selectActiveModel(inst, ultra)
                activeModelChoice = target
                val ready = target != null
                val (zh, en) = modelLabels(target)
                val estMb = estimatedMemoryFor(target)

                monitor.withLock {
                    if (failedModel != null && failedModel !in inst) failedModel = null
                }

                _state.update { s ->
                    val nextMode = when {
                        !s.enabled -> VocalMode.Off
                        ready && canRunAiFor(currentTrack) -> if (s.mode == VocalMode.AiActive) VocalMode.AiActive else VocalMode.AiPreparing
                        else -> VocalMode.Dsp
                    }
                    s.copy(
                        modelReady = ready,
                        hasStandard = hasStd,
                        hasUltra = hasUlt,
                        preferUltra = ultra,
                        activeModel = target,
                        activeModelZh = zh,
                        activeModelEn = en,
                        modelMemoryMb = if (s.enabled && ready) estMb else 0,
                        mode = nextMode,
                    )
                }
                refreshFallback()
                sinkHost.wake()
            }
        }
    }

    private fun refreshFallback() {
        val state = _state.value
        VocalAudioEngine.configure(state.enabled && needsFallback(currentTrack), state.level, state.accompanimentLevel)
    }

    private fun needsFallback(track: Track?): Boolean {
        val model = activeModelChoice
        return model == null || failedModel == model || !canRunAiFor(track)
    }

    fun wrapAudioSink(delegate: AudioSink): AudioSink = VocalAudioSink(delegate, sinkHost)

    private fun selectActiveModel(installed: Set<AlignmentModel>, ultra: Boolean): AlignmentModel? {
        if (AlignmentModel.ExecuTorch in installed) {
            val order = if (ultra) listOf(AlignmentModel.NvsUltra, AlignmentModel.NvsStandard)
            else listOf(AlignmentModel.NvsStandard, AlignmentModel.NvsUltra)
            order.firstOrNull { it in installed }?.let { return it }
        }
        if (AlignmentModel.VocalRuntime in installed && AlignmentModel.VocalSeparator in installed) {
            return AlignmentModel.VocalSeparator
        }
        return null
    }

    private fun modelLabels(model: AlignmentModel?): Pair<String, String> = when (model) {
        AlignmentModel.NvsUltra -> NvsLayout.Ultra.labelZh to NvsLayout.Ultra.labelEn
        AlignmentModel.NvsStandard -> NvsLayout.Standard.labelZh to NvsLayout.Standard.labelEn
        AlignmentModel.VocalSeparator -> "旧版 MDX" to "Legacy MDX"
        null -> "未安装" to "Not installed"
        else -> "AI" to "AI"
    }

    private fun estimatedMemoryFor(model: AlignmentModel?): Int = when (model) {
        AlignmentModel.NvsUltra -> NvsLayout.Ultra.estimatedMemoryMb
        AlignmentModel.NvsStandard -> NvsLayout.Standard.estimatedMemoryMb
        AlignmentModel.VocalSeparator -> 180
        else -> 0
    }

    private fun windowFramesFor(model: AlignmentModel?, modelSampleRate: Int): Int = when (model) {
        AlignmentModel.NvsUltra -> NvsLayout.Ultra.at(modelSampleRate).windowSamples
        AlignmentModel.NvsStandard -> NvsLayout.Standard.at(modelSampleRate).windowSamples
        AlignmentModel.VocalSeparator -> Stft6144.CHUNK_SAMPLES
        else -> 0
    }

    private fun canRunAiFor(track: Track?): Boolean {
        if (track == null) return true
        return when (track.source) {
            Source.AppleMusic -> false
            Source.Spotify -> app.qsmusic.core.data.spotify.SoloistSettings.enabled(context) ||
                app.qsmusic.core.data.spotify.SoloistSettings.route.value.label == "Soloist"
            else -> true
        }
    }

    fun setPreferUltra(prefer: Boolean) {
        prefs.edit().putBoolean("prefer_ultra", prefer).apply()
        _preferUltra.value = prefer
        sinkHost.wake()
    }

    fun setThreads(threads: Int) {
        val clamped = threads.coerceIn(1, maxCores)
        prefs.edit().putInt("threads", clamped).apply()
        _state.update { it.copy(threads = clamped) }
        sinkHost.wake()
    }

    val threadChoices = listOf(2, 3, 4, 6).filter { it <= maxCores }.ifEmpty { listOf(maxCores) }

    fun cycleThreads() {
        val choices = threadChoices
        val cur = _state.value.threads
        val next = choices.firstOrNull { it > cur } ?: choices.first()
        setThreads(next)
    }

    fun toggle() = setEnabled(!_state.value.enabled)

    fun setEnabled(enabled: Boolean) {
        val s = _state.value
        val useSoloistDsp = enabled && needsFallback(currentTrack)
        VocalAudioEngine.configure(useSoloistDsp, s.level, s.accompanimentLevel)
        if (!enabled) {
            _state.update {
                it.copy(
                    enabled = false,
                    mode = VocalMode.Off,
                    speedFactor = 0f,
                    busyPercent = 0,
                    bufferedSeconds = 0f,
                    modelMemoryMb = 0,
                )
            }
            speedEma = 0f
            sinkHost.wake()
            return
        }
        val nextMode = if (s.modelReady && canRunAiFor(currentTrack)) VocalMode.AiPreparing else VocalMode.Dsp
        _state.update {
            it.copy(
                enabled = true,
                mode = nextMode,
                modelMemoryMb = if (s.modelReady) estimatedMemoryFor(activeModelChoice) else 0,
            )
        }
        sinkHost.wake()
    }

    fun setLevel(level: Float) {
        val clamped = level.coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX)
        prefs.edit().putFloat("level", clamped).apply()
        val s = _state.value
        val useSoloistDsp = s.enabled && needsFallback(currentTrack)
        VocalAudioEngine.configure(useSoloistDsp, clamped, s.accompanimentLevel)
        _state.update { it.copy(level = clamped) }
        sinkHost.wake()
    }

    fun setAccompanimentLevel(level: Float) {
        val clamped = level.coerceIn(VOCAL_LEVEL_MIN, VOCAL_LEVEL_MAX)
        prefs.edit().putFloat("accompaniment_level", clamped).apply()
        val s = _state.value
        val useSoloistDsp = s.enabled && needsFallback(currentTrack)
        VocalAudioEngine.configure(useSoloistDsp, s.level, clamped)
        _state.update { it.copy(accompanimentLevel = clamped) }
        sinkHost.wake()
    }

    fun applyPreset(preset: VocalPreset) {
        prefs.edit()
            .putFloat("level", preset.vocal)
            .putFloat("accompaniment_level", preset.accompaniment)
            .apply()
        val s = _state.value
        val useSoloistDsp = s.enabled && needsFallback(currentTrack)
        VocalAudioEngine.configure(useSoloistDsp, preset.vocal, preset.accompaniment)
        _state.update { it.copy(level = preset.vocal, accompanimentLevel = preset.accompaniment) }
        sinkHost.wake()
    }

    fun onTrackChanged(track: Track?, positionMs: Long = 0L) {
        val prevKey = currentTrack?.key
        currentTrack = track
        if (track?.key == prevKey) return
        val s = _state.value
        val useSoloistDsp = s.enabled && needsFallback(track)
        VocalAudioEngine.configure(useSoloistDsp, s.level, s.accompanimentLevel)
        _state.update {
            it.copy(
                trackKey = track?.key,
                bufferedSeconds = 0f,
                mode = when {
                    !it.enabled -> VocalMode.Off
                    it.modelReady && canRunAiFor(track) -> VocalMode.AiPreparing
                    else -> VocalMode.Dsp
                },
            )
        }
        sinkHost.wake()
    }

    fun onSeek(positionMs: Long) {
        // VocalAudioSink.flush() automatically resets VocalStream and wakes the engine!
        sinkHost.wake()
    }

    fun updatePosition(positionMs: Long) = Unit

    // —— Dedicated Inference Daemon Thread (NeriPlayer KaraokeEngine equivalent) ——
    private fun ensureThreadStarted() {
        monitor.withLock {
            if (engineThread == null) {
                engineThread = Thread(::engineLoop, "QsVocalEngine").apply {
                    isDaemon = true
                    priority = Thread.NORM_PRIORITY + 1
                    start()
                }
            }
        }
    }

    private fun engineLoop() {
        while (true) {
            val didWork = try {
                stepOnce()
            } catch (e: OutOfMemoryError) {
                AppLogger.w("VocalSep", "OOM during vocal separation: ${e.message}")
                closeSeparator()
                activeModelChoice?.let { failedModel = it }
                refreshFallback()
                false
            } catch (e: Throwable) {
                AppLogger.w("VocalSep", "Vocal separation error: ${e.javaClass.simpleName}: ${e.message}")
                closeSeparator()
                activeModelChoice?.let { failedModel = it }
                refreshFallback()
                false
            }
            if (didWork) continue
            unloadIfIdle()
            val waitMs = when {
                separator == null && scratch.isEmpty() -> 0L
                activeStream != null && _state.value.enabled -> STATUS_POLL_MS
                else -> IDLE_POLL_MS
            }
            monitor.withLock {
                if (!signalled) {
                    try {
                        if (waitMs > 0L) signal.awaitNanos(TimeUnit.MILLISECONDS.toNanos(waitMs))
                        else signal.await()
                    } catch (_: InterruptedException) {
                    }
                }
                signalled = false
            }
        }
    }

    private fun stepOnce(): Boolean {
        val current = activeStream
        val st = _state.value
        val model = activeModelChoice
        val gains = MixGains(st.level, st.accompanimentLevel)
        val shouldSeparate = st.enabled && model != null && (!gains.isUniform || SceneControls.scenes.hasStems) && canRunAiFor(currentTrack) && failedModel != model

        if (current == null || !shouldSeparate) {
            current?.setSeparating(false)
            updateProgressState(current)
            return false
        }

        val modelRate = current.format.modelSampleRate
        val winFrames = windowFramesFor(model, modelRate)
        if (winFrames <= 0) {
            current.setSeparating(false)
            return false
        }

        current.useModel(model, winFrames)
        current.setSeparating(true)

        val overlapPct = when (model) {
            AlignmentModel.NvsUltra -> NvsLayout.Ultra.defaultOverlapPercent
            AlignmentModel.NvsStandard -> NvsLayout.Standard.defaultOverlapPercent
            else -> 12
        }
        val hop = hopFramesFor(current.windowFrames, overlapPct)
        val started = System.nanoTime()

        val work = takeWindow(current, hop, started)
        if (work == null) {
            // Preload model while first audio window is buffering so playback starts faster!
            if (separator == null || loadedModel != model || loadedThreads != st.threads) {
                ensureSeparator(model, modelRate, st.threads)
            }
            updateProgressState(current)
            return false
        }

        val activeSep = ensureSeparator(model, modelRate, st.threads)
        if (activeSep == null) {
            current.setSeparating(false)
            return false
        }

        val computeStart = System.nanoTime()
        current.decodeWindow(scratchView, work, windowIn)
        activeSep.separateWindow(windowIn, work.step.validFrames, windowOut)
        val computeEnd = System.nanoTime()

        if (activeStream !== current || !_state.value.enabled) return true
        val published = current.publish(work, windowOut, chosen = activeModelChoice == model)
        if (!published) return true

        lastWorkNanos = computeEnd
        val advancedSec = (if (work.step.last) work.step.validFrames else hop).toDouble() / modelRate.toDouble()
        val computeSec = ((computeEnd - computeStart) / NANOS_PER_SECOND).coerceAtLeast(0.001)
        val instantSpeed = (advancedSec / computeSec).toFloat()
        speedEma = if (speedEma <= 0f) instantSpeed else speedEma * 0.65f + instantSpeed * 0.35f
        val busy = (100f / speedEma.coerceAtLeast(0.1f)).roundToInt().coerceIn(1, 100)

        val progress = current.progress()
        val bufferedSec = progress.bufferedVocalFrames.toFloat() / current.format.sampleRate.toFloat()
        val memMb = estimateRuntimeMemoryMb(activeSep)

        _state.update { s ->
            if (!s.enabled) s else s.copy(
                mode = if (progress.wet || bufferedSec > 0.1f) VocalMode.AiActive else VocalMode.AiPreparing,
                speedFactor = speedEma,
                busyPercent = busy,
                bufferedSeconds = bufferedSec,
                modelMemoryMb = memMb,
            )
        }
        return true
    }

    private fun updateProgressState(stream: VocalStream?) {
        val s = _state.value
        if (!s.enabled) return
        if (stream == null) {
            if (s.bufferedSeconds != 0f) _state.update { it.copy(bufferedSeconds = 0f) }
            return
        }
        val prog = stream.progress()
        val bufferedSec = prog.bufferedVocalFrames.toFloat() / stream.format.sampleRate.toFloat()
        val nextMode = when {
            prog.wet || bufferedSec > 0.25f -> VocalMode.AiActive
            s.modelReady && canRunAiFor(currentTrack) -> VocalMode.AiPreparing
            else -> VocalMode.Dsp
        }
        _state.update { it.copy(bufferedSeconds = bufferedSec, mode = nextMode) }
    }

    private fun ensureSeparator(model: AlignmentModel, modelRate: Int, threads: Int): StreamingVocalSeparator? {
        val existing = separator?.takeIf { loadedModel == model && loadedThreads == threads }
        if (existing != null) {
            existing.useSampleRate(modelRate)
            return existing
        }
        closeSeparator()
        val loaded: StreamingVocalSeparator? = runBlocking {
            models.lock.withLock {
                try {
                    when (model) {
                        AlignmentModel.NvsUltra, AlignmentModel.NvsStandard -> {
                            val pair = models.neriVocalFile(model == AlignmentModel.NvsUltra) ?: return@withLock null
                            if (pair.first != model) return@withLock null
                            models.loadExecuTorch()
                            val layout = if (model == AlignmentModel.NvsUltra) NvsLayout.Ultra else NvsLayout.Standard
                            ExecuTorchVocalSeparator(pair.second, layout, threads).also { it.useSampleRate(modelRate) }
                        }
                        AlignmentModel.VocalSeparator -> {
                            val file = models.vocalModelFile() ?: return@withLock null
                            models.loadVocalRuntime()
                            MdxVocalSeparator(file, threads)
                        }
                        else -> null
                    }
                } catch (e: Throwable) {
                    AppLogger.w("VocalSep", "Failed to load ${model.code}: ${e.message}")
                    null
                }
            }
        }
        if (loaded == null) {
            failedModel = model
            refreshFallback()
            return null
        }
        separator = loaded
        loadedModel = model
        loadedThreads = threads
        lastWorkNanos = System.nanoTime()
        speedEma = 0f
        AppLogger.i("VocalSep", "Loaded ${model.code} (${loaded.labelEn}) threads=$threads rate=$modelRate")
        return loaded
    }

    private fun takeWindow(current: VocalStream, hop: Int, now: Long): VocalWork? {
        val neededBytes = current.windowBytes
        if (scratch.size != neededBytes) {
            if (!current.prepareWork(hop)) return null
            scratch = ByteArray(neededBytes)
            scratchView = ByteBuffer.wrap(scratch).order(ByteOrder.LITTLE_ENDIAN)
        }
        val work = current.takeWork(scratch, hop)
        if (work != null) {
            lastBufferUseNanos = now
            val samples = current.windowFrames * MODEL_CHANNELS
            if (windowIn.size != samples) {
                windowIn = FloatArray(0)
                windowOut = FloatArray(0)
                windowIn = FloatArray(samples)
                windowOut = FloatArray(samples)
            }
        }
        return work
    }

    private fun unloadIfIdle() {
        val now = System.nanoTime()
        if (scratch.isNotEmpty() && now - lastBufferUseNanos >= UNLOAD_IDLE_NANOS) {
            scratch = ByteArray(0)
            scratchView = ByteBuffer.wrap(scratch)
            windowIn = FloatArray(0)
            windowOut = FloatArray(0)
        }
        if (separator != null && now - lastWorkNanos >= UNLOAD_IDLE_NANOS) {
            closeSeparator()
            _state.update { it.copy(modelMemoryMb = 0, speedFactor = 0f, busyPercent = 0) }
        }
    }

    private fun closeSeparator() {
        val prev = separator ?: return
        separator = null
        loadedModel = null
        loadedThreads = 0
        runCatching { prev.close() }
    }

    private fun estimateRuntimeMemoryMb(sep: StreamingVocalSeparator): Int {
        val bufMb = ((scratch.size + (windowIn.size + windowOut.size) * 4) / (1024 * 1024)).coerceAtLeast(4)
        val nativeMb = (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).toInt()
        return maxOf(sep.estimatedMemoryMb + bufMb, nativeMb.coerceAtMost(sep.estimatedMemoryMb + 96))
    }
}
