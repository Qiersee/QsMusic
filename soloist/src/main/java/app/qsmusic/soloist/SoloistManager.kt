package app.qsmusic.soloist

import android.content.*
import app.qsmusic.soloist.Receiver.Companion.State
import android.os.*
import dev.lelonio.square.playback.soloist.SoloistRuntime as Runtime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

object SoloistManager {
    private val mutex = Mutex()
    private val http by lazy {
        OkHttpClient.Builder().followRedirects(false).callTimeout(2, TimeUnit.MINUTES).build()
    }
    internal val files = Mutex()
    class Expired : IllegalStateException()
    class Corrupt : IllegalStateException()
    class Update internal constructor(
        internal val build: SoloistBuild,
        val installedLabel: String?,
        val damaged: Boolean,
        val online: Boolean,
        val newer: Boolean
    ) {
        val label get() = build.label
        val sizeMb get() = "%.1f MB".format(java.util.Locale.ROOT, build.size / 1_000_000.0)
    }

    private fun readSpec(input: java.io.InputStream): SoloistBuild {
        val bytes = ByteArray(SoloistBuild.LIMIT + 1)
        var size = 0
        while (size < bytes.size) {
            val read = input.read(bytes, size, bytes.size - size)
            if (read < 0) break
            size += read
        }
        require(size <= SoloistBuild.LIMIT)
        return SoloistBuild.verify(String(bytes, 0, size, Charsets.US_ASCII).trimEnd('\r', '\n'))
    }

    private fun fetch(): SoloistBuild? {
        val request = Request.Builder().url(Install.feed).header("Cache-Control", "no-cache").build()
        val call = http.newCall(request)
        call.timeout().timeout(5, TimeUnit.SECONDS)
        return try {
            call.execute().use {
                if (it.code != 200) null else readSpec(it.body.byteStream())
            }
        } catch (_: java.io.IOException) { null }
    }

    suspend fun inspect(context: Context, online: Boolean = true, uri: android.net.Uri? = null): Update =
        withContext(Dispatchers.IO) {
            val target = Runtime.binary(context)
            val remote = when {
                uri != null -> {
                    require(uri.scheme == "content")
                    requireNotNull(context.contentResolver.openInputStream(uri)).use(::readSpec)
                }
                online -> fetch()
                else -> null
            }
            val installed = Install.installed(target)
            val local = Install.newest(target)
            if (uri != null) require(requireNotNull(remote).revision >= local.revision)
            val latest = SoloistBuild.latest(local, remote)
            Update(latest, installed?.label, target.exists() && installed == null,
                remote != null && remote.revision >= local.revision,
                installed != null && latest.revision > installed.revision)
        }

    fun installed(context: Context) = Runtime.binary(context).isFile
    private fun prefs(c: Context) = c.getSharedPreferences("soloist", Context.MODE_PRIVATE)
    fun configured(context: Context, account: String?) = !account.isNullOrBlank() &&
        prefs(context).getString("paired", null) == account && SoloistAccess.configured(context) && installed(context)
    private fun clearFiles(root: File) {
        if (Files.exists(root.toPath())) Files.walk(root.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
    fun running() = Receiver.status.value != Receiver.Companion.State.Idle

    suspend fun install(context: Context, update: Update, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(!running())
            check(Runtime.isSupported(context))
            val build = update.build
            val archive = File.createTempFile("soloist", ".gz", context.cacheDir)
            try {
                val request = Request.Builder().url(Install.url).build()
                http.newCall(request).execute().use { response ->
                    check(response.code == 200)
                    require(response.body.contentLength().let { it == -1L || it == build.size })
                    val input = response.body.byteStream()
                    archive.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var size = 0L
                        var percent = -1
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            size += n
                            require(size <= build.size)
                            output.write(buffer, 0, n)
                            val next = (size * 100 / build.size).toInt()
                            if (next != percent) {
                                percent = next
                                withContext(Dispatchers.Main) { progress(next) }
                            }
                        }
                    }
                }
                ensureActive()
                files.withLock {
                    check(!running())
                    Runtime.home(context).mkdirs()
                    Install.extract(archive, Runtime.binary(context), build) {
                        ensureActive()
                        check(!running())
                    }
                }
            } finally { archive.delete() }
        }
    }

    suspend fun remove(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(!running())
            files.withLock {
                check(!running())
                SoloistAccess.clear(context)
                prefs(context).edit().remove("paired").remove("pending").putBoolean("prefer", false).apply()
                clearFiles(Runtime.home(context))
            }
        }
    }

    enum class Failure { START, DISCOVERY, DNS, NETWORK, LOST }
    class PairError(val reason: Failure) : IllegalStateException()

    suspend fun pair(context: Context, account: String, input: String, waiting: (String) -> Unit) = mutex.withLock {
        val app = context.applicationContext
        check(!running())
        withContext(Dispatchers.IO) {
            require(account.isNotBlank())
            if (input.isNotBlank()) {
                require(input.trim().length in 1..4096 && input.trim().all { it.code in 33..126 })
                files.withLock {
                    check(!running())
                    check(Install.installed(Runtime.binary(app)) != null)
                    val owner = prefs(app).getString("paired", null) ?: prefs(app).getString("pending", null)
                    if (owner != account || runCatching { SoloistAccess.read(app) }.getOrNull() != input.trim()) {
                        prefs(app).edit().remove("paired").remove("pending").apply()
                        clearFiles(File(Runtime.home(app), "data"))
                        clearFiles(File(Runtime.home(app), "cache"))
                        SoloistAccess.save(app, input.trim())
                        prefs(app).edit().putString("pending", account).apply()
                    }
                }
            } else check(configured(app, account))
        }
        val connected = CompletableDeferred<Messenger>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                connected.complete(Messenger(binder))
            }
            private fun lost() {
                if (!connected.completeExceptionally(PairError(Failure.LOST))) Receiver.status.value = State.Error
            }
            override fun onServiceDisconnected(name: ComponentName) = lost()
            override fun onBindingDied(name: ComponentName) = lost()
            override fun onNullBinding(name: ComponentName) = lost()
        }
        check(app.bindService(Intent(app, Receiver::class.java), connection, Context.BIND_AUTO_CREATE))
        var service: Messenger? = null
        try {
            fun checkStage(state: State): Boolean = when (state) {
                State.Ready -> true
                State.Pairing, State.Starting, State.Discovering -> false
                State.Expired -> throw Expired()
                State.Invalid -> throw Corrupt()
                State.DiscoveryFailed -> throw PairError(Failure.DISCOVERY)
                State.Dns -> throw PairError(Failure.DNS)
                State.Network -> throw PairError(Failure.NETWORK)
                else -> throw PairError(Failure.LOST)
            }
            val first = withTimeoutOrNull(15_000L) {
                service = connected.await()
                service?.send(Message.obtain(null, 10))
                Receiver.status.first { checkStage(it) || it == State.Pairing }
            } ?: throw PairError(if (Receiver.status.value == State.Discovering) Failure.DISCOVERY else Failure.START)
            if (first == State.Pairing) {
                withTimeout(90_000L) {
                    Receiver.status.first {
                        if (it == State.Pairing) Receiver.deviceName?.let(waiting)
                        checkStage(it)
                    }
                }
            }
            // Let Spotify finish the handoff before releasing the bound service.
            if (withTimeoutOrNull(3500L) { Receiver.status.first { it != State.Ready } } != null)
                throw PairError(Failure.LOST)
            prefs(app).edit().remove("pending").putString("paired", account).apply()
            Unit
        } finally {
            runCatching { service?.send(Message.obtain(null, 11)) }
            app.unbindService(connection)
        }
    }
}
