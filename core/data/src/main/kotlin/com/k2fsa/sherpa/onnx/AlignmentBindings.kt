package com.k2fsa.sherpa.onnx

// JNI contract of sherpa-onnx 2.0.4. Native code is loaded only by the verified installer.
// Names, field types and array constructors are used directly by JNI and must survive R8.
internal class ForcedAlignmentOptions(
    val beam: Float = 10f, val retryBeam: Float = 40f, val transitionScale: Float = 1f,
    val selfLoopScale: Float = .1f, val acousticScale: Float = .1f,
)

internal class ForcedAlignerConfig(
    val modelDir: String, val lexicon: String,
    val options: ForcedAlignmentOptions = ForcedAlignmentOptions(), val debug: Boolean = false,
)

internal class AlignmentInterval(val start: Float, val end: Float, val text: String)
internal class AlignmentTier(val name: String, val intervals: Array<AlignmentInterval>)
internal class ForcedAlignmentResult(val duration: Float, val tiers: Array<AlignmentTier>, val textGrid: String)

internal class OfflineStream(private val ptr: Long) {
    init { check(ptr != 0L) }
    fun acceptWaveform(audio: FloatArray, rate: Int) = acceptWaveform(ptr, audio, rate)
    fun release() = delete(ptr)
    fun handle() = ptr
    private external fun acceptWaveform(ptr: Long, audio: FloatArray, rate: Int)
    private external fun delete(ptr: Long)
}

internal class ForcedAligner(config: ForcedAlignerConfig) {
    private val ptr = newFromFile(config)
    init { check(ptr != 0L) }
    fun createStream() = OfflineStream(createStream(ptr))
    fun compute(stream: OfflineStream, text: String) = compute(ptr, stream.handle(), text)
    fun release() = delete(ptr)
    private external fun newFromFile(config: ForcedAlignerConfig): Long
    private external fun createStream(ptr: Long): Long
    private external fun compute(ptr: Long, stream: Long, text: String): ForcedAlignmentResult
    private external fun delete(ptr: Long)
}
