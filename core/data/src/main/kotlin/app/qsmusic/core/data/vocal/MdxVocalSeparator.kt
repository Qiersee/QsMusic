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
    private val inLeft = FloatArray(Stft6144.CHUNK_SAMPLES)
    private val inRight = FloatArray(Stft6144.CHUNK_SAMPLES)
    private val outLeft = FloatArray(Stft6144.CHUNK_SAMPLES)
    private val outRight = FloatArray(Stft6144.CHUNK_SAMPLES)

    override fun windowSamplesFor(modelSampleRate: Int): Int = Stft6144.CHUNK_SAMPLES

    override fun useSampleRate(modelSampleRate: Int): Boolean = true

    override fun separateWindow(input: FloatArray, validFrames: Int, output: FloatArray) {
        val n = Stft6144.CHUNK_SAMPLES
        require(input.size >= n * 2 && output.size >= n * 2)
        for (i in 0 until n) {
            inLeft[i] = input[i * 2]
            inRight[i] = input[i * 2 + 1]
        }
        stft.forwardToTensor(inLeft, tensorBuf, reOffset = 0, imOffset = PLANE_SIZE)
        stft.forwardToTensor(inRight, tensorBuf, reOffset = 2 * PLANE_SIZE, imOffset = 3 * PLANE_SIZE)

        val fb = FloatBuffer.wrap(tensorBuf)
        val outputData = OnnxTensor.createTensor(env, fb, INPUT_SHAPE).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor), setOf(outputName)).use { result ->
                val outTensor = result[0] as OnnxTensor
                val outBuf = outTensor.floatBuffer
                val arr = FloatArray(4 * PLANE_SIZE)
                outBuf.get(arr)
                arr
            }
        }

        stft.inverseFromTensor(outputData, reOffset = 0, imOffset = PLANE_SIZE, out = outLeft)
        stft.inverseFromTensor(outputData, reOffset = 2 * PLANE_SIZE, imOffset = 3 * PLANE_SIZE, out = outRight)

        for (i in 0 until n) {
            output[i * 2] = (outLeft[i] * COMPENSATE).coerceIn(-1.5f, 1.5f)
            output[i * 2 + 1] = (outRight[i] * COMPENSATE).coerceIn(-1.5f, 1.5f)
        }
    }

    override fun close() {
        runCatching { session.close() }
        runCatching { options.close() }
    }
}
