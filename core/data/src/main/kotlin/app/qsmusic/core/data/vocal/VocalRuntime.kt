package app.qsmusic.core.data.vocal

import ai.onnxruntime.OnnxRuntimeLoader
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Verified on-demand native library installer & loader for official
 * `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` (MIT License).
 */
internal object VocalRuntime {
    private const val CORE = "libonnxruntime.so"
    private const val JNI = "libonnxruntime4j_jni.so"

    internal data class Library(val name: String, val bytes: Long, val digest: String) {
        fun valid(file: File): Boolean {
            if (!file.isFile || file.length() != bytes || file.canonicalFile != File(file.parentFile!!.canonicalFile, name)) return false
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { stream ->
                val buffer = ByteArray(65536)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    hash.update(buffer, 0, count)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it) } == digest
        }
    }

    internal fun libraries(abi: String) = when (abi) {
        "arm64-v8a" -> listOf(
            Library(CORE, 36307784, "cdb41e8b7d0e3cb5e000c705e9904979c3b11de6e4614d2e4398e04ae8dcb1bb"),
            Library(JNI, 122192, "9fcb6da1a9f6e76949a3a4e5902010d67c3db359b6b3e319b7c3b92c5db2e86e"),
        )
        "armeabi-v7a" -> listOf(
            Library(CORE, 25791836, "082422326f55cf41b97818a319175489cff44aadbc745d629ad30098079c8b55"),
            Library(JNI, 89588, "62d0904ed2d3f8e3875542a71ead1018c3f82471ac3ae60eaf5d14162bde61f1"),
        )
        "x86_64" -> listOf(
            Library(CORE, 44970184, "d2f52d67e8c27c999d13ada4f2edd9b7d8aab5e8cf0afe59c825f01b990ea767"),
            Library(JNI, 109432, "24c31eeee2d8dc5abb470f032e53ea3c53fc2657dfc2fdfd5f5984a35ea61028"),
        )
        "x86" -> listOf(
            Library(CORE, 43328156, "ace22f5a3294db59a74ef684444af208159dc154a3cb922c1ca8d25fb62709dd"),
            Library(JNI, 102684, "14a6771f45228b0830d16361f481144e03ce086e625e5c1df3dbe57ea0f72c92"),
        )
        else -> emptyList()
    }

    val abi by lazy {
        val supported = if (android.os.Process.is64Bit()) android.os.Build.SUPPORTED_64_BIT_ABIS
        else android.os.Build.SUPPORTED_32_BIT_ABIS
        supported.firstOrNull { libraries(it).isNotEmpty() }.orEmpty()
    }

    suspend fun extract(archive: File, target: File, architecture: String = abi) {
        val entries = libraries(architecture)
        require(entries.isNotEmpty())
        ZipFile(archive).use { zip ->
            for (lib in entries) {
                currentCoroutineContext().ensureActive()
                val entry = requireNotNull(zip.getEntry("jni/$architecture/${lib.name}"))
                check(entry.size == lib.bytes)
                val dest = File(target, lib.name)
                check(dest.createNewFile())
                dest.outputStream().use { out ->
                    check(dest.setReadOnly())
                    zip.getInputStream(entry).use { input -> check(input.copyTo(out, 65536) == lib.bytes) }
                    out.fd.sync()
                }
                check(lib.valid(dest))
            }
        }
    }

    fun installed(dir: File): Boolean {
        val required = libraries(abi)
        return required.isNotEmpty() && required.all { File(dir, it.name).length() == it.bytes }
    }

    @Volatile private var loaded = false

    fun load(dir: File) {
        check(installed(dir))
        if (loaded) return
        val required = libraries(abi)
        check(required.all {
            val file = File(dir, it.name)
            !file.canWrite() && it.valid(file)
        })
        OnnxRuntimeLoader.loadFrom(dir)
        loaded = true
    }
}
