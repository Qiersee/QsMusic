package app.qsmusic.core.data.vocal

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer

/**
 * Legacy ONNX UVR MDX-Net (`UVR_MDXNET_3_9662.onnx`, `dim_f = 2048`, `dim_t = 256`, `n_fft = 6144`,
 * `hop = 1024`, `sample_rate = 44100`, `compensate = 1.035`), now wired directly into the bit-exact
 * in-line `VocalStream` pipeline as a fallback when only the legacy model is installed.
 */
internal class MdxVocalSeparator(modelFile: File, threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)) : StreamingVocalSeparator {
    companion object {
        const val SAMPLE_RATE = 44100
        private const val COMPENSATE = 1.035f
        private const val PLANE_SIZE = Stft6144.DIM_F * Stft6144.DIM_T // 524,288
        private val INPUT_SHAPE = longArrayOf(1L, 4L, Stft6144.DIM_F.toLong(), Stft6144.DIM_T.toLong())
    }

    override val estimatedMemoryMb: Int = 180
    override val defaultOverlapPercent: Int = 12
    override val labelZh: String = "旧版 MDX"
    override val labelEn: String = "Legacy MDX"

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val options: OrtSession.SessionOptions = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setInterOpNumThreads(1)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        runCatching { addXnnpack(mapOf("intra_op_num_threads" to threads.toString())) }
    }
    private val session: OrtSession = env.createSession(modelFile.absolutePath, options)
    private val inputName: String = session.inputNames.first()
    private val outputName: String = session.outputNames.first()
    private val stft = Stft6144()

    private val tensorBuf = FloatArray(4 * PLANE_SIZE)
    private val channelPcm = FloatArray(Stft6144.CHUNK_SAMPLES)

    override fun windowSamplesFor(modelSampleRate: Int): Int = Stft6144.CHUNK_SAMPLES

    override fun useSampleRate(modelSampleRate: Int): Boolean = true

    override fun separateInPlace(pcm: FloatArray, validFrames: Int, stillCurrent: () -> Boolean): Boolean {
        val n = Stft6144.CHUNK_SAMPLES
        require(pcm.size >= n * 2)
        for (ch in 0..1) {
            for (i in 0 until n) channelPcm[i] = pcm[i * 2 + ch]
            val offset = ch * 2 * PLANE_SIZE
            stft.forwardToTensor(channelPcm, tensorBuf, reOffset = offset, imOffset = offset + PLANE_SIZE)
        }

        if (!stillCurrent()) return false
        val fb = FloatBuffer.wrap(tensorBuf)
        OnnxTensor.createTensor(env, fb, INPUT_SHAPE).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor), setOf(outputName)).use { result ->
                if (!stillCurrent()) return false
                val outTensor = result[0] as OnnxTensor
                // Inference has finished. The input tensor is no longer read by the model.
                outTensor.floatBuffer.get(tensorBuf)
            }
        }

        for (ch in 0..1) {
            val offset = ch * 2 * PLANE_SIZE
            stft.inverseFromTensor(tensorBuf, reOffset = offset, imOffset = offset + PLANE_SIZE, out = channelPcm)
            for (i in 0 until n) pcm[i * 2 + ch] = (channelPcm[i] * COMPENSATE).coerceIn(-1.5f, 1.5f)
        }
        return true
    }

    override fun close() {
        runCatching { session.close() }
        runCatching { options.close() }
    }
}
