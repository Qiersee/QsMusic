package app.qsmusic.core.data.alignment

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class AlignmentModel(
    val code: String,
    val bytes: Long,
    val sha: String,
    val credit: String,
    val legacy: Boolean = false,
) {
    ExecuTorch("executorch-1.5.1", 3_745_197L, "aa7071fc3817b0a769e3d99a1cc544630cfcb8798601059696900264158e6e41", "PyTorch ExecuTorch / NeriPlayer · BSD-3"),
    NeriLyricAlign("neri-lyric-alignment-v3", 8_661_328L, "", "cwuom / NeriPlayer · CC BY-NC-SA 4.0"),
    NvsStandard("nvs-m-v1", 26_636_672L, "ec4d847ff9dd4ec3f5d56d9dcb8f80bfca0de9ff04e52a5d8a39749a9a28e756", "cwuom / NeriPlayer · GPL-3.0"),
    NvsUltra("nvs-p-v5", 109_215_552L, "a2237ef7d292945c6da89a76433feba6029e7d1e0f925a2eeb1472e68ae4dfa2", "cwuom / musetric Mel-Band RoFormer · CC BY-NC-SA 4.0"),
    Japanese("Kuromoji IPADIC 0.9.0", 13_343_016L, "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6", "Atilika · Apache 2.0 · NAIST"),

    Runtime("sherpa-onnx-2.0.4", 42_076_452L, "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087", "k2-fsa · Apache-2.0", legacy = true),
    Mandarin("zh-large-pinyin", 32_230_603L, "bd2d0d58eb847cb640f7d757354f136f0675beca111a9accc6259c71d4e7e4f5", "lars76 · MIT", legacy = true),
    English("english-mfa-v3.1.0", 47_559_669L, "945eb4c4a7e620c10ec26d85976b8c9a4221c5d739e01260893acecc0fa81f1f", "Montreal Forced Aligner · CC BY 4.0", legacy = true),
    VocalRuntime("onnxruntime-1.32.0", 59_335_382L, "8e8dbb412ed4939675a157702f0c1e3621b436a645af7f7244536ac20bfad628", "Microsoft · MIT", legacy = true),
    VocalSeparator("UVR_MDXNET_3_9662", 29_704_740L, "2139f8df7302e33ca8d3b36bbe20509e6e2a5cf959f79cde5698177683cd9c70", "UVR / k2-fsa · MIT", legacy = true);

    val source get() = when (this) {
        ExecuTorch -> "https://github.com/cwuom/NeriPlayer/releases/tag/vocal-separation-v4"
        NeriLyricAlign -> "https://github.com/cwuom/neri-lyric-alignment"
        NvsStandard, NvsUltra -> "https://github.com/cwuom/NeriPlayer/releases/tag/vocal-separation-v4"
        Runtime -> "https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4"
        Japanese -> "https://github.com/atilika/kuromoji"
        VocalRuntime -> "https://github.com/microsoft/onnxruntime"
        VocalSeparator -> "https://github.com/k2-fsa/sherpa-onnx/releases/tag/source-separation-models"
        else -> "https://github.com/k2-fsa/sherpa-onnx/releases/tag/fa-models"
    }
    val url get() = when (this) {
        ExecuTorch -> ExecuTorchRuntime.selectArchive()?.url
            ?: "https://github.com/cwuom/NeriPlayer/releases/download/vocal-separation-v4/nvs-runtime-executorch-1.5.1-arm64-v8a.zip"
        NeriLyricAlign -> "https://github.com/cwuom/NeriPlayer/releases/tag/lyric-alignment-v3"
        NvsStandard -> "https://github.com/cwuom/NeriPlayer/releases/download/vocal-separation-v4/nvs-m-v1.pte"
        NvsUltra -> "https://github.com/cwuom/NeriPlayer/releases/download/vocal-separation-v4/nvs-p-v5.pte"
        Runtime -> "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"
        Japanese -> "https://repo.maven.apache.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
        VocalRuntime -> "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.32.0/onnxruntime-android-1.32.0.aar"
        VocalSeparator -> "https://github.com/k2-fsa/sherpa-onnx/releases/download/source-separation-models/UVR_MDXNET_3_9662.onnx"
        else -> "https://github.com/k2-fsa/sherpa-onnx/releases/download/fa-models/$code.tar.bz2"
    }
}

data class ModelStatus(
    val incompatible: Boolean = false,
    val runtimeSupported: Boolean = AlignmentRuntime.abi.isNotEmpty(),
    val executorchSupported: Boolean = ExecuTorchRuntime.abi.isNotEmpty(),
    val installed: Set<AlignmentModel> = emptySet(),
    val pending: AlignmentModel? = null,
    val percent: Int = 0,
    val failed: AlignmentModel? = null,
    val ready: Boolean = false,
)

@Singleton
class AlignmentModels @Inject constructor(@ApplicationContext context: Context) {
    private val root = File(context.noBackupFilesDir, "alignment-models")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val lock = Mutex()
    private val state = MutableStateFlow(ModelStatus())
    val status = state.asStateFlow()
    private var job: Job? = null
    private fun files(model: AlignmentModel) = when (model) {
        AlignmentModel.Japanese -> setOf(
            "characterDefinitions.bin", "connectionCosts.bin", "doubleArrayTrie.bin", "tokenInfoDictionary.bin",
            "tokenInfoFeaturesMap.bin", "tokenInfoPartOfSpeechMap.bin", "tokenInfoTargetMap.bin", "unknownDictionary.bin",
        )
        AlignmentModel.NeriLyricAlign -> setOf("nla-t-v3.pte", "nla-c-v3.pte", "nla-pron-v3.bin")
        AlignmentModel.NvsStandard, AlignmentModel.NvsUltra -> setOf("model.pte")
        AlignmentModel.VocalSeparator -> setOf("model.onnx")
        else -> setOf("final.alimdl", "meta.json", "phones.txt", "tree", "lda.mat", "lexicon.txt")
    }
    private val client by lazy {
        OkHttpClient.Builder().followSslRedirects(false).readTimeout(40, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.MINUTES).build()
    }

    private val resolver = context.contentResolver

    init {
        scope.launch {
            root.mkdirs()
            File(root, "partial").deleteRecursively()
            File(root, "download").delete()
            refresh()
        }
    }

    private fun refresh(failed: AlignmentModel? = null, incompatible: Boolean = false) {
        val installed = AlignmentModel.entries.filter { model ->
            when (model) {
                AlignmentModel.ExecuTorch -> ExecuTorchRuntime.installed(folder(model))
                AlignmentModel.Runtime -> AlignmentRuntime.installed(folder(model))
                AlignmentModel.VocalRuntime -> app.qsmusic.core.data.vocal.VocalRuntime.installed(folder(model))
                else -> files(model).all { File(folder(model), it).length() > 0 }
            }
        }.toSet()
        state.value = ModelStatus(installed = installed, ready = true, failed = failed, incompatible = incompatible)
    }

    internal fun folder(model: AlignmentModel) = File(root, model.code)

    fun hasNeriAligner(): Boolean {
        val inst = state.value.installed
        return AlignmentModel.ExecuTorch in inst && AlignmentModel.NeriLyricAlign in inst
    }

    fun neriVocalFile(preferUltra: Boolean = true): Pair<AlignmentModel, File>? {
        val inst = state.value.installed
        if (AlignmentModel.ExecuTorch !in inst) return null
        val order = if (preferUltra) listOf(AlignmentModel.NvsUltra, AlignmentModel.NvsStandard)
        else listOf(AlignmentModel.NvsStandard, AlignmentModel.NvsUltra)
        for (m in order) {
            if (m in inst) {
                val f = File(folder(m), "model.pte")
                if (f.isFile && f.length() == m.bytes) return m to f
            }
        }
        return null
    }

    fun vocalModelFile(): File? {
        val installed = state.value.installed
        if (AlignmentModel.VocalRuntime !in installed || AlignmentModel.VocalSeparator !in installed) return null
        val file = File(folder(AlignmentModel.VocalSeparator), "model.onnx")
        return file.takeIf { it.isFile && it.length() == AlignmentModel.VocalSeparator.bytes }
    }

    private class IncompatibleRuntime(cause: Throwable) : IllegalStateException(cause)

    internal fun loadExecuTorch() {
        try {
            ExecuTorchRuntime.load(folder(AlignmentModel.ExecuTorch))
        } catch (e: Throwable) {
            throw IncompatibleRuntime(e)
        }
    }

    internal fun loadRuntime() {
        try {
            AlignmentRuntime.load(folder(AlignmentModel.Runtime))
        } catch (e: LinkageError) {
            throw IncompatibleRuntime(e)
        }
    }

    internal fun loadVocalRuntime() {
        try {
            app.qsmusic.core.data.vocal.VocalRuntime.load(folder(AlignmentModel.VocalRuntime))
        } catch (e: Throwable) {
            throw IncompatibleRuntime(e)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized fun change(model: AlignmentModel, remove: Boolean = false, local: android.net.Uri? = null) {
        if (!state.value.ready || job?.isCompleted == false) return
        state.value = state.value.copy(pending = model, percent = if (remove) -1 else 0, failed = null, incompatible = false)
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var failed = false
            var incompatible = false
            try {
                yield()
                if (remove) lock.withLock { check(folder(model).deleteRecursively()) }
                else install(model, local)
            } catch (_: CancellationException) {
                // Keep previously installed models.
            } catch (e: Exception) {
                failed = true
                incompatible = e is IncompatibleRuntime
            } finally {
                File(root, "partial").deleteRecursively()
                File(root, "download").delete()
                refresh(if (failed) model else null, incompatible)
            }
        }
    }

    @Synchronized fun cancel() { job?.cancel() }

    private data class BundleFile(val name: String, val url: String, val bytes: Long, val sha: String)

    private val neriAlignBundle = listOf(
        BundleFile(
            "nla-t-v3.pte",
            "https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/nla-t-v3.pte",
            2_335_712L,
            "ff71e346ac6749751fc7dc18c086ee539607a072d0087f95481d139e54ee41b8",
        ),
        BundleFile(
            "nla-c-v3.pte",
            "https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/nla-c-v3.pte",
            2_335_712L,
            "e34ac3dc9b0362e92a8a64abd0c0177ca9998f1fc8bd5643eb527520b655029d",
        ),
        BundleFile(
            "nla-pron-v3.bin",
            "https://github.com/cwuom/NeriPlayer/releases/download/lyric-alignment-v3/nla-pron-v3.bin",
            3_989_904L,
            "4dc5fb94d7d2d56cf6fe17abac1a05d048e936a04ee8e3ca57706a7baae10c56",
        ),
    )

    private suspend fun install(model: AlignmentModel, local: android.net.Uri?) {
        val archive = File(root, "download")
        val tmp = File(root, "partial")
        val etArchive = if (model == AlignmentModel.ExecuTorch) requireNotNull(ExecuTorchRuntime.selectArchive()) else null
        val expectedBytes = etArchive?.bytes ?: model.bytes
        val expectedSha = etArchive?.sha256 ?: model.sha
        check(tmp.mkdir() && root.usableSpace > expectedBytes * 3)

        if (model == AlignmentModel.NeriLyricAlign) {
            if (local != null) {
                require(local.scheme == "content")
                val zipFile = archive
                requireNotNull(resolver.openInputStream(local)).use { input ->
                    zipFile.outputStream().buffered().use { input.copyTo(it, 65536) }
                }
                java.util.zip.ZipFile(zipFile).use { zip ->
                    for (part in neriAlignBundle) {
                        currentCoroutineContext().ensureActive()
                        val entry = zip.entries().asSequence().firstOrNull { !it.isDirectory && it.name.endsWith(part.name) }
                            ?: error("Missing ${part.name} in archive")
                        val digest = MessageDigest.getInstance("SHA-256")
                        val out = File(tmp, part.name)
                        zip.getInputStream(entry).use { input ->
                            out.outputStream().buffered().use { os ->
                                val buf = ByteArray(65536)
                                var nRead = 0L
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    nRead += n
                                    os.write(buf, 0, n)
                                    digest.update(buf, 0, n)
                                }
                                check(nRead == part.bytes && digest.digest().joinToString("") { "%02x".format(it) } == part.sha)
                            }
                        }
                    }
                }
            } else {
                var totalRead = 0L
                val totalBytes = neriAlignBundle.sumOf { it.bytes }
                for (part in neriAlignBundle) {
                    val out = File(tmp, part.name)
                    val digest = MessageDigest.getInstance("SHA-256")
                    val call = client.newCall(Request.Builder().url(part.url).build())
                    coroutineScope {
                        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                            try { awaitCancellation() } finally { call.cancel() }
                        }
                        try {
                            call.execute().use { response ->
                                check(response.isSuccessful)
                                response.body.byteStream().use { input ->
                                    out.outputStream().buffered().use { os ->
                                        val buf = ByteArray(65536)
                                        var fileRead = 0L
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            fileRead += n
                                            totalRead += n
                                            check(fileRead <= part.bytes)
                                            os.write(buf, 0, n)
                                            digest.update(buf, 0, n)
                                            val pct = (totalRead * 100 / totalBytes).toInt().coerceIn(0, 100)
                                            if (pct != state.value.percent) state.value = state.value.copy(percent = pct)
                                        }
                                        check(fileRead == part.bytes && digest.digest().joinToString("") { "%02x".format(it) } == part.sha)
                                    }
                                }
                            }
                        } finally { cancellation.cancel() }
                    }
                }
            }
            lock.withLock {
                currentCoroutineContext().ensureActive()
                val dest = folder(model)
                if (dest.exists()) check(dest.deleteRecursively())
                check(tmp.renameTo(dest))
            }
            return
        }

        val digest = MessageDigest.getInstance("SHA-256")
        var actualSha = ""
        suspend fun copy(input: java.io.InputStream) {
            archive.outputStream().buffered().use { out ->
                val buf = ByteArray(65536)
                var read = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    read += n
                    if (model != AlignmentModel.ExecuTorch) check(read <= expectedBytes)
                    else check(read <= 10_000_000L)
                    out.write(buf, 0, n)
                    digest.update(buf, 0, n)
                    val percent = (read * 100 / expectedBytes).toInt().coerceIn(0, 100)
                    if (percent != state.value.percent) state.value = state.value.copy(percent = percent)
                }
                actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (model == AlignmentModel.ExecuTorch) {
                    check(ExecuTorchRuntime.validArchiveFor(actualSha) != null)
                } else {
                    check(read == expectedBytes && actualSha == expectedSha)
                }
            }
        }
        if (local != null) {
            require(local.scheme == "content")
            requireNotNull(resolver.openInputStream(local)).use { copy(it) }
        } else {
            val call = client.newCall(Request.Builder().url(etArchive?.url ?: model.url).build())
            coroutineScope {
                val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { call.cancel() }
                }
                try {
                    call.execute().use { response ->
                        check(response.isSuccessful)
                        copy(response.body.byteStream())
                    }
                } finally { cancellation.cancel() }
            }
        }
        if (model == AlignmentModel.ExecuTorch) {
            val verifiedArchive = requireNotNull(ExecuTorchRuntime.validArchiveFor(actualSha))
            ExecuTorchRuntime.extract(archive, tmp, verifiedArchive)
            lock.withLock {
                currentCoroutineContext().ensureActive()
                val dest = folder(model)
                if (dest.exists()) check(dest.deleteRecursively())
                check(tmp.renameTo(dest))
                try {
                    loadExecuTorch()
                } catch (e: Exception) {
                    dest.deleteRecursively()
                    throw e
                }
            }
            return
        }
        if (model == AlignmentModel.Runtime || model == AlignmentModel.VocalRuntime) {
            if (model == AlignmentModel.Runtime) AlignmentRuntime.extract(archive, tmp)
            else app.qsmusic.core.data.vocal.VocalRuntime.extract(archive, tmp)
            lock.withLock {
                currentCoroutineContext().ensureActive()
                val dest = folder(model)
                if (dest.exists()) check(dest.deleteRecursively())
                check(tmp.renameTo(dest))
                try {
                    if (model == AlignmentModel.Runtime) loadRuntime() else loadVocalRuntime()
                } catch (e: Exception) {
                    dest.deleteRecursively()
                    throw e
                }
            }
            return
        }
        val files = files(model)
        if (model == AlignmentModel.NvsStandard || model == AlignmentModel.NvsUltra) {
            check(archive.renameTo(File(tmp, "model.pte")))
        } else if (model == AlignmentModel.VocalSeparator) {
            val out = File(tmp, "model.onnx")
            check(archive.renameTo(out))
        } else if (model == AlignmentModel.Japanese) {
            java.util.zip.ZipFile(archive).use { zip ->
                for (name in files) {
                    currentCoroutineContext().ensureActive()
                    val entry = requireNotNull(zip.getEntry("com/atilika/kuromoji/ipadic/$name"))
                    zip.getInputStream(entry).use { input ->
                        File(tmp, name).outputStream().use { input.copyTo(it) }
                    }
                }
            }
        } else TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (true) {
                val item = tar.nextEntry ?: break
                val name = item.name.removePrefix(model.code + "/")
                if (!item.isFile || name !in files) continue
                File(tmp, name).outputStream().buffered().use { out ->
                    val buf = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = tar.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
        }
        check(files.all { File(tmp, it).length() > 0 })
        lock.withLock {
            currentCoroutineContext().ensureActive()
            val dest = folder(model)
            if (dest.exists()) check(dest.deleteRecursively())
            check(tmp.renameTo(dest))
        }
    }
}
