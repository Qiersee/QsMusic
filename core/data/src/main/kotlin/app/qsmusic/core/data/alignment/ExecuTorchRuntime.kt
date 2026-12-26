package app.qsmusic.core.data.alignment

import com.facebook.soloader.nativeloader.NativeLoader
import com.facebook.soloader.nativeloader.NativeLoaderDelegate
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Verified on-demand native library installer & loader for ExecuTorch 1.5.1
 * (shared by Neri Lyric Alignment v3 and NVS v4 vocal separation).
 * Libraries are extracted into app-private read-only storage and verified by SHA-256
 * before loading; zero ExecuTorch `.so` files are bundled inside the APK.
 */
internal object ExecuTorchRuntime {
    internal data class Lib(val name: String, val sha256: String)
    internal data class Archive(val url: String, val bytes: Long, val sha256: String, val libs: List<Lib>)

    private const val BASE_URL = "https://github.com/cwuom/NeriPlayer/releases/download/vocal-separation-v4/"

    private fun arm64Libs(etSha: String) = listOf(
        Lib("libc++_shared.so", "3e852764502d06e0cf1080d532ae7c608b7649d946a3a9d7e84e3d4b7d683214"),
        Lib("libfbjni.so", "a9e35ba55d3f956920281f519385f8a72475ee24819799cb08375fdd4cce2b22"),
        Lib("libexecutorch.so", etSha),
    )

    private val arm64Original = Archive(
        url = BASE_URL + "nvs-runtime-executorch-1.5.1-arm64-v8a.zip",
        bytes = 3_745_197L,
        sha256 = "aa7071fc3817b0a769e3d99a1cc544630cfcb8798601059696900264158e6e41",
        libs = arm64Libs("fdc7a5f29c8d9e62789dfa6a988585e43149d1682c7d04d230f77c7d7ee46f6a"),
    )

    private val arm64Baseline = Archive(
        url = BASE_URL + "nvs-runtime-executorch-1.5.1-arm64-v8a-baseline.zip",
        bytes = 2_835_056L,
        sha256 = "ba6a55e98bac9223fd86d709a08ffd4095ae6c509cf0a3ecc3f28e812b298916",
        libs = arm64Libs("71f5ead5c8c8e726b4f3a397cfb6f8c6f836d3c83e37963f79077313e39895fc"),
    )

    private val arm64Sme = Archive(
        url = BASE_URL + "nvs-runtime-executorch-1.5.1-arm64-v8a-sme.zip",
        bytes = 2_331_003L,
        sha256 = "3d74cfc40040f8ad5758bebfeba6ae8082fe5bff4a6068193297cd17450c56d4",
        libs = arm64Libs("0114f65921eef8fd8ddb47fe32a3b3d6abf9ed81804a89988bd5b63fea09b9db"),
    )

    private val x86_64 = Archive(
        url = BASE_URL + "nvs-runtime-executorch-1.5.1-x86_64.zip",
        bytes = 4_672_790L,
        sha256 = "3aa5b98325fc3486956416e5760d0f68348b8d0ccf504a75d53d3c0495f3dc7c",
        libs = listOf(
            Lib("libc++_shared.so", "0a2c7afa35b183fdd5a3cb20e2080ad54cbea06c2a4f0bc8f122cb7d1e9e0b9f"),
            Lib("libfbjni.so", "a51410366a0394e05bc04052cfb237c70dcf7d4d53a56e1d00a041436cb0b653"),
            Lib("libexecutorch.so", "017c46b98ac9e52acc6ced3f0a4e52146e22e81cc5fb15b1f81320ffee460b6c"),
        ),
    )

    private fun readCpuFeatures(): List<Set<String>> = runCatching {
        File("/proc/cpuinfo").readLines()
            .filter { it.startsWith("Features") }
            .map { line -> line.substringAfter(':').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet() }
    }.getOrDefault(emptyList())

    val abi: String by lazy {
        if (!android.os.Process.is64Bit()) return@lazy ""
        android.os.Build.SUPPORTED_64_BIT_ABIS.firstOrNull { it == "arm64-v8a" || it == "x86_64" }.orEmpty()
    }

    fun selectArchive(architecture: String = abi): Archive? = when (architecture) {
        "arm64-v8a" -> {
            val cores = readCpuFeatures()
            val runsOriginal = cores.isEmpty() || cores.all { "atomics" in it && ("sme2" !in it || "sme" in it) }
            if (!runsOriginal) arm64Baseline
            else if (cores.isNotEmpty() && cores.all { "sme" in it && "sme2" !in it }) arm64Sme
            else arm64Original
        }
        "x86_64" -> x86_64
        else -> null
    }

    private fun acceptedBuilds(architecture: String): List<Archive> = when (architecture) {
        "arm64-v8a" -> listOf(arm64Original, arm64Baseline, arm64Sme)
        "x86_64" -> listOf(x86_64)
        else -> emptyList()
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buf = ByteArray(65536)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun validArchiveFor(sha: String, architecture: String = abi): Archive? =
        acceptedBuilds(architecture).firstOrNull { it.sha256 == sha }

    suspend fun extract(zipFile: File, target: File, archive: Archive) {
        ZipFile(zipFile).use { zip ->
            for (lib in archive.libs) {
                currentCoroutineContext().ensureActive()
                val entry = requireNotNull(zip.getEntry(lib.name)) { "Missing ${lib.name} in ExecuTorch archive" }
                val dest = File(target, lib.name)
                check(dest.createNewFile())
                dest.outputStream().use { out ->
                    check(dest.setReadOnly())
                    zip.getInputStream(entry).use { it.copyTo(out, 65536) }
                    out.fd.sync()
                }
                check(sha256(dest) == lib.sha256) { "Digest mismatch for ${lib.name}" }
            }
        }
    }

    fun installed(dir: File, architecture: String = abi): Boolean {
        if (!dir.isDirectory) return false
        return acceptedBuilds(architecture).any { build ->
            build.libs.all { lib -> File(dir, lib.name).let { it.isFile && it.length() > 0 } }
        }
    }

    @Volatile private var loaded = false

    @Synchronized
    fun load(dir: File, architecture: String = abi) {
        if (loaded) return
        val build = acceptedBuilds(architecture).firstOrNull { candidate ->
            candidate.libs.all { lib ->
                val f = File(dir, lib.name)
                f.isFile && !f.canWrite() && sha256(f) == lib.sha256
            }
        } ?: error("Trusted ExecuTorch libraries not found in $dir")

        // Load in strict dependency order: libc++_shared -> libfbjni -> libexecutorch
        for (lib in build.libs) {
            System.load(File(dir, lib.name).absolutePath)
        }
        if (!NativeLoader.isInitialized()) {
            NativeLoader.init(object : NativeLoaderDelegate {
                override fun loadLibrary(shortName: String, flags: Int): Boolean {
                    val file = File(dir, "lib$shortName.so")
                    if (file.isFile) {
                        System.load(file.absolutePath)
                        return true
                    }
                    System.loadLibrary(shortName)
                    return true
                }

                override fun getLibraryPath(libName: String): String =
                    File(dir, "lib${libName.removePrefix("lib").removeSuffix(".so")}.so").absolutePath

                override fun getSoSourcesVersion(): Int = 0
            })
        }
        loaded = true
    }
}
