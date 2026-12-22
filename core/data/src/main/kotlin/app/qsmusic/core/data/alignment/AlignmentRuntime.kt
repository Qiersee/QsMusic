package app.qsmusic.core.data.alignment

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal object AlignmentRuntime {
    private const val JNI = "libsherpa-onnx-jni.so"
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

    // Pinned to the exact release archive. 32-bit x86 links ONNX Runtime separately.
    internal fun libraries(abi: String) = when (abi) {
        "arm64-v8a" -> listOf(Library(JNI, 26528000, "98d8000a40d5593fe0d1d9f513d6ef383c10a912a000a2158fd0869058d981bd"))
        "armeabi-v7a" -> listOf(Library(JNI, 18062344, "b0a7362fcb2b2f79a039ec2a772d15de560ba164012d9a550352864b3e1cea5f"))
        "x86_64" -> listOf(Library(JNI, 29830352, "65f8f33f2631888a35a740fed1fb7f1ef561eca5e40288d0fcc799f77be91a61"))
        "x86" -> listOf(
            Library("libonnxruntime.so", 26491148, "fcb6cd80415f7951e58fdd8158a238946dce3710d5fee492b67174d5131f9eee"),
            Library(JNI, 7930140, "139e494f116d65b691d628c6a618c2f531caffe74dddd70693d0bfd506f9e54d"),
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

    private var loaded = false

    // Called with AlignmentModels.lock held, so removal cannot race loading.
    fun load(dir: File) {
        check(installed(dir))
        if (loaded) return
        val required = libraries(abi)
        check(required.all {
            val file = File(dir, it.name)
            !file.canWrite() && it.valid(file)
        })
        required.forEach { System.load(File(dir, it.name).absolutePath) }
        loaded = true
    }
}
