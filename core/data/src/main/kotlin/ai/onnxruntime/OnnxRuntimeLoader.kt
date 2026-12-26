package ai.onnxruntime

import java.io.File
import java.util.EnumSet

/**
 * Loads the verified on-demand ONNX Runtime native libraries from app-private storage
 * and initializes [OnnxRuntime] without bundling `libonnxruntime*.so` inside the APK.
 */
internal object OnnxRuntimeLoader {
    private const val ORT_API_VERSION = 31
    private const val ORT_TRAINING_API_VERSION = 23

    @Volatile private var bootstrapped = false

    @Synchronized
    fun loadFrom(dir: File) {
        if (bootstrapped) return
        val core = File(dir, "libonnxruntime.so")
        val jni = File(dir, "libonnxruntime4j_jni.so")
        check(core.isFile && jni.isFile) { "Missing ONNX Runtime libraries in $dir" }

        System.load(core.absolutePath)
        System.load(jni.absolutePath)

        val cls = OnnxRuntime::class.java
        val initApi = cls.getDeclaredMethod("initialiseAPIBase", Int::class.javaPrimitiveType).apply { isAccessible = true }
        val apiHandle = initApi.invoke(null, ORT_API_VERSION) as Long
        check(apiHandle != 0L) { "ONNX Runtime API version $ORT_API_VERSION initialization failed" }

        val initTrain = cls.getDeclaredMethod("initialiseTrainingAPIBase", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val trainHandle = initTrain.invoke(null, apiHandle, ORT_TRAINING_API_VERSION) as Long

        val initCompile = cls.getDeclaredMethod("initialiseCompileAPIBase", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val compileHandle = initCompile.invoke(null, apiHandle) as Long

        val initProviders = cls.getDeclaredMethod("initialiseProviders", Long::class.javaPrimitiveType)
            .apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val providers = initProviders.invoke(null, apiHandle) as EnumSet<OrtProvider>

        val initVersion = cls.getDeclaredMethod("initialiseVersion").apply { isAccessible = true }
        val version = initVersion.invoke(null) as String

        OnnxRuntime.ortApiHandle = apiHandle
        OnnxRuntime.ortTrainingApiHandle = trainHandle
        OnnxRuntime.ortCompileApiHandle = compileHandle
        OnnxRuntime.trainingEnabled = trainHandle != 0L
        OnnxRuntime.providers = providers

        cls.getDeclaredField("version").apply { isAccessible = true }.set(null, version)
        cls.getDeclaredField("loaded").apply { isAccessible = true }.setBoolean(null, true)
        bootstrapped = true
    }
}
