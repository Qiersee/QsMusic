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

enum class AlignmentModel(val code: String, val bytes: Long, val sha: String, val credit: String) {
    Runtime("sherpa-onnx-2.0.4", 42076452, "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087", "k2-fsa · Apache-2.0"),
    Mandarin("zh-large-pinyin", 32230603, "bd2d0d58eb847cb640f7d757354f136f0675beca111a9accc6259c71d4e7e4f5", "lars76 · MIT"),
    English("english-mfa-v3.1.0", 47559669, "945eb4c4a7e620c10ec26d85976b8c9a4221c5d739e01260893acecc0fa81f1f", "Montreal Forced Aligner · CC BY 4.0"),
    Japanese("Kuromoji IPADIC 0.9.0", 13343016, "24909fd751c0b439f7af5131b080eb65bc85062f0c4977ca4a71c76abe74e0b6", "Atilika · Apache 2.0 · NAIST");

    val source get() = if (this == Runtime) "https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4"
    else if (this == Japanese) "https://github.com/atilika/kuromoji" else
        "https://github.com/k2-fsa/sherpa-onnx/releases/tag/fa-models"
    val url get() = if (this == Runtime)
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"
    else if (this == Japanese)
        "https://repo.maven.apache.org/maven2/com/atilika/kuromoji/kuromoji-ipadic/0.9.0/kuromoji-ipadic-0.9.0.jar"
    else "https://github.com/k2-fsa/sherpa-onnx/releases/download/fa-models/$code.tar.bz2"
}

data class ModelStatus(
    val incompatible: Boolean = false,
    val runtimeSupported: Boolean = AlignmentRuntime.abi.isNotEmpty(),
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
    private fun files(model: AlignmentModel) = if (model == AlignmentModel.Japanese) setOf(
        "characterDefinitions.bin", "connectionCosts.bin", "doubleArrayTrie.bin", "tokenInfoDictionary.bin",
        "tokenInfoFeaturesMap.bin", "tokenInfoPartOfSpeechMap.bin", "tokenInfoTargetMap.bin", "unknownDictionary.bin"
    ) else setOf("final.alimdl", "meta.json", "phones.txt", "tree", "lda.mat", "lexicon.txt")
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
            if (model == AlignmentModel.Runtime) AlignmentRuntime.installed(folder(model))
            else files(model).all { File(folder(model), it).length() > 0 }
        }.toSet()
        state.value = ModelStatus(installed = installed, ready = true, failed = failed, incompatible = incompatible)
    }

    internal fun folder(model: AlignmentModel) = File(root, model.code)

    private class IncompatibleRuntime(cause: LinkageError) : IllegalStateException(cause)

    internal fun loadRuntime() {
        try {
            AlignmentRuntime.load(folder(AlignmentModel.Runtime))
        } catch (e: LinkageError) {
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

    private suspend fun install(model: AlignmentModel, local: android.net.Uri?) {
        val archive = File(root, "download")
        val tmp = File(root, "partial")
        check(tmp.mkdir() && root.usableSpace > model.bytes * 4)
        val digest = MessageDigest.getInstance("SHA-256")
        suspend fun copy(input: java.io.InputStream) {
            archive.outputStream().buffered().use { out ->
                val buf = ByteArray(65536)
                var read = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    read += n
                    check(read <= model.bytes)
                    out.write(buf, 0, n)
                    digest.update(buf, 0, n)
                    val percent = (read * 100 / model.bytes).toInt()
                    if (percent != state.value.percent) state.value = state.value.copy(percent = percent)
                }
                check(read == model.bytes && digest.digest().joinToString("") { "%02x".format(it) } == model.sha)
            }
        }
        if (local != null) {
            require(local.scheme == "content")
            requireNotNull(resolver.openInputStream(local)).use { copy(it) }
        } else {
            val call = client.newCall(Request.Builder().url(model.url).build())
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
        if (model == AlignmentModel.Runtime) {
            AlignmentRuntime.extract(archive, tmp)
            lock.withLock {
                currentCoroutineContext().ensureActive()
                val dest = folder(model)
                if (dest.exists()) check(dest.deleteRecursively())
                check(tmp.renameTo(dest))
                try {
                    loadRuntime()
                } catch (e: Exception) {
                    dest.deleteRecursively()
                    throw e
                }
            }
            return
        }
        val files = files(model)
        if (model == AlignmentModel.Japanese) {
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
