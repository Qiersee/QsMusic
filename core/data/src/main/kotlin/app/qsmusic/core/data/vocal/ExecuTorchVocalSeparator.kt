package app.qsmusic.core.data.vocal

import org.pytorch.executorch.DType
import org.pytorch.executorch.EValue
import org.pytorch.executorch.Module
import org.pytorch.executorch.Tensor
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Common interface for real-time streaming vocal separators (ExecuTorch NVS v4 & legacy ONNX MDX-Net).
 * Operates on stereo interleaved float windows (`windowSamples * 2`) matching NeriPlayer's exact pipeline.
 */
internal interface StreamingVocalSeparator : Closeable {
    val estimatedMemoryMb: Int
    val defaultOverlapPercent: Int
    val labelZh: String
    val labelEn: String
    fun windowSamplesFor(modelSampleRate: Int): Int
    fun useSampleRate(modelSampleRate: Int): Boolean
    // The worker owns the window. Both models finish reading PCM before replacing it.
    // Return false when a seek or stream replacement invalidated the work.
    fun separateInPlace(pcm: FloatArray, validFrames: Int, stillCurrent: () -> Boolean): Boolean
}

/**
 * Runs `cwuom/NeriPlayer` NVS v4 vocal separation models (`nvs-m-v1.pte` & `nvs-p-v5.pte`) via
 * on-demand PyTorch ExecuTorch 1.5.1, supporting native 44.1 kHz & 48 kHz with ZERO resampling!
 */
internal class ExecuTorchVocalSeparator(
    modelFile: File,
    val layout: NvsLayout,
    initialRate: Int,
    threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
) : StreamingVocalSeparator {
    override val estimatedMemoryMb: Int = layout.estimatedMemoryMb
    override val defaultOverlapPercent: Int = layout.defaultOverlapPercent
    override val labelZh: String = layout.labelZh
    override val labelEn: String = layout.labelEn

    private val module: Module = Module.load(modelFile.absolutePath, Module.LOAD_MODE_MMAP, threads).also { m ->
        var ok = false
        try {
            m.loadMethod("forward")
            ok = true
        } finally {
            if (!ok) m.destroy()
        }
    }

    private var stft: Power2Stft = Power2Stft(layout.at(initialRate))
    private val totalFloats = 4 * layout.planeSize
    private val inputBuf: FloatBuffer = ByteBuffer.allocateDirect(totalFloats * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val inputTensor: Tensor = Tensor.fromBlob(
        inputBuf,
        longArrayOf(1L, 4L, layout.bins.toLong(), layout.frames.toLong()),
    )
    private val inputValue = EValue.from(inputTensor)

    override fun windowSamplesFor(modelSampleRate: Int): Int = layout.at(modelSampleRate).windowSamples

    override fun useSampleRate(modelSampleRate: Int): Boolean {
        if (modelSampleRate == stft.geometry.sampleRate) return true
        val next = layout.at(modelSampleRate)
        if (next != stft.geometry) {
            stft = Power2Stft(next)
        }
        return true
    }

    override fun separateInPlace(pcm: FloatArray, validFrames: Int, stillCurrent: () -> Boolean): Boolean {
        require(pcm.size >= stft.geometry.windowSamples * 2)
        val gain = stft.analyzeInterleaved(pcm, validFrames, inputBuf)
        if (!stillCurrent()) return false
        val outTensor = module.forward(inputValue).firstOrNull()?.toTensor()
            ?: error("NVS model returned no tensor")
        if (!stillCurrent()) return false
        check(outTensor.dtype() == DType.FLOAT) { "Unexpected NVS output dtype ${outTensor.dtype()}" }
        // forward is synchronous. On the copy path the input storage is free until next analysis.
        val outBuf = (outTensor.getRawDataBuffer() as? FloatBuffer)?.takeIf { it.isDirect }
            ?: inputBuf.also { it.clear(); outTensor.copyDataInto(it); it.rewind() }
        stft.synthesizeInterleaved(outBuf, gain, pcm)
        return true
    }

    override fun close() {
        runCatching { module.destroy() }
    }
}
